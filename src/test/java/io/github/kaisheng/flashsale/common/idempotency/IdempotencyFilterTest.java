package io.github.kaisheng.flashsale.common.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.kaisheng.flashsale.common.error.ApiErrorCode;
import io.github.kaisheng.flashsale.common.error.BusinessException;
import io.github.kaisheng.flashsale.common.web.Versioned;
import io.github.kaisheng.flashsale.controller.ActivityController;
import io.github.kaisheng.flashsale.dto.activity.ActivityResponse;
import io.github.kaisheng.flashsale.service.ActivityService;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * IdempotencyFilter 的測試：掛在真的 ActivityController 前面，Service 用 Mockito 假造，存放用記憶體版本取代 Redis。
 *
 * <p>重點是證明：重送的請求在 Filter 就被攔下，Service 只會被呼叫一次。
 */
@WebMvcTest(ActivityController.class)
@Import({IdempotencyConfig.class, IdempotencyFilterTest.InMemoryStoreConfig.class})
@TestPropertySource(
    properties = {
      "flash-sale.idempotency.processing-ttl=7s",
      "flash-sale.idempotency.completed-ttl=3m"
    })
class IdempotencyFilterTest {

  private static final String BODY =
      """
      {
        "code": "XMAS-2026",
        "name": "聖誕節限量搶購",
        "organizerEmail": "event@example.com",
        "startsAt": "2026-12-24T02:00:00Z",
        "endsAt": "2026-12-24T04:00:00Z",
        "totalQuota": 100
      }
      """;

  @Autowired private MockMvc mockMvc;

  @Autowired private InMemoryIdempotencyStore store;

  @MockitoBean private ActivityService activityService;

  /** 同一個鍵、同樣內容送兩次：兩次都拿到一模一樣的 201，第二次標示為回放，Service 只被呼叫一次。 */
  @Test
  void replaysSameResponseAndCallsServiceOnlyOnce() throws Exception {
    when(activityService.createActivity(any())).thenReturn(new Versioned<>(sampleResponse(), 0L));

    var first = mockMvc.perform(create("key-1", BODY)).andReturn().getResponse();
    mockMvc
        .perform(create("key-1", BODY))
        .andExpect(status().isCreated())
        .andExpect(header().string("Location", first.getHeader("Location")))
        .andExpect(header().string("ETag", "\"0\""))
        .andExpect(header().string(IdempotencyFilter.REPLAYED_HEADER, "true"))
        .andExpect(content().json(first.getContentAsString(), true));

    verify(activityService, times(1)).createActivity(any());
  }

  /**
   * 沒帶 Idempotency-Key：回 400，不呼叫 Service。
   *
   * <p>格式照 docs/api-response.md 的驗證失敗規格：明細代碼 required、target 是標頭名稱，放在 details 裡，外層不放 target。
   */
  @Test
  void missingKeyReturnsRequiredDetail() throws Exception {
    mockMvc
        .perform(post("/api/activities").contentType(MediaType.APPLICATION_JSON).content(BODY))
        .andExpect(status().isBadRequest())
        .andExpect(header().string("X-Error-Code", "validation_failed"))
        .andExpect(jsonPath("$.error.target").doesNotExist())
        .andExpect(jsonPath("$.error.details.length()").value(1))
        .andExpect(jsonPath("$.error.details[0].code").value("required"))
        .andExpect(jsonPath("$.error.details[0].target").value(IdempotencyFilter.HEADER));
    verify(activityService, never()).createActivity(any());
  }

  /** 鍵超過 64 個字元：回 400，明細代碼 invalid_format，target 是標頭名稱。 */
  @Test
  void overlongKeyReturnsInvalidFormatDetail() throws Exception {
    mockMvc
        .perform(create("k".repeat(65), BODY))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.target").doesNotExist())
        .andExpect(jsonPath("$.error.details[0].code").value("invalid_format"))
        .andExpect(jsonPath("$.error.details[0].target").value(IdempotencyFilter.HEADER));
  }

  /** 同一個鍵拿去送不同內容：回 422 idempotency_key_reused，第二次不呼叫 Service。 */
  @Test
  void sameKeyWithDifferentBodyReturnsUnprocessable() throws Exception {
    when(activityService.createActivity(any())).thenReturn(new Versioned<>(sampleResponse(), 0L));
    mockMvc.perform(create("key-2", BODY)).andExpect(status().isCreated());

    mockMvc
        .perform(create("key-2", BODY.replace("100", "999")))
        .andExpect(status().isUnprocessableContent())
        .andExpect(header().string("X-Error-Code", "idempotency_key_reused"));
    verify(activityService, times(1)).createActivity(any());
  }

