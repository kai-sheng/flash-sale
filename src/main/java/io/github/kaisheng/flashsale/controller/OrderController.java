package io.github.kaisheng.flashsale.controller;

import io.github.kaisheng.flashsale.dto.order.OrderResponse;
import io.github.kaisheng.flashsale.service.OrderService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/**
 * 訂單的 HTTP API。
 *
 * <p>只負責 HTTP 這一層；業務錯誤由 Service 丟出 {@code BusinessException}，交給 {@code GlobalExceptionHandler}
 * 統一轉換，這裡不 try/catch。下單是 {@code /api/} 底下的 POST，會先經過冪等 Filter，必須帶 {@code Idempotency-Key}。
 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class OrderController {

  /**
   * 下單者的標頭名稱。
   *
   * <p><b>暫時做法</b>：目前還沒有登入機制，使用者由用戶端自己帶上來，任何人都能冒用別人的 id。之後由身分驗證（JWT）取代，改從登入資訊取得使用者， 這個標頭會移除。
   */
  public static final String USER_ID_HEADER = "X-User-Id";

  private final OrderService orderService;

  /**
   * 下單：{@code POST /api/activities/{activityId}/orders}，必須帶 {@code X-User-Id}（UUID）。
   *
   * <p>沒帶標頭回 400 {@code required}，不是 UUID 回 400 {@code invalid_format}，target 都是標頭名稱。成功回 201，{@code
   * Location} 指向 {@code /api/orders/{orderId}}。
   */
  @PostMapping("/activities/{activityId}/orders")
  public ResponseEntity<OrderResponse> placeOrder(
      @PathVariable UUID activityId, @RequestHeader(USER_ID_HEADER) UUID userId) {
    var order = orderService.placeOrder(activityId, userId);
    // 訂單的網址不在目前請求的路徑底下，所以從應用程式的根網址組
    var location =
        ServletUriComponentsBuilder.fromCurrentContextPath()
            .path("/api/orders/{id}")
            .buildAndExpand(order.id())
            .toUri();
    return ResponseEntity.created(location).body(order);
  }

  /** 查詢訂單：{@code GET /api/orders/{orderId}}，查不到回 404 {@code order_not_found}。 */
  @GetMapping("/orders/{orderId}")
  public OrderResponse getOrder(@PathVariable UUID orderId) {
    return orderService.getOrder(orderId);
  }
}
