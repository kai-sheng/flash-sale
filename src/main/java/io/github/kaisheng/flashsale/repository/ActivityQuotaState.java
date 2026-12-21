package io.github.kaisheng.flashsale.repository;

import java.time.Instant;

/**
 * 條件更新失敗（影響 0 列）後，重新查到的活動狀態，用來判斷失敗的原因。
 *
 * @param version 目前的版本號
 * @param startsAt 開始時間（UTC）
 * @param endsAt 結束時間（UTC）
 * @param totalQuota 總名額
 * @param remainingQuota 剩餘名額
 */
public record ActivityQuotaState(
    long version, Instant startsAt, Instant endsAt, int totalQuota, int remainingQuota) {

  /** 指定時間是否在活動期間內：開始時間含、結束時間不含，跟扣名額的 SQL 條件一致。 */
  public boolean isOpenAt(Instant now) {
    return !now.isBefore(startsAt) && now.isBefore(endsAt);
  }

  /** 已售出的數量。 */
  public int soldCount() {
    return totalQuota - remainingQuota;
  }
}
