package io.github.kaisheng.flashsale.api;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * 測試用的 HTTP 用戶端：對隨機埠啟動的應用程式送真的 HTTP 請求，經過 Filter、Controller、Service、資料庫與 Redis。
 *
 * <p>用 JDK 內建的 {@link HttpClient}，可以同時從很多個執行緒呼叫。固定用 HTTP/1.1，不嘗試升級成 HTTP/2。
 */
final class ApiClient {

  private static final Duration TIMEOUT = Duration.ofSeconds(60);

  private final HttpClient http =
      HttpClient.newBuilder()
          .version(HttpClient.Version.HTTP_1_1)
          .connectTimeout(Duration.ofSeconds(10))
          .build();

  private final String baseUrl;

  ApiClient(int port) {
    this.baseUrl = "http://localhost:" + port;
  }

  /** 服務的根網址，例如 {@code http://localhost:54321}。 */
  String baseUrl() {
    return baseUrl;
  }

  /** 新增活動，帶一個新的冪等鍵。 */
  ApiResponse createActivity(String code, int totalQuota, Instant startsAt, Instant endsAt) {
    return createActivity(code, totalQuota, startsAt, endsAt, UUID.randomUUID().toString());
  }

  /** 新增活動，冪等鍵由呼叫端指定。 */
  ApiResponse createActivity(
      String code, int totalQuota, Instant startsAt, Instant endsAt, String idempotencyKey) {
    return send(
        "POST",
        "/api/activities",
        Map.of("Idempotency-Key", idempotencyKey, "Content-Type", "application/json"),
        activityJson(code, "聖誕節限量搶購", totalQuota, startsAt, endsAt));
  }

  /** 修改活動：名稱與總名額由呼叫端指定，時間沿用呼叫端給的值。 */
  ApiResponse updateActivity(
      UUID id, String ifMatch, String name, int totalQuota, Instant startsAt, Instant endsAt) {
    return send(
        "PUT",
        "/api/activities/" + id,
        Map.of("If-Match", ifMatch, "Content-Type", "application/json"),
        activityJson(null, name, totalQuota, startsAt, endsAt));
  }

  /** 刪除活動。 */
  ApiResponse deleteActivity(UUID id, String ifMatch) {
    return send("DELETE", "/api/activities/" + id, Map.of("If-Match", ifMatch), null);
  }

  /** 查詢單一活動。 */
  ApiResponse getActivity(UUID id) {
    return send("GET", "/api/activities/" + id, Map.of(), null);
  }

  /** 下單，帶一個新的冪等鍵。 */
  ApiResponse placeOrder(UUID activityId, UUID userId) {
    return placeOrder(activityId, userId, UUID.randomUUID().toString());
  }

  /** 下單，冪等鍵由呼叫端指定。 */
  ApiResponse placeOrder(UUID activityId, UUID userId, String idempotencyKey) {
    return send(
        "POST",
        "/api/activities/" + activityId + "/orders",
        Map.of("Idempotency-Key", idempotencyKey, "X-User-Id", userId.toString()),
        null);
  }

  /** 查詢單一訂單。 */
  ApiResponse getOrder(UUID orderId) {
    return send("GET", "/api/orders/" + orderId, Map.of(), null);
  }

  /** 送出一個請求；body 為 null 時不帶 body。網路錯誤包成 unchecked 例外，讓並發測試的工作可以直接呼叫。 */
  ApiResponse send(String method, String path, Map<String, String> headers, String body) {
    var builder =
        HttpRequest.newBuilder(URI.create(baseUrl + path))
            .timeout(TIMEOUT)
            .method(
                method,
                body == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body));
    headers.forEach(builder::header);
    try {
      var response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
      return new ApiResponse(response.statusCode(), response.headers(), response.body());
    } catch (IOException ex) {
      throw new UncheckedIOException(ex);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("interrupted while waiting for response", ex);
    }
  }

  /** 組活動的 JSON；code 為 null 時不輸出（修改請求沒有 code）。 */
  private static String activityJson(
      String code, String name, int totalQuota, Instant startsAt, Instant endsAt) {
    var codeField = code == null ? "" : "\"code\": \"" + code + "\",";
    return """
    {
      %s
      "name": "%s",
      "organizerEmail": "event@example.com",
      "startsAt": "%s",
      "endsAt": "%s",
      "totalQuota": %d
    }
    """
        .formatted(codeField, name, startsAt, endsAt, totalQuota);
  }
}
