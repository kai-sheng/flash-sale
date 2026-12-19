package io.github.kaisheng.flashsale.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.kaisheng.flashsale.common.error.ApiErrorCode;
import io.github.kaisheng.flashsale.common.idempotency.IdempotencyConfig;
import io.github.kaisheng.flashsale.common.idempotency.IdempotencyStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ApiResponseTestController.class)
@Import(IdempotencyConfig.class)
@ExtendWith(OutputCaptureExtension.class)
class GlobalExceptionHandlerTest {

  @Autowired private MockMvc mockMvc;

  // 冪等 Filter 屬於 Web 層，會一起載入；這裡不測冪等，用 Mockito 假造存放，預設一律「搶占成功」
  @MockitoBean private IdempotencyStore idempotencyStore;

  @Test
  void omitsNullFieldsInSuccessResponse() throws Exception {
    mockMvc
        .perform(get("/test/sample"))
        .andExpect(status().isOk())
        .andExpect(content().json("{\"name\":\"sample\"}", true));
  }

  @Test
  void businessExceptionReturnsMappedStatusAndError() throws Exception {
    mockMvc
        .perform(get("/test/business"))
        .andExpect(status().isConflict())
        .andExpect(header().string("X-Error-Code", "sold_out"))
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(
            content()
                .json(
                    """
                    {"error":{"code":"sold_out","message":"活動 1 名額已滿","target":"activityId"}}
                    """,
                    true));
  }

  @Test
  void omitsNullTargetAndDetails() throws Exception {
    mockMvc
        .perform(get("/test/business-without-target"))
        .andExpect(status().isNotFound())
        .andExpect(header().string("X-Error-Code", "order_not_found"))
        .andExpect(
            content()
                .json("{\"error\":{\"code\":\"order_not_found\",\"message\":\"訂單不存在\"}}", true));
  }

