package io.github.kaisheng.flashsale.dto.activity;

import io.github.kaisheng.flashsale.entity.Activity;
import java.time.Instant;

/**
 * 活動的回應資料形狀。
 *
 * <p>跟 Entity 分開：資料表加欄位不會自動外露到 API，API 欄位改名也不用動資料表。版本號不在這裡，放在 {@code ETag} 標頭。
 *
 * @param id 活動 id
 * @param code 活動代碼
 * @param name 活動名稱
 * @param organizerEmail 主辦人聯絡信箱
 * @param startsAt 開始時間（UTC）
 * @param endsAt 結束時間（UTC）
 * @param totalQuota 總名額
 */
public record ActivityResponse(
    long id,
    String code,
    String name,
    String organizerEmail,
    Instant startsAt,
    Instant endsAt,
    int totalQuota) {

  /** 從 Entity 轉成回應資料。 */
  public static ActivityResponse from(Activity activity) {
    return new ActivityResponse(
        activity.getId(),
        activity.getCode(),
        activity.getName(),
        activity.getOrganizerEmail(),
        activity.getStartsAt(),
        activity.getEndsAt(),
        activity.getTotalQuota());
  }
}
