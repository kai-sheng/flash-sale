package io.github.kaisheng.flashsale.common.web;

import io.github.kaisheng.flashsale.common.error.ApiErrorCode;
import io.github.kaisheng.flashsale.common.error.BusinessException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Past;
import java.time.LocalDate;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** 只給測試用：觸發各種成功與失敗情況，驗證回應格式。 */
@RestController
@RequestMapping("/test")
class ApiResponseTestController {

  record SampleRequest(
      @NotBlank String name, @Min(1) int quantity, @Email String email, @Past LocalDate since) {}

  record SampleResponse(String name, String note) {}

  @GetMapping("/sample")
  SampleResponse sample() {
    return new SampleResponse("sample", null);
  }

  @GetMapping("/business")
  void business() {
    throw new BusinessException(ApiErrorCode.SOLD_OUT, "活動 1 名額已滿", "activityId");
  }

  @GetMapping("/business-without-target")
  void businessWithoutTarget() {
    throw new BusinessException(ApiErrorCode.ORDER_NOT_FOUND);
  }

  @PostMapping("/body")
  void body(@Valid @RequestBody SampleRequest request) {}

  @GetMapping("/param")
  void param(@RequestParam @Min(1) int size) {}

  @GetMapping("/header")
  void header(@RequestHeader("X-Sample") String sample) {}

  @GetMapping("/gone")
  void gone() {
    // 框架定義、帶 4xx 狀態碼、但沒有專屬錯誤碼的例外
    throw new ResponseStatusException(HttpStatus.GONE);
  }

  @GetMapping("/unexpected")
  void unexpected() {
    throw new IllegalStateException("資料庫密碼錯誤：secret-detail");
  }

  @GetMapping("/correlation-id")
  String correlationId() {
    return MDC.get(CorrelationIdFilter.MDC_KEY);
  }
}
