package io.github.kaisheng.flashsale.repository;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.kaisheng.flashsale.TestcontainersInitializer;
import io.github.kaisheng.flashsale.entity.Activity;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;

/**
 * 用測試容器裡真的 SQL Server 測試扣名額與修改活動的條件更新：每個條件不成立時，都必須更新 0 列、資料不變。
 *
 * <p>{@code @DataJpaTest} 會一併建立 {@code JdbcClient}，跟 JPA 共用同一個交易，每個測試結束自動 Rollback。
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(initializers = TestcontainersInitializer.class)
@Import(ActivityJdbcRepository.class)
class ActivityJdbcRepositoryTest {

  private static final Instant STARTS_AT = Instant.parse("2026-12-24T02:00:00Z");
  private static final Instant ENDS_AT = Instant.parse("2026-12-24T04:00:00Z");
  private static final Instant DURING = Instant.parse("2026-12-24T03:00:00Z");

  @Autowired private ActivityRepository activityRepository;

  @Autowired private ActivityJdbcRepository jdbcRepository;

  /** 進行中、還有名額：扣 1，剩餘名額減 1，版本號不變（下單不算修改活動）。 */
  @Test
  void decrementTakesOneSeatWhileOpen() {
    var activity = saveActivity(2);

    assertThat(jdbcRepository.decrementRemainingQuota(activity.getId(), DURING)).isTrue();

    var state = jdbcRepository.findQuotaState(activity.getPublicId()).orElseThrow();
    assertThat(state.remainingQuota()).isEqualTo(1);
    assertThat(state.totalQuota()).isEqualTo(2);
    assertThat(state.version()).isZero();
  }

  /** 時間邊界：開始那一刻可以買，結束那一刻已經不能買；開始前也不能買。 */
  @Test
  void decrementRespectsPeriodBoundaries() {
    var activity = saveActivity(10);

    assertThat(jdbcRepository.decrementRemainingQuota(activity.getId(), STARTS_AT.minusNanos(1000)))
        .isFalse();
    assertThat(jdbcRepository.decrementRemainingQuota(activity.getId(), ENDS_AT)).isFalse();
    assertThat(jdbcRepository.decrementRemainingQuota(activity.getId(), STARTS_AT)).isTrue();

    assertThat(jdbcRepository.findQuotaState(activity.getPublicId()).orElseThrow().remainingQuota())
        .isEqualTo(9);
  }

  /** 名額用完後再扣：更新 0 列，剩餘名額停在 0，不會變成負數。 */
  @Test
  void decrementStopsAtZero() {
    var activity = saveActivity(1);

    assertThat(jdbcRepository.decrementRemainingQuota(activity.getId(), DURING)).isTrue();
    assertThat(jdbcRepository.decrementRemainingQuota(activity.getId(), DURING)).isFalse();

    assertThat(jdbcRepository.findQuotaState(activity.getPublicId()).orElseThrow().remainingQuota())
        .isZero();
  }

  /** 修改：整組欄位寫入，剩餘名額依總名額的差額調整，版本號加 1。 */
  @Test
  void updateWritesFieldsAdjustsRemainingAndIncrementsVersion() {
    var activity = saveActivity(10);
    sell(activity, 3);

    var updated =
        jdbcRepository.update(
            activity.getPublicId(),
            0L,
            "聖誕節加碼",
            "new@example.com",
            STARTS_AT,
            ENDS_AT.plusSeconds(3600),
            5);

    assertThat(updated).isTrue();
    var state = jdbcRepository.findQuotaState(activity.getPublicId()).orElseThrow();
    assertThat(state.totalQuota()).isEqualTo(5);
    assertThat(state.remainingQuota()).isEqualTo(2);
    assertThat(state.version()).isEqualTo(1L);
    assertThat(state.endsAt()).isEqualTo(ENDS_AT.plusSeconds(3600));
  }

  /** 修改：新的總名額小於已售出數量時更新 0 列，資料完全不變。 */
  @Test
  void updateRefusesTotalBelowSold() {
    var activity = saveActivity(10);
    sell(activity, 3);

    var updated =
        jdbcRepository.update(
            activity.getPublicId(), 0L, "太少", "event@example.com", STARTS_AT, ENDS_AT, 2);

    assertThat(updated).isFalse();
    var state = jdbcRepository.findQuotaState(activity.getPublicId()).orElseThrow();
    assertThat(state.totalQuota()).isEqualTo(10);
    assertThat(state.remainingQuota()).isEqualTo(7);
    assertThat(state.version()).isZero();
  }

  /** 修改：總名額剛好等於已售出數量是允許的，剩餘名額變 0。 */
  @Test
  void updateAllowsTotalEqualToSold() {
    var activity = saveActivity(10);
    sell(activity, 3);

    assertThat(
            jdbcRepository.update(
                activity.getPublicId(), 0L, "剛好", "event@example.com", STARTS_AT, ENDS_AT, 3))
        .isTrue();
    assertThat(jdbcRepository.findQuotaState(activity.getPublicId()).orElseThrow().remainingQuota())
        .isZero();
  }

  /** 修改：版本號不符時更新 0 列。 */
  @Test
  void updateRefusesStaleVersion() {
    var activity = saveActivity(10);

    var updated =
        jdbcRepository.update(
            activity.getPublicId(), 1L, "舊版本", "event@example.com", STARTS_AT, ENDS_AT, 10);

    assertThat(updated).isFalse();
    assertThat(jdbcRepository.findQuotaState(activity.getPublicId()).orElseThrow().version())
        .isZero();
  }

  /** 不存在的對外 id：查不到狀態。 */
  @Test
  void findQuotaStateReturnsEmptyForUnknownActivity() {
    assertThat(jdbcRepository.findQuotaState(UUID.randomUUID())).isEmpty();
  }

  private Activity saveActivity(int totalQuota) {
    return activityRepository.saveAndFlush(
        new Activity(uniqueCode(), "聖誕節限量搶購", "event@example.com", STARTS_AT, ENDS_AT, totalQuota));
  }

  private void sell(Activity activity, int seats) {
    for (int i = 0; i < seats; i++) {
      assertThat(jdbcRepository.decrementRemainingQuota(activity.getId(), DURING)).isTrue();
    }
  }

  private static String uniqueCode() {
    return "T-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
  }
}
