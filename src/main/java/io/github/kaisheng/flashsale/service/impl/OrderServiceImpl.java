package io.github.kaisheng.flashsale.service.impl;

import io.github.kaisheng.flashsale.common.error.ApiErrorCode;
import io.github.kaisheng.flashsale.common.error.BusinessException;
import io.github.kaisheng.flashsale.dto.order.OrderResponse;
import io.github.kaisheng.flashsale.entity.Order;
import io.github.kaisheng.flashsale.repository.ActivityJdbcRepository;
import io.github.kaisheng.flashsale.repository.ActivityRepository;
import io.github.kaisheng.flashsale.repository.OrderRepository;
import io.github.kaisheng.flashsale.service.OrderService;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link OrderService} 的實作，也是交易邊界。
 *
 * <p>防超賣只靠資料庫：扣名額是一句條件更新，重複下單由唯一鍵擋下。兩者在同一個交易裡，新增訂單失敗時扣掉的名額會一起回滾。
 */
@Service
@RequiredArgsConstructor
public class OrderServiceImpl implements OrderService {

  private final ActivityRepository activityRepository;
  private final ActivityJdbcRepository activityJdbcRepository;
  private final OrderRepository orderRepository;
  private final Clock clock;

  /**
   * {@inheritDoc}
   *
   * <p>流程：查活動 → 條件更新扣名額（影響 1 列才算搶到）→ 新增訂單。扣名額失敗時再查一次活動判斷原因。
   */
  @Override
  @Transactional
  public OrderResponse placeOrder(UUID activityId, UUID userId) {
    // 資料庫的時間欄位只存到微秒，先截斷，回應與之後查詢到的值才會一致
    var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    var activity =
        activityRepository
            .findByPublicId(activityId)
            .orElseThrow(() -> new BusinessException(ApiErrorCode.ACTIVITY_NOT_FOUND));
    if (!activityJdbcRepository.decrementRemainingQuota(activity.getId(), now)) {
      throw quotaNotTaken(activityId, now);
    }
    try {
      // saveAndFlush 立刻執行 INSERT，撞到唯一鍵的錯誤才會在這裡發生，而不是等到交易提交時
      var order = orderRepository.saveAndFlush(new Order(activity, userId, now));
      return OrderResponse.from(order);
    } catch (DataIntegrityViolationException ex) {
      if (isDuplicateOrder(ex)) {
        // 丟出例外讓整個交易回滾：上面扣掉的名額會還回去
        throw new BusinessException(ApiErrorCode.ORDER_ALREADY_EXISTS, null, null, ex);
      }
      throw ex;
    }
  }

  /** {@inheritDoc} */
  @Override
  @Transactional(readOnly = true)
  public OrderResponse getOrder(UUID orderId) {
    return orderRepository
        .findByPublicId(orderId)
        .map(OrderResponse::from)
        .orElseThrow(() -> new BusinessException(ApiErrorCode.ORDER_NOT_FOUND));
  }

  /**
   * 扣名額影響 0 列時，判斷原因。
   *
   * <p>依序：活動不存在（期間被刪除）→ 404；不在活動期間 → activity_not_open；都不是的話，剩下的條件只有名額用完 → sold_out。
   */
  private BusinessException quotaNotTaken(UUID activityId, Instant now) {
    var state = activityJdbcRepository.findQuotaState(activityId);
    if (state.isEmpty()) {
      return new BusinessException(ApiErrorCode.ACTIVITY_NOT_FOUND);
    }
    if (!state.get().isOpenAt(now)) {
      return new BusinessException(ApiErrorCode.ACTIVITY_NOT_OPEN);
    }
    return new BusinessException(ApiErrorCode.SOLD_OUT);
  }

  /** 從資料庫錯誤訊息裡的唯一鍵名稱，判斷是不是重複下單；其他約束違反不可誤判。 */
  private static boolean isDuplicateOrder(DataIntegrityViolationException ex) {
    var message = ex.getMostSpecificCause().getMessage();
    return message != null && message.contains(Order.ACTIVITY_USER_UNIQUE_CONSTRAINT);
  }
}
