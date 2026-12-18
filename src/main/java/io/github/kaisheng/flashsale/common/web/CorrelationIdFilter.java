package io.github.kaisheng.flashsale.common.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 為每個請求決定追蹤 ID：放進 MDC 讓每一行 log 帶上，並寫回回應標頭。
 *
 * <p>最高優先順序：排在所有其他 filter 之前，後面任何地方寫的 log、回的錯誤都拿得到 ID。
 *
 * <p>只沿用格式合法的 ID：值會原樣寫進 log 與回應標頭，限制字元可避免偽造 log 行或塞入過長內容。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter extends OncePerRequestFilter {

  public static final String HEADER = "X-Correlation-Id";
  public static final String MDC_KEY = "correlationId";

  private static final Pattern VALID_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    var correlationId = resolve(request.getHeader(HEADER));
    MDC.put(MDC_KEY, correlationId);
    // 在處理請求前就寫入標頭，之後即使發生例外，失敗回應也會帶著它
    response.setHeader(HEADER, correlationId);
    try {
      chain.doFilter(request, response);
    } finally {
      // 執行緒會被重複使用，不清除的話下一個請求會帶到上一個請求的 ID
      MDC.remove(MDC_KEY);
    }
  }

  private static String resolve(String incoming) {
    return incoming != null && VALID_ID.matcher(incoming).matches()
        ? incoming
        : UUID.randomUUID().toString();
  }
}
