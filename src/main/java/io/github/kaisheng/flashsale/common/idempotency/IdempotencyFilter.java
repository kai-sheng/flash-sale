package io.github.kaisheng.flashsale.common.idempotency;

import io.github.kaisheng.flashsale.common.error.ApiErrorCode;
import io.github.kaisheng.flashsale.common.error.BusinessException;
import io.github.kaisheng.flashsale.common.error.InvalidParameterException;
import io.github.kaisheng.flashsale.common.error.ValidationDetailCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.util.ContentCachingResponseWrapper;

/**
 * 冪等的第一關：同一個 {@code Idempotency-Key} 的 POST 只處理一次，重送時直接回放第一次的回應，不進 Controller。
 *
 * <p>對應 .NET 的 Middleware。排在 {@code CorrelationIdFilter} 之後，log 才會帶上追蹤 ID。只攔 {@code /api/} 底下的
 * POST；GET、PUT、DELETE 本身就是冪等的。
 *
 * <p>Filter 在 Controller 之前執行，{@code @RestControllerAdvice} 管不到這裡丟的例外，所以交給 Spring 的 {@link
 * HandlerExceptionResolver} 轉交 {@code GlobalExceptionHandler}，錯誤格式跟其他 API 一致。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
@RequiredArgsConstructor
public class IdempotencyFilter extends OncePerRequestFilter {

  /** 冪等鍵的請求標頭名稱。 */
  public static final String HEADER = "Idempotency-Key";

  /** 回放時加上的回應標頭，讓用戶端與 log 分得出這是重送的結果。 */
  public static final String REPLAYED_HEADER = "Idempotent-Replayed";

  private static final Pattern KEY_FORMAT = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");

  // 處理到一半當機時，鍵在這段時間後自動釋放，用戶端才能重試
  private static final Duration PROCESSING_TTL = Duration.ofSeconds(60);
  private static final Duration COMPLETED_TTL = Duration.ofHours(24);

  private static final List<String> REPLAYED_HEADERS =
      List.of(HttpHeaders.LOCATION, HttpHeaders.ETAG, HttpHeaders.CONTENT_TYPE);

  private static final Logger log = LoggerFactory.getLogger(IdempotencyFilter.class);

  private final IdempotencyStore store;

  // 同型別的 Bean 不只一個，要指名；lombok.config 讓 @Qualifier 複製到產生的建構子
  @Qualifier("handlerExceptionResolver")
  private final HandlerExceptionResolver exceptionResolver;

  /** 只處理 {@code /api/} 底下的 POST。 */
  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return !HttpMethod.POST.matches(request.getMethod())
        || !request.getRequestURI().startsWith("/api/");
  }

  /** 搶占冪等鍵：搶到就往下處理；已存在就回放或拒絕。 */
  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    var cachedRequest = new CachedBodyRequest(request);
    String storeKey;
    String requestHash;
    try {
      var key = requireValidKey(request.getHeader(HEADER));
      storeKey = "idem:" + request.getMethod() + ":" + request.getRequestURI() + ":" + key;
      requestHash = sha256(cachedRequest.body());
      var existing = store.reserve(storeKey, requestHash, PROCESSING_TTL);
      if (existing.isPresent()) {
        replay(requireReplayable(existing.get(), requestHash), response);
        return;
      }
    } catch (BusinessException | InvalidParameterException ex) {
      exceptionResolver.resolveException(request, response, null, ex);
      return;
    }
    process(cachedRequest, response, chain, storeKey, requestHash);
  }

  /** 第一次處理：放行到 Controller，成功就保存回應，失敗就釋放鍵。 */
  private void process(
      HttpServletRequest request,
      HttpServletResponse response,
      FilterChain chain,
      String storeKey,
      String requestHash)
      throws ServletException, IOException {
    // 回應先寫進記憶體，才能在送出前把內容存進 Redis
    var cachingResponse = new ContentCachingResponseWrapper(response);
    try {
      chain.doFilter(request, cachingResponse);
    } catch (ServletException | IOException | RuntimeException ex) {
      safeRelease(storeKey);
      throw ex;
    }
    var status = cachingResponse.getStatus();
    if (status >= 200 && status < 300) {
      saveCompleted(storeKey, requestHash, cachingResponse);
    } else {
      safeRelease(storeKey);
    }
    cachingResponse.copyBodyToResponse();
  }

  /** 已存在的鍵：還在處理中回 409；內容不同回 422；否則可以回放。 */
  private static IdempotencyRecord requireReplayable(IdempotencyRecord record, String requestHash) {
    if (record.state() == IdempotencyRecord.State.PROCESSING) {
      throw new BusinessException(ApiErrorCode.IDEMPOTENCY_REQUEST_IN_PROGRESS, null, HEADER);
    }
    if (!record.requestHash().equals(requestHash)) {
      throw new BusinessException(ApiErrorCode.IDEMPOTENCY_KEY_REUSED, null, HEADER);
    }
    return record;
  }

  /** 原樣寫回第一次的狀態碼、標頭與 body，並標示這是回放。 */
  private static void replay(IdempotencyRecord record, HttpServletResponse response)
      throws IOException {
    response.setStatus(record.status());
    record.headers().forEach(response::setHeader);
    response.setHeader(REPLAYED_HEADER, "true");
    response.getOutputStream().write(record.body().getBytes(StandardCharsets.UTF_8));
  }

  /**
   * 保存成功的回應。
   *
   * <p>此時資料已經寫入資料庫，Redis 出錯也不可以讓用戶端收到失敗，否則他會重試而建出第二筆，所以只寫 log。代價是：這個鍵 60 秒後過期，之後用同一個鍵重送會再建一筆。
   */
  private void saveCompleted(
      String storeKey, String requestHash, ContentCachingResponseWrapper response) {
    var headers = new LinkedHashMap<String, String>();
    for (var name : REPLAYED_HEADERS) {
      var value =
          HttpHeaders.CONTENT_TYPE.equals(name)
              ? response.getContentType()
              : response.getHeader(name);
      if (value != null) {
        headers.put(name, value);
      }
    }
    var body = new String(response.getContentAsByteArray(), StandardCharsets.UTF_8);
    try {
      store.complete(
          storeKey,
          IdempotencyRecord.completed(requestHash, response.getStatus(), headers, body),
          COMPLETED_TTL);
    } catch (RuntimeException ex) {
      log.error("Failed to save idempotent response for {}", storeKey, ex);
    }
  }

  /** 釋放鍵；失敗只寫 log，不蓋掉原本要回給用戶端的結果。 */
  private void safeRelease(String storeKey) {
    try {
      store.release(storeKey);
    } catch (RuntimeException ex) {
      log.warn("Failed to release idempotency key {}", storeKey, ex);
    }
  }

  /** 檢查冪等鍵：必填，長度 1 到 64，只允許英數字與 {@code .}、{@code _}、{@code -}。 */
  private static String requireValidKey(String key) {
    if (key == null || key.isBlank()) {
      throw new InvalidParameterException(ValidationDetailCode.REQUIRED, HEADER, "缺少必要標頭");
    }
    if (!KEY_FORMAT.matcher(key).matches()) {
      throw new InvalidParameterException(ValidationDetailCode.INVALID_FORMAT, HEADER, "冪等鍵格式不正確");
    }
    return key;
  }

  /** 計算 body 的 SHA-256，用十六進位字串表示。 */
  private static String sha256(byte[] body) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
    } catch (NoSuchAlgorithmException ex) {
      // 每個 Java 執行環境都必須支援 SHA-256，走到這裡代表環境有問題
      throw new IllegalStateException(ex);
    }
  }
}
