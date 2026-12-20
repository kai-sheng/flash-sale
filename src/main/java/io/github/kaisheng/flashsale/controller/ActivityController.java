package io.github.kaisheng.flashsale.controller;

import io.github.kaisheng.flashsale.common.web.ETags;
import io.github.kaisheng.flashsale.common.web.PageResponse;
import io.github.kaisheng.flashsale.dto.activity.ActivityCreateRequest;
import io.github.kaisheng.flashsale.dto.activity.ActivityResponse;
import io.github.kaisheng.flashsale.dto.activity.ActivityUpdateRequest;
import io.github.kaisheng.flashsale.service.ActivityService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/**
 * 活動的 HTTP API。
 *
 * <p>只負責 HTTP 這一層：讀取請求、呼叫 Service、組回應（狀態碼、標頭、body）。業務錯誤由 Service 丟出 {@code BusinessException}，交給
 * {@code GlobalExceptionHandler} 統一轉換，這裡不 try/catch。
 */
@RestController
@RequestMapping("/api/activities")
@RequiredArgsConstructor
public class ActivityController {

  private final ActivityService activityService;

  /**
   * 查詢單一活動：{@code GET /api/activities/{id}}。
   *
   * <p>{@code id} 是對外的 UUID；不是 UUID 格式（例如舊的流水號）回 400 {@code invalid_format}。回 200，版本號放在 {@code
   * ETag} 標頭；之後修改或刪除時，用戶端要把它放進 {@code If-Match} 送回來。
   */
  @GetMapping("/{id}")
  public ResponseEntity<ActivityResponse> getActivity(@PathVariable UUID id) {
    var result = activityService.getActivity(id);
    // eTag() 會自動補上雙引號，"3" 是 HTTP 規範的 ETag 格式
    return ResponseEntity.ok().eTag(Long.toString(result.version())).body(result.body());
  }

  /**
   * 分頁查詢活動：{@code GET /api/activities?page=0&size=20}。
   *
   * <p>參數上的 {@code @Min}、{@code @Max} 不需要 {@code @Valid}，Spring 會自動檢查；超出範圍回 400 {@code
   * out_of_range}。
   *
   * @param page 第幾頁，從 0 開始，預設 0
   * @param size 每頁筆數，1 到 100，預設 20
   */
  @GetMapping
  public PageResponse<ActivityResponse> listActivities(
      @RequestParam(defaultValue = "0") @Min(0) int page,
      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
    var slice = activityService.listActivities(page, size);
    return new PageResponse<>(slice.getContent(), slice.hasNext() ? nextLink(page, size) : null);
  }

  /**
   * 新增活動：{@code POST /api/activities}。
   *
   * <p>{@code @Valid} 讓 body 上的驗證註解生效，不合法時直接回 400，不會進到 Service。成功回 201，{@code Location}
   * 是新資源的網址，版本號放在 {@code ETag}。
   */
  @PostMapping
  public ResponseEntity<ActivityResponse> createActivity(
      @Valid @RequestBody ActivityCreateRequest request) {
    var result = activityService.createActivity(request);
    var location =
        ServletUriComponentsBuilder.fromCurrentRequest()
            .path("/{id}")
            .buildAndExpand(result.body().id())
            .toUri();
    return ResponseEntity.created(location)
        .eTag(Long.toString(result.version()))
        .body(result.body());
  }

  /**
   * 修改活動：{@code PUT /api/activities/{id}}，必須帶 {@code If-Match}。
   *
   * <p>{@code If-Match} 是用戶端上次 GET 拿到的 {@code ETag}。沒帶回 400；格式不對或版本不符回 412，用戶端應重新 GET 最新資料再修改。
   */
  @PutMapping("/{id}")
  public ResponseEntity<ActivityResponse> updateActivity(
      @PathVariable UUID id,
      @RequestHeader("If-Match") String ifMatch,
      @Valid @RequestBody ActivityUpdateRequest request) {
    var result = activityService.updateActivity(id, ETags.parseIfMatch(ifMatch), request);
    return ResponseEntity.ok().eTag(Long.toString(result.version())).body(result.body());
  }

  /**
   * 刪除活動：{@code DELETE /api/activities/{id}}，必須帶 {@code If-Match}。
   *
   * <p>{@code @ResponseStatus(NO_CONTENT)}：成功回 204、沒有 body。不加的話，回傳 void 的方法預設回 200。
   */
  @DeleteMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void deleteActivity(@PathVariable UUID id, @RequestHeader("If-Match") String ifMatch) {
    activityService.deleteActivity(id, ETags.parseIfMatch(ifMatch));
  }

  /**
   * 以目前的請求網址為基礎，換成下一頁。
   *
   * <p>page 與 size 都明確寫進網址：用戶端沒帶 size 時，下一頁也不會依賴伺服器的預設值；其他查詢參數保持不變。
   */
  private static String nextLink(int page, int size) {
    return ServletUriComponentsBuilder.fromCurrentRequest()
        .replaceQueryParam("page", page + 1)
        .replaceQueryParam("size", size)
        .toUriString();
  }
}
