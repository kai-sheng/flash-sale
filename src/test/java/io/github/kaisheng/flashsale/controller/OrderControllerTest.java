package io.github.kaisheng.flashsale.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.kaisheng.flashsale.common.error.ApiErrorCode;
import io.github.kaisheng.flashsale.common.error.BusinessException;
import io.github.kaisheng.flashsale.common.idempotency.IdempotencyConfig;
import io.github.kaisheng.flashsale.common.idempotency.IdempotencyStore;
import io.github.kaisheng.flashsale.dto.order.OrderResponse;
import io.github.kaisheng.flashsale.entity.OrderStatus;
import io.github.kaisheng.flashsale.service.OrderService;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * OrderController 的測試：只載入 Web 層，Service 用 Mockito 假造。
 *
 * <p>驗證路徑、狀態碼、Location、JSON 格式，以及 X-User-Id 標頭的驗證錯誤格式。
 */
@WebMvcTest(OrderController.class)
@Import(IdempotencyConfig.class)
class OrderControllerTest {

  private static final UUID ACTIVITY_ID = UUID.fromString("3f2b8c1e-9a4d-4e6b-8c1f-2a7d5e9b0c14");
  private static final UUID ORDER_ID = UUID.fromString("5a6b7c8d-1e2f-4a3b-9c4d-5e6f7a8b9c0d");
  private static final UUID USER_ID = UUID.fromString("7d0b1c2e-4f5a-4b6c-8d7e-9f0a1b2c3d4e");

  @Autowired private MockMvc mockMvc;

  @MockitoBean private OrderService orderService;

  // 冪等 Filter 屬於 Web 層，會一起載入；這裡不測冪等，用 Mockito 假造存放，預設一律「搶占成功」
  @MockitoBean private IdempotencyStore idempotencyStore;

  /** 下單成功：201，Location 指向 /api/orders/{orderId}，body 是訂單資料，id 都是 UUID。 */
  @Test
  void placeOrderReturnsCreatedWithLocation() throws Exception {
    when(orderService.placeOrder(ACTIVITY_ID, USER_ID)).thenReturn(sampleOrder());

    mockMvc
        .perform(placeOrder().header("X-User-Id", USER_ID.toString()))
        .andExpect(status().isCreated())
        .andExpect(header().string("Location", "http://localhost/api/orders/" + ORDER_ID))
        .andExpect(
            content()
                .json(
                    """
                    {
                      "id": "%s",
                      "activityId": "%s",
                      "userId": "%s",
                      "status": "CREATED",
                      "createdAt": "2026-12-24T03:00:00.123456Z"
                    }
                    """
                        .formatted(ORDER_ID, ACTIVITY_ID, USER_ID),
                    true));
  }

  /** 沒帶 X-User-Id：400 validation_failed，明細 required，target 是標頭名稱；不呼叫 Service。 */
  @Test
  void placeOrderWithoutUserIdIsRejected() throws Exception {
    mockMvc
        .perform(placeOrder())
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("validation_failed"))
        .andExpect(jsonPath("$.error.details[0].code").value("required"))
        .andExpect(jsonPath("$.error.details[0].target").value("X-User-Id"));
    verify(orderService, never()).placeOrder(any(), any());
  }

  /** X-User-Id 不是 UUID：400 validation_failed，明細 invalid_format，target 是標頭名稱；不呼叫 Service。 */
  @Test
  void placeOrderWithMalformedUserIdIsRejected() throws Exception {
    mockMvc
        .perform(placeOrder().header("X-User-Id", "not-a-uuid"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("validation_failed"))
        .andExpect(jsonPath("$.error.details[0].code").value("invalid_format"))
        .andExpect(jsonPath("$.error.details[0].target").value("X-User-Id"));
    verify(orderService, never()).placeOrder(any(), any());
  }

  /** Service 丟出的業務錯誤，照錯誤碼轉成對應的狀態碼與 X-Error-Code。 */
  @ParameterizedTest
  @EnumSource(
      value = ApiErrorCode.class,
      names = {"ACTIVITY_NOT_FOUND", "ACTIVITY_NOT_OPEN", "SOLD_OUT", "ORDER_ALREADY_EXISTS"})
  void placeOrderFailuresMapToErrorCodes(ApiErrorCode errorCode) throws Exception {
    when(orderService.placeOrder(ACTIVITY_ID, USER_ID)).thenThrow(new BusinessException(errorCode));

    mockMvc
        .perform(placeOrder().header("X-User-Id", USER_ID.toString()))
        .andExpect(status().is(errorCode.httpStatus().value()))
        .andExpect(header().string("X-Error-Code", errorCode.code()));
  }

  /** 查詢訂單：200 與訂單資料。 */
  @Test
  void getOrderReturnsOrder() throws Exception {
    when(orderService.getOrder(ORDER_ID)).thenReturn(sampleOrder());

    mockMvc
        .perform(get("/api/orders/" + ORDER_ID))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(ORDER_ID.toString()))
        .andExpect(jsonPath("$.activityId").value(ACTIVITY_ID.toString()));
  }

  /** 查不到訂單：404 order_not_found。 */
  @Test
  void getOrderReturnsNotFound() throws Exception {
    when(orderService.getOrder(ORDER_ID))
        .thenThrow(new BusinessException(ApiErrorCode.ORDER_NOT_FOUND));

    mockMvc
        .perform(get("/api/orders/" + ORDER_ID))
        .andExpect(status().isNotFound())
        .andExpect(header().string("X-Error-Code", "order_not_found"));
  }

  /** 下單請求：帶冪等鍵，沒有 body。 */
  private static MockHttpServletRequestBuilder placeOrder() {
    return post("/api/activities/" + ACTIVITY_ID + "/orders").header("Idempotency-Key", "test-key");
  }

  private static OrderResponse sampleOrder() {
    return new OrderResponse(
        ORDER_ID,
        ACTIVITY_ID,
        USER_ID,
        OrderStatus.CREATED,
        Instant.parse("2026-12-24T03:00:00.123456Z"));
  }
}
