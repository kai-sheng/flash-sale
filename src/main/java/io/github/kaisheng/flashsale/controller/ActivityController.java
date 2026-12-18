package io.github.kaisheng.flashsale.controller;

import io.github.kaisheng.flashsale.dto.activity.ActivityResponse;
import io.github.kaisheng.flashsale.service.ActivityService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 活動的 HTTP API。
 *
 * <p>只負責 HTTP 這一層：讀取請求、呼叫 Service、組回應（狀態碼、標頭、body）。業務錯誤由 Service 丟出 {@code BusinessException}，交給
 * {@code GlobalExceptionHandler} 統一轉換，這裡不 try/catch。
 */
@RestController
@RequestMapping("/api/activities")
public class ActivityController {

  private final ActivityService activityService;

  /** 建構子注入 Service。 */
  public ActivityController(ActivityService activityService) {
    this.activityService = activityService;
  }

  /**
   * 查詢單一活動：{@code GET /api/activities/{id}}。
   *
   * <p>回 200，版本號放在 {@code ETag} 標頭；之後修改或刪除時，用戶端要把它放進 {@code If-Match} 送回來。
   */
  @GetMapping("/{id}")
  public ResponseEntity<ActivityResponse> getActivity(@PathVariable long id) {
    var result = activityService.getActivity(id);
    // eTag() 會自動補上雙引號，"3" 是 HTTP 規範的 ETag 格式
    return ResponseEntity.ok().eTag(Long.toString(result.version())).body(result.body());
  }
}
