package io.github.kaisheng.flashsale.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

/** ActivityQuotaState 的判斷要跟扣名額 SQL 的條件一致：開始時間含、結束時間不含。 */
class ActivityQuotaStateTest {

  private static final Instant STARTS_AT = Instant.parse("2026-12-24T02:00:00Z");
  private static final Instant ENDS_AT = Instant.parse("2026-12-24T04:00:00Z");
  private static final ActivityQuotaState STATE =
      new ActivityQuotaState(0L, STARTS_AT, ENDS_AT, 100, 30);

  /** 開始那一刻算進行中，結束那一刻已結束。 */
  @Test
  void isOpenAtIncludesStartAndExcludesEnd() {
    assertThat(STATE.isOpenAt(STARTS_AT.minusNanos(1))).isFalse();
    assertThat(STATE.isOpenAt(STARTS_AT)).isTrue();
    assertThat(STATE.isOpenAt(ENDS_AT.minusNanos(1))).isTrue();
    assertThat(STATE.isOpenAt(ENDS_AT)).isFalse();
  }

  /** 已售出 = 總名額 − 剩餘名額。 */
  @Test
  void soldCountIsTotalMinusRemaining() {
    assertThat(STATE.soldCount()).isEqualTo(70);
  }
}
