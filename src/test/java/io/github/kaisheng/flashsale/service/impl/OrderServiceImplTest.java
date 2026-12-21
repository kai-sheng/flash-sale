package io.github.kaisheng.flashsale.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.kaisheng.flashsale.common.error.ApiErrorCode;
import io.github.kaisheng.flashsale.common.error.BusinessException;
import io.github.kaisheng.flashsale.entity.Activity;
import io.github.kaisheng.flashsale.entity.Order;
import io.github.kaisheng.flashsale.entity.OrderStatus;
import io.github.kaisheng.flashsale.repository.ActivityJdbcRepository;
import io.github.kaisheng.flashsale.repository.ActivityQuotaState;
import io.github.kaisheng.flashsale.repository.ActivityRepository;
import io.github.kaisheng.flashsale.repository.OrderRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

/** OrderServiceImpl 的單元測試：Repository 用 Mockito 假造，時間用固定的 Clock，只驗證業務邏輯。 */
class OrderServiceImplTest {

  private static final Instant STARTS_AT = Instant.parse("2026-12-24T02:00:00Z");
  private static final Instant ENDS_AT = Instant.parse("2026-12-24T04:00:00Z");

  // 刻意帶到奈秒：資料庫欄位只存到微秒，Service 要先截斷，回應與資料庫的值才會一致
  private static final Instant NOW = Instant.parse("2026-12-24T03:00:00.123456789Z");
  private static final Instant NOW_IN_MICROS = Instant.parse("2026-12-24T03:00:00.123456Z");

  private static final UUID USER_ID = UUID.fromString("7d0b1c2e-4f5a-4b6c-8d7e-9f0a1b2c3d4e");

  private final ActivityRepository activityRepository = mock(ActivityRepository.class);
  private final ActivityJdbcRepository activityJdbcRepository = mock(ActivityJdbcRepository.class);
  private final OrderRepository orderRepository = mock(OrderRepository.class);
  private final OrderServiceImpl service =
      new OrderServiceImpl(
          activityRepository,
          activityJdbcRepository,
          orderRepository,
          Clock.fixed(NOW, ZoneOffset.UTC));

