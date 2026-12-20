package io.github.kaisheng.flashsale.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.kaisheng.flashsale.TestcontainersInitializer;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ContextConfiguration;

/**
 * 下單的端到端測試：真的 HTTP、真的 SQL Server 與 Redis（測試容器）。
 *
 * <p>每個測試自己建一個新活動，用活動區分資料，不假設資料庫是空的，也不清資料。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = TestcontainersInitializer.class)
class OrderApiTest {

  @LocalServerPort private int port;

  @Autowired private JdbcClient jdbc;

  private ApiClient api;

  @BeforeEach
  void setUp() {
    api = new ApiClient(port);
  }

  /** A. 防超賣：名額 100，1,000 個不同的人同時下單，剛好成立 100 筆，其餘 900 個 sold_out。 */
  @Test
  void thousandUsersCompetingForHundredSeatsGetExactlyHundredOrders() throws Exception {
    var activityId = createOpenActivity(100);

    var startedAt = System.nanoTime();
    var responses = Concurrently.run(1000, i -> api.placeOrder(activityId, UUID.randomUUID()));
    var elapsed = Duration.ofNanos(System.nanoTime() - startedAt);

    var created = count(responses, r -> r.status() == 201);
    var soldOut = count(responses, r -> r.status() == 409 && "sold_out".equals(r.errorCode()));
    report("A 1000 users / 100 seats", responses, elapsed);
    assertThat(created).isEqualTo(100);
    assertThat(soldOut).isEqualTo(900);
    assertThat(orderCount(activityId)).isEqualTo(100);
    assertThat(distinctOrderUsers(activityId)).isEqualTo(100);
    assertThat(remainingQuota(activityId)).isZero();
  }

  /** B. 同一個人用 50 個不同的冪等鍵同時下單：只成立 1 筆，其餘 order_already_exists，名額只扣 1。 */
  @Test
  void sameUserWithFiftyKeysGetsExactlyOneOrder() throws Exception {
    var activityId = createOpenActivity(10);
    var userId = UUID.randomUUID();

    var startedAt = System.nanoTime();
    var responses = Concurrently.run(50, i -> api.placeOrder(activityId, userId));
    var elapsed = Duration.ofNanos(System.nanoTime() - startedAt);

    var created = count(responses, r -> r.status() == 201);
    var duplicated =
        count(responses, r -> r.status() == 409 && "order_already_exists".equals(r.errorCode()));
    report("B same user x50", responses, elapsed);
    assertThat(created).isEqualTo(1);
    assertThat(duplicated).isEqualTo(49);
    assertThat(orderCount(activityId)).isEqualTo(1);
    assertThat(remainingQuota(activityId)).isEqualTo(9);
  }

  /** C. 活動還沒開始：409 activity_not_open，名額不變。 */
  @Test
  void orderBeforeStartIsRejected() {
    var now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    var activityId =
        api.createActivity(
                uniqueCode(), 10, now.plus(Duration.ofDays(1)), now.plus(Duration.ofDays(2)))
            .id();

    var response = api.placeOrder(activityId, UUID.randomUUID());

    assertThat(response.status()).isEqualTo(409);
    assertThat(response.errorCode()).isEqualTo("activity_not_open");
    assertThat(remainingQuota(activityId)).isEqualTo(10);
  }

  /** C. 活動已結束：409 activity_not_open，名額不變。 */
  @Test
  void orderAfterEndIsRejected() {
    var now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    var activityId =
        api.createActivity(
                uniqueCode(), 10, now.minus(Duration.ofDays(2)), now.minus(Duration.ofDays(1)))
            .id();

    var response = api.placeOrder(activityId, UUID.randomUUID());

    assertThat(response.status()).isEqualTo(409);
    assertThat(response.errorCode()).isEqualTo("activity_not_open");
    assertThat(remainingQuota(activityId)).isEqualTo(10);
  }

  /** C. 活動不存在：404 activity_not_found。 */
  @Test
  void orderForUnknownActivityIsNotFound() {
    var response = api.placeOrder(UUID.randomUUID(), UUID.randomUUID());

    assertThat(response.status()).isEqualTo(404);
    assertThat(response.errorCode()).isEqualTo("activity_not_found");
  }

  /** C. 名額為 0：名額 1 的活動被第一個人買走後，第二個人 409 sold_out。 */
  @Test
  void orderWhenNoQuotaLeftIsSoldOut() {
    var activityId = createOpenActivity(1);
    assertThat(api.placeOrder(activityId, UUID.randomUUID()).status()).isEqualTo(201);

    var response = api.placeOrder(activityId, UUID.randomUUID());

    assertThat(response.status()).isEqualTo(409);
    assertThat(response.errorCode()).isEqualTo("sold_out");
    assertThat(remainingQuota(activityId)).isZero();
    assertThat(orderCount(activityId)).isEqualTo(1);
  }

  /** 下單成功：201，Location 指向訂單網址，用它查回來的內容與建立時相同。 */
  @Test
  void placedOrderCanBeFetchedFromLocation() {
    var activityId = createOpenActivity(10);
    var userId = UUID.randomUUID();

    var created = api.placeOrder(activityId, userId);

    assertThat(created.status()).isEqualTo(201);
    var orderId = created.id();
    assertThat(created.header("Location")).isEqualTo(api.baseUrl() + "/api/orders/" + orderId);
    assertThat(created.json())
        .containsEntry("activityId", activityId.toString())
        .containsEntry("userId", userId.toString())
        .containsEntry("status", "CREATED")
        .containsKey("createdAt");
    var fetched = api.getOrder(orderId);
    assertThat(fetched.status()).isEqualTo(200);
    assertThat(fetched.json()).isEqualTo(created.json());
  }

  /** 刪除已經有訂單的活動：409 activity_has_orders，活動仍然存在、訂單也還在。 */
  @Test
  void deletingActivityWithOrdersIsRejected() {
    var now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    var created =
        api.createActivity(
            uniqueCode(), 10, now.minus(Duration.ofHours(1)), now.plus(Duration.ofHours(1)));
    var activityId = created.id();
    assertThat(api.placeOrder(activityId, UUID.randomUUID()).status()).isEqualTo(201);

    var response = api.deleteActivity(activityId, created.header("ETag"));

    assertThat(response.status()).isEqualTo(409);
    assertThat(response.errorCode()).isEqualTo("activity_has_orders");
    assertThat(api.getActivity(activityId).status()).isEqualTo(200);
    assertThat(orderCount(activityId)).isEqualTo(1);
  }

  /** 查不到的訂單：404 order_not_found。 */
  @Test
  void unknownOrderIsNotFound() {
    var response = api.getOrder(UUID.randomUUID());

    assertThat(response.status()).isEqualTo(404);
    assertThat(response.errorCode()).isEqualTo("order_not_found");
  }

  /**
   * 管理端拿下單前取得的 ETag 修改活動：期間成交的名額不會被蓋回去。
   *
   * <p>下單只扣剩餘名額、不改版本號，所以舊的 ETag 仍然有效；修改後的剩餘名額必須是「總名額 − 已售出」。
   */
  @Test
  void updateAfterOrdersKeepsSoldSeats() {
    var now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    var startsAt = now.minus(Duration.ofHours(1));
    var endsAt = now.plus(Duration.ofHours(1));
    var created = api.createActivity(uniqueCode(), 10, startsAt, endsAt);
    var activityId = created.id();
    var etag = created.header("ETag");
    for (int i = 0; i < 3; i++) {
      assertThat(api.placeOrder(activityId, UUID.randomUUID()).status()).isEqualTo(201);
    }

    var updated = api.updateActivity(activityId, etag, "改名後的活動", 10, startsAt, endsAt);

    assertThat(updated.status()).isEqualTo(200);
    assertThat(updated.json()).containsEntry("name", "改名後的活動").containsEntry("remainingQuota", 7);
    assertThat(remainingQuota(activityId)).isEqualTo(7);
  }

  /** 修改總名額：剩餘名額跟著增減；新的總名額小於已售出數量時 409 total_quota_below_sold，資料不變。 */
  @Test
  void changingTotalQuotaAdjustsRemainingAndCannotGoBelowSold() {
    var now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    var startsAt = now.minus(Duration.ofHours(1));
    var endsAt = now.plus(Duration.ofHours(1));
    var created = api.createActivity(uniqueCode(), 10, startsAt, endsAt);
    var activityId = created.id();
    for (int i = 0; i < 3; i++) {
      assertThat(api.placeOrder(activityId, UUID.randomUUID()).status()).isEqualTo(201);
    }

    var raised = api.updateActivity(activityId, created.header("ETag"), "加碼", 20, startsAt, endsAt);
    assertThat(raised.status()).isEqualTo(200);
    assertThat(raised.json()).containsEntry("totalQuota", 20).containsEntry("remainingQuota", 17);

    var lowered = api.updateActivity(activityId, raised.header("ETag"), "減碼", 3, startsAt, endsAt);
    assertThat(lowered.status()).isEqualTo(200);
    assertThat(lowered.json()).containsEntry("totalQuota", 3).containsEntry("remainingQuota", 0);

    var belowSold =
        api.updateActivity(activityId, lowered.header("ETag"), "太少", 2, startsAt, endsAt);
    assertThat(belowSold.status()).isEqualTo(409);
    assertThat(belowSold.errorCode()).isEqualTo("total_quota_below_sold");
    assertThat(api.getActivity(activityId).json())
        .containsEntry("name", "減碼")
        .containsEntry("totalQuota", 3)
        .containsEntry("remainingQuota", 0);
  }

  /** 建立一個現在正在進行中的活動，回傳對外 id。 */
  private UUID createOpenActivity(int totalQuota) {
    var now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    var response =
        api.createActivity(
            uniqueCode(),
            totalQuota,
            now.minus(Duration.ofHours(1)),
            now.plus(Duration.ofHours(1)));
    assertThat(response.status()).isEqualTo(201);
    return response.id();
  }

  private long orderCount(UUID activityId) {
    return jdbc.sql(
            "SELECT COUNT(*) FROM orders o JOIN activity a ON a.id = o.activity_id"
                + " WHERE a.public_id = ?")
        .param(activityId.toString())
        .query(Long.class)
        .single();
  }

  private long distinctOrderUsers(UUID activityId) {
    return jdbc.sql(
            "SELECT COUNT(DISTINCT o.user_id) FROM orders o JOIN activity a ON a.id = o.activity_id"
                + " WHERE a.public_id = ?")
        .param(activityId.toString())
        .query(Long.class)
        .single();
  }

  private int remainingQuota(UUID activityId) {
    return jdbc.sql("SELECT remaining_quota FROM activity WHERE public_id = ?")
        .param(activityId.toString())
        .query(Integer.class)
        .single();
  }

  private static long count(List<ApiResponse> responses, Predicate<ApiResponse> condition) {
    return responses.stream().filter(condition).count();
  }

  /** 把各狀態碼與錯誤代碼的數量、執行時間印到測試輸出，PR 說明引用這裡的數字。 */
  private static void report(String scenario, List<ApiResponse> responses, Duration elapsed) {
    var summary =
        responses.stream()
            .collect(
                Collectors.groupingBy(
                    r -> r.status() + (r.errorCode() == null ? "" : " " + r.errorCode()),
                    TreeMap::new,
                    Collectors.counting()));
    System.out.printf("[concurrency] %s: %s in %d ms%n", scenario, summary, elapsed.toMillis());
  }

  /** 每次產生不同的活動代碼，不跟資料庫裡既有的資料撞到唯一索引。 */
  private static String uniqueCode() {
    return "T-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
  }
}
