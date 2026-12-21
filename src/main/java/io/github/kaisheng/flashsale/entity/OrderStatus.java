package io.github.kaisheng.flashsale.entity;

/**
 * 訂單狀態，以名稱字串存進資料表 {@code orders.status}。
 *
 * <p>目前只有下單成功一種；付款、取消、逾時等狀態等對應的功能出現時再加，並同步修改資料表的 CHECK 條件。
 */
public enum OrderStatus {
  /** 下單成功，名額已扣。 */
  CREATED
}
