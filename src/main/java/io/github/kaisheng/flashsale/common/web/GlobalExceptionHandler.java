package io.github.kaisheng.flashsale.common.web;

import io.github.kaisheng.flashsale.common.error.ApiErrorCode;
import io.github.kaisheng.flashsale.common.error.BusinessException;
import io.github.kaisheng.flashsale.common.error.ValidationDetailCode;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** 把所有例外統一轉成 docs/api-response.md 定義的失敗回應，並帶上 {@code X-Error-Code} 標頭。 */
@RestControllerAdvice
public class GlobalExceptionHandler {

  static final String ERROR_CODE_HEADER = "X-Error-Code";

  private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

  @ExceptionHandler(BusinessException.class)
  ResponseEntity<ApiErrorResponse> handleBusiness(BusinessException ex) {
    return respond(ex.errorCode(), ex.getMessage(), ex.target(), null);
  }

  @ExceptionHandler(MethodArgumentNotValidException.class)
  ResponseEntity<ApiErrorResponse> handleInvalidBody(MethodArgumentNotValidException ex) {
    var details =
        ex.getBindingResult().getAllErrors().stream()
            .map(error -> validationDetail(error, null))
            .toList();
    return respond(ApiErrorCode.VALIDATION_FAILED, null, null, details);
  }

  @ExceptionHandler(HandlerMethodValidationException.class)
  ResponseEntity<ApiErrorResponse> handleInvalidParameters(HandlerMethodValidationException ex) {
    var details =
        ex.getParameterValidationResults().stream()
            .flatMap(result ->
                result.getResolvableErrors().stream()
                    .map(error ->
                        validationDetail(error, result.getMethodParameter().getParameterName())))
            .toList();
    return respond(ApiErrorCode.VALIDATION_FAILED, null, null, details);
  }

  @ExceptionHandler(MethodArgumentTypeMismatchException.class)
  ResponseEntity<ApiErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
    return invalidParameter(ValidationDetailCode.INVALID_FORMAT, ex.getName(), "參數格式錯誤");
  }

  @ExceptionHandler(MissingServletRequestParameterException.class)
  ResponseEntity<ApiErrorResponse> handleMissingParameter(
      MissingServletRequestParameterException ex) {
    return invalidParameter(ValidationDetailCode.REQUIRED, ex.getParameterName(), "缺少必要參數");
  }

  @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
  ResponseEntity<ApiErrorResponse> handleUnsupportedMediaType(
      HttpMediaTypeNotSupportedException ex) {
    return respond(ApiErrorCode.UNSUPPORTED_MEDIA_TYPE, null, null, null);
  }

  @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
  ResponseEntity<ApiErrorResponse> handleNotAcceptable(HttpMediaTypeNotAcceptableException ex) {
    return respond(ApiErrorCode.NOT_ACCEPTABLE, null, null, null);
  }

  @ExceptionHandler(HttpMessageNotReadableException.class)
  ResponseEntity<ApiErrorResponse> handleUnreadableBody(HttpMessageNotReadableException ex) {
    return respond(ApiErrorCode.VALIDATION_FAILED, "請求內容無法解析", null, null);
  }

  @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
  ResponseEntity<ApiErrorResponse> handleNotFound(Exception ex) {
    return respond(ApiErrorCode.NOT_FOUND, null, null, null);
  }

  @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
  ResponseEntity<ApiErrorResponse> handleMethodNotAllowed(
      HttpRequestMethodNotSupportedException ex) {
    var code = ApiErrorCode.METHOD_NOT_ALLOWED;
    var supported = ex.getSupportedHttpMethods();
    // HTTP 規範要求 405 回應帶 Allow 標頭，列出支援的方法
    var allowed = supported == null ? new HttpMethod[0] : supported.toArray(HttpMethod[]::new);
    return ResponseEntity.status(code.httpStatus())
        .header(ERROR_CODE_HEADER, code.code())
        .contentType(MediaType.APPLICATION_JSON)
        .allow(allowed)
        .body(body(code, null, null, null));
  }

  @ExceptionHandler(Exception.class)
  ResponseEntity<ApiErrorResponse> handleUnexpected(Exception ex) {
    // Spring 自己的例外多半實作 ErrorResponse 並帶狀態碼；4xx 是用戶端的錯，沿用該狀態碼，不算伺服器錯誤
    if (ex instanceof ErrorResponse framework && framework.getStatusCode().is4xxClientError()) {
      log.debug("Client error from framework: {}", ex.toString());
      var code = ApiErrorCode.INVALID_REQUEST;
      return respond(code, framework.getStatusCode(), body(code, null, null, null));
    }
    // 例外內容可能含內部資訊，只寫 log，回應一律用固定訊息
    log.error("Unhandled exception", ex);
    return respond(ApiErrorCode.INTERNAL_ERROR, null, null, null);
  }

  private static ResponseEntity<ApiErrorResponse> invalidParameter(
      ValidationDetailCode detailCode, String name, String message) {
    var detail = new ErrorDetail(detailCode.code(), message, name);
    return respond(ApiErrorCode.VALIDATION_FAILED, null, null, List.of(detail));
  }

  private static ErrorDetail validationDetail(
      MessageSourceResolvable error, String fallbackTarget) {
    var target = error instanceof FieldError fieldError ? fieldError.getField() : fallbackTarget;
    return new ErrorDetail(
        ValidationDetailCode.fromConstraint(constraintName(error)).code(),
        error.getDefaultMessage(),
        target);
  }

  // Bean Validation 產生的錯誤，codes 由具體到一般排列，最後一個是驗證註解的簡單名稱，例如 NotBlank
  private static String constraintName(MessageSourceResolvable error) {
    var codes = error.getCodes();
    return codes == null || codes.length == 0 ? null : codes[codes.length - 1];
  }

  private static ResponseEntity<ApiErrorResponse> respond(
      ApiErrorCode code, String message, String target, List<ErrorDetail> details) {
    return respond(code, code.httpStatus(), body(code, message, target, details));
  }

  private static ResponseEntity<ApiErrorResponse> respond(
      ApiErrorCode code, HttpStatusCode status, ApiErrorResponse body) {
    // 明確指定 Content-Type：用戶端的 Accept 不含 JSON 時（406），錯誤回應仍能輸出，不會再次失敗
    return ResponseEntity.status(status)
        .header(ERROR_CODE_HEADER, code.code())
        .contentType(MediaType.APPLICATION_JSON)
        .body(body);
  }

  private static ApiErrorResponse body(
      ApiErrorCode code, String message, String target, List<ErrorDetail> details) {
    var resolvedMessage = message == null ? code.defaultMessage() : message;
    return new ApiErrorResponse(new ErrorDetail(code.code(), resolvedMessage, target, details));
  }
}
