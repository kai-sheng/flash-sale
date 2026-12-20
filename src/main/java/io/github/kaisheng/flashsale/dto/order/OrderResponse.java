package io.github.kaisheng.flashsale.dto.order;

import io.github.kaisheng.flashsale.entity.Order;
import io.github.kaisheng.flashsale.entity.OrderStatus;
import java.time.Instant;
import java.util.UUID;

/**
 * 訂單的回應資料形狀。所有 id 都是對外的 UUID，內部流水號不會出現。
 *
 * @param id 訂單的對外 id
 * @param activityId 活動的對外 id
 * @param userId 下單的使用者
 * @param status 訂單狀態
 * @param createdAt 下單時間（UTC）
 */
public record OrderResponse(
    UUID id, UUID activityId, UUID userId, OrderStatus status, Instant createdAt) {

  /** 從 Entity 轉成回應資料。會讀取訂單所屬的活動，必須在交易內呼叫。 */
  public static OrderResponse from(Order order) {
    return new OrderResponse(
        order.getPublicId(),
        order.getActivity().getPublicId(),
        order.getUserId(),
        order.getStatus(),
        order.getCreatedAt());
  }
}
