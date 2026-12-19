package io.github.kaisheng.flashsale.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.kaisheng.flashsale.common.idempotency.IdempotencyConfig;
import io.github.kaisheng.flashsale.common.idempotency.IdempotencyStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ApiResponseTestController.class)
@Import(IdempotencyConfig.class)
class CorrelationIdFilterTest {

  private static final String HEADER = "X-Correlation-Id";
  private static final String ALLOWED_FORMAT = "[A-Za-z0-9._-]{1,64}";

  @Autowired private MockMvc mockMvc;

  // 冪等 Filter 屬於 Web 層，會一起載入；這裡不測冪等，用 Mockito 假造存放，預設一律「搶占成功」
  @MockitoBean private IdempotencyStore idempotencyStore;

  @Test
  void reusesValidIncomingId() throws Exception {
    mockMvc
        .perform(get("/test/correlation-id").header(HEADER, "abc-123_X.y"))
        .andExpect(header().string(HEADER, "abc-123_X.y"))
        .andExpect(content().string("abc-123_X.y"));
  }

  @Test
  void generatesIdWhenHeaderIsMissing() throws Exception {
    var result = mockMvc.perform(get("/test/correlation-id")).andReturn();

    var id = result.getResponse().getHeader(HEADER);
    assertThat(id).matches(ALLOWED_FORMAT);
    assertThat(result.getResponse().getContentAsString()).isEqualTo(id);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "has space",
        "中文",
        "id;drop",
        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
      })
  void regeneratesIdWhenIncomingIdIsInvalid(String invalidId) throws Exception {
    var result = mockMvc.perform(get("/test/correlation-id").header(HEADER, invalidId)).andReturn();

    var id = result.getResponse().getHeader(HEADER);
    assertThat(id).isNotEqualTo(invalidId).matches(ALLOWED_FORMAT);
  }

  @Test
  void addsHeaderToErrorResponses() throws Exception {
    mockMvc
        .perform(get("/test/unexpected").header(HEADER, "trace-1"))
        .andExpect(status().isInternalServerError())
        .andExpect(header().string(HEADER, "trace-1"));
  }

  @Test
  void clearsMdcAfterRequest() throws Exception {
    mockMvc.perform(get("/test/correlation-id").header(HEADER, "trace-2"));

    assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull();
  }
}
