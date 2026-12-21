package io.github.kaisheng.flashsale.service;

import io.github.kaisheng.flashsale.dto.order.OrderResponse;
import java.util.UUID;

/** 訂單的業務邏輯。 */
public interface OrderService {

  /**
   * 下單：扣一個名額並建立訂單，兩件事在同一個交易裡，任一個失敗就全部回滾。
   *
   * @param activityId 活動的對外 id
   * @param userId 下單的使用者
   * @return 建立的訂單
   * @throws io.github.kaisheng.flashsale.common.error.BusinessException 活動不存在為 {@code
   *     activity_not_found}；不在活動期間為 {@code activity_not_open}；名額已滿為 {@code sold_out}；
   *     這個人已經在這個活動下過單為 {@code order_already_exists}
   */
  OrderResponse placeOrder(UUID activityId, UUID userId);

  /**
   * 用對外 id 查詢訂單。
   *
   * @throws io.github.kaisheng.flashsale.common.error.BusinessException 查不到時為 {@code
   *     order_not_found}
   */
  OrderResponse getOrder(UUID orderId);
}
