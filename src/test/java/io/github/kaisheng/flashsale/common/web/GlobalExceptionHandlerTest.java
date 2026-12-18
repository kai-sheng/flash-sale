package io.github.kaisheng.flashsale.common.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ApiResponseTestController.class)
class GlobalExceptionHandlerTest {

  @Autowired private MockMvc mockMvc;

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
  void invalidBodyReturnsOneDetailPerField() throws Exception {
    mockMvc
        .perform(
            post("/test/body")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\" \",\"quantity\":0}"))
        .andExpect(status().isBadRequest())
        .andExpect(header().string("X-Error-Code", "validation_failed"))
        .andExpect(jsonPath("$.error.code").value("validation_failed"))
        .andExpect(jsonPath("$.error.details.length()").value(2))
        .andExpect(
            jsonPath("$.error.details[?(@.target == 'name')].code").value("validation_failed"))
        .andExpect(jsonPath("$.error.details[?(@.target == 'quantity')]").exists());
  }

  @Test
  void invalidParamReturnsDetailWithParamName() throws Exception {
    mockMvc
        .perform(get("/test/param").param("size", "0"))
        .andExpect(status().isBadRequest())
        .andExpect(header().string("X-Error-Code", "validation_failed"))
        .andExpect(jsonPath("$.error.details.length()").value(1))
        .andExpect(jsonPath("$.error.details[0].target").value("size"));
  }

  @Test
  void paramWithWrongTypeReturnsValidationFailed() throws Exception {
    mockMvc
        .perform(get("/test/param").param("size", "abc"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("validation_failed"))
        .andExpect(jsonPath("$.error.details[0].target").value("size"));
  }

  @Test
  void missingParamReturnsValidationFailed() throws Exception {
    mockMvc
        .perform(get("/test/param"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("validation_failed"))
        .andExpect(jsonPath("$.error.details[0].target").value("size"));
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
  void unexpectedExceptionReturnsFixedInternalErrorWithoutLeakingDetails() throws Exception {
    mockMvc
        .perform(get("/test/unexpected"))
        .andExpect(status().isInternalServerError())
        .andExpect(header().string("X-Error-Code", "internal_error"))
        .andExpect(
            content()
                .json("{\"error\":{\"code\":\"internal_error\",\"message\":\"內部伺服器錯誤\"}}", true))
        .andExpect(content().string(not(containsString("secret-detail"))));
  }
}