  /** 搶到名額：用注入的時間扣名額，存入訂單，回傳訂單資料（活動用對外 id）。 */
  @Test
  void placeOrderTakesQuotaAndSavesOrder() {
    var activity = storedActivity();
    when(activityRepository.findByPublicId(activity.getPublicId()))
        .thenReturn(Optional.of(activity));
    when(activityJdbcRepository.decrementRemainingQuota(1L, NOW_IN_MICROS)).thenReturn(true);
    when(orderRepository.saveAndFlush(any(Order.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

    var result = service.placeOrder(activity.getPublicId(), USER_ID);

    assertThat(result.id()).isNotNull();
    assertThat(result.activityId()).isEqualTo(activity.getPublicId());
    assertThat(result.userId()).isEqualTo(USER_ID);
    assertThat(result.status()).isEqualTo(OrderStatus.CREATED);
    assertThat(result.createdAt()).isEqualTo(NOW_IN_MICROS);
  }

  /** 活動不存在：回 activity_not_found，不扣名額。 */
  @Test
  void placeOrderThrowsWhenActivityMissing() {
    var missing = UUID.randomUUID();
    when(activityRepository.findByPublicId(missing)).thenReturn(Optional.empty());

    assertErrorCode(() -> service.placeOrder(missing, USER_ID), ApiErrorCode.ACTIVITY_NOT_FOUND);
    verify(activityJdbcRepository, never()).decrementRemainingQuota(anyLong(), any());
  }

  /** 沒搶到、活動不在進行中（還沒開始或已經結束）：回 activity_not_open，不存訂單。 */
  @ParameterizedTest
  @ValueSource(strings = {"2026-12-24T03:00:01Z", "2026-12-24T01:00:00Z"})
  void placeOrderReportsNotOpenOutsidePeriod(String startsAt) {
    var activity = storedActivity();
    var start = Instant.parse(startsAt);
    // 開始時間晚於現在 = 還沒開始；結束時間 = 開始 + 1 小時，第二組的結束時間早於現在 = 已經結束
    stubQuotaNotTaken(activity, new ActivityQuotaState(0L, start, start.plusSeconds(3600), 10, 5));

    assertErrorCode(
        () -> service.placeOrder(activity.getPublicId(), USER_ID), ApiErrorCode.ACTIVITY_NOT_OPEN);
    verify(orderRepository, never()).saveAndFlush(any());
  }

  /** 沒搶到、活動進行中：剩下的原因只有名額用完，回 sold_out，不存訂單。 */
  @Test
  void placeOrderReportsSoldOutWhileOpen() {
    var activity = storedActivity();
    stubQuotaNotTaken(activity, new ActivityQuotaState(0L, STARTS_AT, ENDS_AT, 10, 0));

    assertErrorCode(
        () -> service.placeOrder(activity.getPublicId(), USER_ID), ApiErrorCode.SOLD_OUT);
    verify(orderRepository, never()).saveAndFlush(any());
  }

  /** 沒搶到、再查時活動已經被刪掉：回 activity_not_found。 */
  @Test
  void placeOrderReportsNotFoundWhenActivityDeletedMeanwhile() {
    var activity = storedActivity();
    when(activityRepository.findByPublicId(activity.getPublicId()))
        .thenReturn(Optional.of(activity));
    when(activityJdbcRepository.decrementRemainingQuota(1L, NOW_IN_MICROS)).thenReturn(false);
    when(activityJdbcRepository.findQuotaState(activity.getPublicId()))
        .thenReturn(Optional.empty());

    assertErrorCode(
        () -> service.placeOrder(activity.getPublicId(), USER_ID), ApiErrorCode.ACTIVITY_NOT_FOUND);
  }

  /** 同一人同一活動已經有訂單：唯一鍵擋下，轉成 order_already_exists（交易回滾由 Spring 負責，名額會還回去）。 */
  @Test
  void placeOrderTranslatesDuplicateOrder() {
    var activity = storedActivity();
    when(activityRepository.findByPublicId(activity.getPublicId()))
        .thenReturn(Optional.of(activity));
    when(activityJdbcRepository.decrementRemainingQuota(1L, NOW_IN_MICROS)).thenReturn(true);
    when(orderRepository.saveAndFlush(any(Order.class)))
        .thenThrow(
            new DataIntegrityViolationException(
                "Violation of UNIQUE KEY constraint '"
                    + Order.ACTIVITY_USER_UNIQUE_CONSTRAINT
                    + "'."));

    assertErrorCode(
        () -> service.placeOrder(activity.getPublicId(), USER_ID),
        ApiErrorCode.ORDER_ALREADY_EXISTS);
  }

  /** 其他約束違反不是用戶端的錯，原樣往上丟，不可誤判成重複下單。 */
  @Test
  void placeOrderRethrowsOtherIntegrityViolations() {
    var activity = storedActivity();
    when(activityRepository.findByPublicId(activity.getPublicId()))
        .thenReturn(Optional.of(activity));
    when(activityJdbcRepository.decrementRemainingQuota(1L, NOW_IN_MICROS)).thenReturn(true);
    var other = new DataIntegrityViolationException("FOREIGN KEY constraint 'fk_orders_activity'");
    when(orderRepository.saveAndFlush(any(Order.class))).thenThrow(other);

    assertThatThrownBy(() -> service.placeOrder(activity.getPublicId(), USER_ID)).isSameAs(other);
  }

  /** 查詢訂單：回傳訂單資料。 */
  @Test
  void getOrderReturnsResponse() {
    var order = new Order(storedActivity(), USER_ID, NOW_IN_MICROS);
    when(orderRepository.findByPublicId(order.getPublicId())).thenReturn(Optional.of(order));

    var result = service.getOrder(order.getPublicId());

    assertThat(result.id()).isEqualTo(order.getPublicId());
    assertThat(result.userId()).isEqualTo(USER_ID);
  }

  /** 查不到訂單：回 order_not_found。 */
  @Test
  void getOrderThrowsWhenMissing() {
    var missing = UUID.randomUUID();
    when(orderRepository.findByPublicId(missing)).thenReturn(Optional.empty());

    assertErrorCode(() -> service.getOrder(missing), ApiErrorCode.ORDER_NOT_FOUND);
  }

  /** 活動存在、扣名額失敗，再查一次時拿到指定的狀態。 */
  private void stubQuotaNotTaken(Activity activity, ActivityQuotaState state) {
    when(activityRepository.findByPublicId(activity.getPublicId()))
        .thenReturn(Optional.of(activity));
    when(activityJdbcRepository.decrementRemainingQuota(1L, NOW_IN_MICROS)).thenReturn(false);
    when(activityJdbcRepository.findQuotaState(activity.getPublicId()))
        .thenReturn(Optional.of(state));
  }

  private static void assertErrorCode(Runnable call, ApiErrorCode expected) {
    assertThatThrownBy(call::run)
        .isInstanceOfSatisfying(
            BusinessException.class, ex -> assertThat(ex.errorCode()).isEqualTo(expected));
  }

  /** 模擬一筆已存在資料庫的活動；內部 id 平常由資料庫產生，測試用反射寫入。 */
  private static Activity storedActivity() {
    var activity =
        new Activity("XMAS-2026", "聖誕節限量搶購", "event@example.com", STARTS_AT, ENDS_AT, 10);
    ReflectionTestUtils.setField(activity, "id", 1L);
    ReflectionTestUtils.setField(activity, "version", 0L);
    return activity;
  }
}