  /** 第一個請求還在處理中，第二個就到了：回 409 idempotency_request_in_progress。 */
  @Test
  void requestWhileFirstIsProcessingReturnsConflict() throws Exception {
    store.reserve("idem:POST:/api/activities:key-3", "any-hash", Duration.ofSeconds(60));

    mockMvc
        .perform(create("key-3", BODY))
        .andExpect(status().isConflict())
        .andExpect(header().string("X-Error-Code", "idempotency_request_in_progress"));
    verify(activityService, never()).createActivity(any());
  }

  /** 第一次失敗（例如代碼重複 409）：不保存結果、釋放鍵，同一個鍵重試時會再處理一次。 */
  @Test
  void failedRequestReleasesKeySoRetryIsProcessed() throws Exception {
    when(activityService.createActivity(any()))
        .thenThrow(new BusinessException(ApiErrorCode.ACTIVITY_CODE_DUPLICATED))
        .thenReturn(new Versioned<>(sampleResponse(), 0L));

    mockMvc.perform(create("key-4", BODY)).andExpect(status().isConflict());
    mockMvc
        .perform(create("key-4", BODY))
        .andExpect(status().isCreated())
        .andExpect(header().doesNotExist(IdempotencyFilter.REPLAYED_HEADER));

    verify(activityService, times(2)).createActivity(any());
  }

  /** 過期時間來自設定檔：搶占用 processing-ttl，保存成功結果用 completed-ttl。 */
  @Test
  void usesTtlsFromConfiguration() throws Exception {
    when(activityService.createActivity(any())).thenReturn(new Versioned<>(sampleResponse(), 0L));

    mockMvc.perform(create("key-5", BODY)).andExpect(status().isCreated());

    assertThat(store.lastReserveTtl).isEqualTo(Duration.ofSeconds(7));
    assertThat(store.lastCompleteTtl).isEqualTo(Duration.ofMinutes(3));
  }

  /** 建立一個帶冪等鍵的新增請求。 */
  private static MockHttpServletRequestBuilder create(String key, String body) {
    return post("/api/activities")
        .header(IdempotencyFilter.HEADER, key)
        .contentType(MediaType.APPLICATION_JSON)
        .content(body);
  }

  /** 建立一筆固定內容的回應資料。 */
  private static ActivityResponse sampleResponse() {
    return new ActivityResponse(
        UUID.fromString("3f2b8c1e-9a4d-4e6b-8c1f-2a7d5e9b0c14"),
        "XMAS-2026",
        "聖誕節限量搶購",
        "event@example.com",
        Instant.parse("2026-12-24T02:00:00Z"),
        Instant.parse("2026-12-24T04:00:00Z"),
        100,
        100);
  }

  /** 把記憶體版的存放註冊成 Bean，取代 Redis 版。 */
  @TestConfiguration
  static class InMemoryStoreConfig {

    /** 記憶體版存放。 */
    @Bean
    InMemoryIdempotencyStore inMemoryIdempotencyStore() {
      return new InMemoryIdempotencyStore();
    }
  }

  /** 用 ConcurrentHashMap 模擬 Redis：putIfAbsent 對應 SET NX，不處理過期，只記下最後一次收到的過期時間。 */
  static class InMemoryIdempotencyStore implements IdempotencyStore {

    private final Map<String, IdempotencyRecord> records = new ConcurrentHashMap<>();
    private volatile Duration lastReserveTtl;
    private volatile Duration lastCompleteTtl;

    /** {@inheritDoc} */
    @Override
    public Optional<IdempotencyRecord> reserve(String key, String requestHash, Duration ttl) {
      lastReserveTtl = ttl;
      return Optional.ofNullable(
          records.putIfAbsent(key, IdempotencyRecord.processing(requestHash)));
    }

    /** {@inheritDoc} */
    @Override
    public void complete(String key, IdempotencyRecord record, Duration ttl) {
      lastCompleteTtl = ttl;
      records.put(key, record);
    }

    /** {@inheritDoc} */
    @Override
    public void release(String key) {
      records.remove(key);
    }
  }
}