  @Test
  void invalidBodyReturnsOneDetailPerFieldWithItsOwnCode() throws Exception {
    mockMvc
        .perform(
            post("/test/body")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"name":" ","quantity":0,"email":"not-an-email","since":"2999-01-01"}
                    """))
        .andExpect(status().isBadRequest())
        .andExpect(header().string("X-Error-Code", "validation_failed"))
        .andExpect(jsonPath("$.error.code").value("validation_failed"))
        .andExpect(jsonPath("$.error.details.length()").value(4))
        .andExpect(jsonPath("$.error.details[?(@.target == 'name')].code").value("required"))
        .andExpect(
            jsonPath("$.error.details[?(@.target == 'quantity')].code").value("out_of_range"))
        .andExpect(jsonPath("$.error.details[?(@.target == 'email')].code").value("invalid_format"))
        .andExpect(jsonPath("$.error.details[?(@.target == 'since')].code").value("invalid_value"));
  }

  @Test
  void validationMessageIsTraditionalChineseRegardlessOfAcceptLanguage() throws Exception {
    mockMvc
        .perform(
            post("/test/body")
                .header("Accept-Language", "en")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\" \",\"quantity\":1}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.details[0].target").value("name"))
        .andExpect(jsonPath("$.error.details[0].message").value("不得空白"));
  }

  @Test
  void invalidParamReturnsDetailWithParamName() throws Exception {
    mockMvc
        .perform(get("/test/param").param("size", "0"))
        .andExpect(status().isBadRequest())
        .andExpect(header().string("X-Error-Code", "validation_failed"))
        .andExpect(jsonPath("$.error.details.length()").value(1))
        .andExpect(jsonPath("$.error.details[0].code").value("out_of_range"))
        .andExpect(jsonPath("$.error.details[0].target").value("size"));
  }

  @Test
  void paramWithWrongTypeReturnsInvalidFormat() throws Exception {
    mockMvc
        .perform(get("/test/param").param("size", "abc"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("validation_failed"))
        .andExpect(jsonPath("$.error.details[0].code").value("invalid_format"))
        .andExpect(jsonPath("$.error.details[0].target").value("size"));
  }

  @Test
  void missingParamReturnsRequired() throws Exception {
    mockMvc
        .perform(get("/test/param"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("validation_failed"))
        .andExpect(jsonPath("$.error.details[0].code").value("required"))
        .andExpect(jsonPath("$.error.details[0].target").value("size"));
  }

  @Test
  void missingHeaderReturnsRequired(CapturedOutput output) throws Exception {
    mockMvc
        .perform(get("/test/header"))
        .andExpect(status().isBadRequest())
        .andExpect(header().string("X-Error-Code", "validation_failed"))
        .andExpect(jsonPath("$.error.code").value("validation_failed"))
        .andExpect(jsonPath("$.error.details[0].code").value("required"))
        .andExpect(jsonPath("$.error.details[0].target").value("X-Sample"));

    assertThat(output.getAll()).doesNotContain("WARN [").doesNotContain("ERROR");
  }

  @Test
  void unsupportedContentTypeReturns415WithoutErrorLog(CapturedOutput output) throws Exception {
    mockMvc
        .perform(post("/test/body").contentType(MediaType.TEXT_PLAIN).content("name"))
        .andExpect(status().isUnsupportedMediaType())
        .andExpect(header().string("X-Error-Code", "unsupported_media_type"))
        .andExpect(jsonPath("$.error.code").value("unsupported_media_type"));

    assertThat(output.getAll()).doesNotContain("ERROR");
  }

  @Test
  void notAcceptableReturns406WithoutErrorLog(CapturedOutput output) throws Exception {
    mockMvc
        .perform(get("/test/sample").accept(MediaType.APPLICATION_XML))
        .andExpect(status().isNotAcceptable())
        .andExpect(header().string("X-Error-Code", "not_acceptable"))
        .andExpect(jsonPath("$.error.code").value("not_acceptable"));

    assertThat(output.getAll()).doesNotContain("ERROR");
  }

  @Test
  void unclassifiedFrameworkClientErrorKeepsItsStatusAndLogsWarnWithExceptionType(
      CapturedOutput output) throws Exception {
    mockMvc
        .perform(get("/test/gone"))
        .andExpect(status().isGone())
        .andExpect(header().string("X-Error-Code", "invalid_request"))
        .andExpect(jsonPath("$.error.code").value("invalid_request"));

    // 沒歸類到的情況要看得見：WARN 帶例外類別名稱，照名稱補專屬處理；但不算伺服器錯誤
    assertThat(output.getAll())
        .contains("WARN [")
        .contains("org.springframework.web.server.ResponseStatusException")
        .doesNotContain("ERROR");
  }

  @Test
  void invalidRequestCodeIsNotDefinedInApiErrorCode() {
    // invalid_request 的狀態碼不固定，所以不放進列舉；確認不會跟列舉裡的代碼撞名
    assertThat(ApiErrorCode.fromCode(GlobalExceptionHandler.INVALID_REQUEST_CODE)).isEmpty();
  }

  @Test
  void unreadableBodyReturnsValidationFailed() throws Exception {
    mockMvc
        .perform(post("/test/body").contentType(MediaType.APPLICATION_JSON).content("{not json"))
        .andExpect(status().isBadRequest())
        .andExpect(header().string("X-Error-Code", "validation_failed"))
        .andExpect(jsonPath("$.error.code").value("validation_failed"));
  }

  @Test
  void unknownPathReturnsNotFound() throws Exception {
    mockMvc
        .perform(get("/no-such-path"))
        .andExpect(status().isNotFound())
        .andExpect(header().string("X-Error-Code", "not_found"))
        .andExpect(jsonPath("$.error.code").value("not_found"));
  }

  @Test
  void unsupportedMethodReturnsMethodNotAllowed() throws Exception {
    mockMvc
        .perform(delete("/test/sample"))
        .andExpect(status().isMethodNotAllowed())
        .andExpect(header().string("X-Error-Code", "method_not_allowed"))
        .andExpect(jsonPath("$.error.code").value("method_not_allowed"));
  }

  @Test
  void unexpectedExceptionReturnsFixedInternalErrorWithoutLeakingDetails(CapturedOutput output)
      throws Exception {
    mockMvc
        .perform(get("/test/unexpected"))
        .andExpect(status().isInternalServerError())
        .andExpect(header().string("X-Error-Code", "internal_error"))
        .andExpect(
            content()
                .json("{\"error\":{\"code\":\"internal_error\",\"message\":\"內部伺服器錯誤\"}}", true))
        .andExpect(content().string(not(containsString("secret-detail"))));

    // 對照組：證明 log 擷取有效，上面幾個「不產生 ERROR log」的斷言不是空轉
    assertThat(output.getAll()).contains("ERROR").contains("Unhandled exception");
  }
}
