package io.github.kaisheng.flashsale.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import io.github.kaisheng.flashsale.TestcontainersInitializer;
import io.github.kaisheng.flashsale.service.ActivityService;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * 活動 API 的端到端測試：真的 HTTP、真的 SQL Server 與 Redis（測試容器）。
 *
 * <p>{@code @MockitoSpyBean} 包住真的 ActivityService：行為不變，只多記錄被呼叫幾次，用來證明重送的請求沒有進到 Service。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = TestcontainersInitializer.class)
class ActivityApiTest {

  private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.SECONDS);
  private static final Instant STARTS_AT = NOW.plus(Duration.ofDays(1));
  private static final Instant ENDS_AT = NOW.plus(Duration.ofDays(2));

  @LocalServerPort private int port;

  @Autowired private JdbcClient jdbc;

  @MockitoSpyBean private ActivityService activityService;

  private ApiClient api;

  @BeforeEach
  void setUp() {
    api = new ApiClient(port);
  }

  /** 一路到底：新增後查得到；帶舊的 If-Match 修改回 412；同一個冪等鍵送兩次，資料庫只有一筆。 */
  @Test
  void createReadUpdateAndReplayEndToEnd() {
    var code = uniqueCode();
    var key = UUID.randomUUID().toString();

    var created = api.createActivity(code, 100, STARTS_AT, ENDS_AT, key);
    assertThat(created.status()).isEqualTo(201);
    assertThat(created.header("ETag")).isEqualTo("\"0\"");
    var id = created.id();
    assertThat(created.header("Location")).isEqualTo(api.baseUrl() + "/api/activities/" + id);

    var fetched = api.getActivity(id);
    assertThat(fetched.status()).isEqualTo(200);
    assertThat(fetched.json()).isEqualTo(created.json());

    var updated = api.updateActivity(id, "\"0\"", "聖誕節加碼", 200, STARTS_AT, ENDS_AT);
    assertThat(updated.status()).isEqualTo(200);
    assertThat(updated.header("ETag")).isEqualTo("\"1\"");

    var stale = api.updateActivity(id, "\"0\"", "拿舊版本改", 300, STARTS_AT, ENDS_AT);
    assertThat(stale.status()).isEqualTo(412);
    assertThat(stale.errorCode()).isEqualTo("precondition_failed");

    var replayed = api.createActivity(code, 100, STARTS_AT, ENDS_AT, key);
    assertThat(replayed.status()).isEqualTo(201);
    assertThat(replayed.replayed()).isTrue();
    assertThat(replayed.body()).isEqualTo(created.body());
    assertThat(activityCount(code)).isEqualTo(1);
  }

  /** 並發：兩個請求同時用同一個 If-Match 修改，一個 200、一個 412。 */
  @Test
  void concurrentUpdatesWithSameIfMatchLetOnlyOneWin() throws Exception {
    var id = api.createActivity(uniqueCode(), 100, STARTS_AT, ENDS_AT).id();

    var responses =
        Concurrently.run(
            2, i -> api.updateActivity(id, "\"0\"", "第 " + i + " 個人改的", 100, STARTS_AT, ENDS_AT));

    assertThat(statuses(responses)).containsExactlyInAnyOrder(200, 412);
    assertThat(responses)
        .filteredOn(r -> r.status() == 412)
        .extracting(ApiResponse::errorCode)
        .containsExactly("precondition_failed");
  }

  /** 並發：兩個請求同時新增同一個代碼（不同冪等鍵），一個 201、一個 409，資料庫只有一筆。 */
  @Test
  void concurrentCreatesWithSameCodeLetOnlyOneWin() throws Exception {
    var code = uniqueCode();

    var responses = Concurrently.run(2, i -> api.createActivity(code, 100, STARTS_AT, ENDS_AT));

    assertThat(statuses(responses)).containsExactlyInAnyOrder(201, 409);
    assertThat(responses)
        .filteredOn(r -> r.status() == 409)
        .extracting(ApiResponse::errorCode)
        .containsExactly("activity_code_duplicated");
    assertThat(activityCount(code)).isEqualTo(1);
  }

  /**
   * 並發：同一個冪等鍵同時送兩次，Service 只處理一次。
   *
   * <p>第二個請求可能在第一個還在處理時到達（409 idempotency_request_in_progress），也可能在完成後才到（回放 201），兩種都正確； 不正確的是兩個都進到
   * Service。
   */
  @Test
  void concurrentRequestsWithSameIdempotencyKeyAreProcessedOnce() throws Exception {
    var code = uniqueCode();
    var key = UUID.randomUUID().toString();

    var responses =
        Concurrently.run(2, i -> api.createActivity(code, 100, STARTS_AT, ENDS_AT, key));

    verify(activityService, times(1)).createActivity(any());
    assertThat(responses).filteredOn(r -> r.status() == 201 && !r.replayed()).hasSize(1);
    assertThat(responses)
        .filteredOn(r -> !(r.status() == 201 && !r.replayed()))
        .allSatisfy(r ->
            assertThat(
                    r.replayed()
                        || (r.status() == 409
                            && "idempotency_request_in_progress".equals(r.errorCode())))
                .isTrue());
    assertThat(activityCount(code)).isEqualTo(1);
  }

  private long activityCount(String code) {
    return jdbc.sql("SELECT COUNT(*) FROM activity WHERE code = ?")
        .param(code)
        .query(Long.class)
        .single();
  }

  private static List<Integer> statuses(List<ApiResponse> responses) {
    return responses.stream().map(ApiResponse::status).toList();
  }

  /** 每次產生不同的活動代碼，不跟資料庫裡既有的資料撞到唯一索引。 */
  private static String uniqueCode() {
    return "T-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
  }
}
