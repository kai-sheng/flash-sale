package io.github.kaisheng.flashsale.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.kaisheng.flashsale.common.error.ApiErrorCode;
import io.github.kaisheng.flashsale.common.error.BusinessException;
import io.github.kaisheng.flashsale.common.error.InvalidParameterException;
import io.github.kaisheng.flashsale.common.error.ValidationDetailCode;
import io.github.kaisheng.flashsale.common.idempotency.IdempotencyConfig;
import io.github.kaisheng.flashsale.common.idempotency.IdempotencyStore;
import io.github.kaisheng.flashsale.common.web.Versioned;
import io.github.kaisheng.flashsale.dto.activity.ActivityCreateRequest;
import io.github.kaisheng.flashsale.dto.activity.ActivityResponse;
import io.github.kaisheng.flashsale.dto.activity.ActivityUpdateRequest;
import io.github.kaisheng.flashsale.service.ActivityService;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.SliceImpl;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/**
 * ActivityController 的測試：只載入 Web 層，Service 用 Mockito 假造。
 *
 * <p>驗證的是 HTTP 這一層：路徑、狀態碼、標頭、JSON 格式，以及錯誤是否轉成統一的失敗回應。
 */
@WebMvcTest(ActivityController.class)
@Import(IdempotencyConfig.class)
class ActivityControllerTest {

  // 對外的 id 是 UUID；內部流水號不會出現在 API
  private static final UUID ID = UUID.fromString("3f2b8c1e-9a4d-4e6b-8c1f-2a7d5e9b0c14");
  private static final UUID MISSING_ID = UUID.fromString("00000000-0000-4000-8000-000000000099");

  @Autowired private MockMvc mockMvc;

  @MockitoBean private ActivityService activityService;

  // 冪等 Filter 屬於 Web 層，會一起載入；這裡不測冪等，用 Mockito 假造存放，預設一律「搶占成功」
  @MockitoBean private IdempotencyStore idempotencyStore;

  private static final String VALID_UPDATE_BODY =
      """
      {
        "name": "聖誕節加碼",
        "organizerEmail": "event@example.com",
        "startsAt": "2026-12-24T02:00:00Z",
        "endsAt": "2026-12-24T04:00:00Z",
        "totalQuota": 200
      }
      """;

  private static final String VALID_CREATE_BODY =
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

  /** 查得到時回 200，body 是活動資料，版本號放在 ETag 標頭（含雙引號），不放進 body。 */
  @Test
  void getActivityReturnsBodyAndETag() throws Exception {
    when(activityService.getActivity(ID)).thenReturn(new Versioned<>(sampleResponse(), 3L));

    mockMvc
        .perform(get("/api/activities/" + ID))
        .andExpect(status().isOk())
        .andExpect(header().string("ETag", "\"3\""))
        .andExpect(
            content()
                .json(
                    """
                    {
                      "id": "3f2b8c1e-9a4d-4e6b-8c1f-2a7d5e9b0c14",
                      "code": "XMAS-2026",
                      "name": "聖誕節限量搶購",
                      "organizerEmail": "event@example.com",
                      "startsAt": "2026-12-24T02:00:00Z",
                      "endsAt": "2026-12-24T04:00:00Z",
                      "totalQuota": 100
                    }
                    """,
                    true));
  }

  /** 舊的流水號網址（例如 /api/activities/131）不再有效：回 400 invalid_format，不會洩漏內部 id 是否存在。 */
  @Test
  void getActivityByNumericIdIsRejected() throws Exception {
    mockMvc
        .perform(get("/api/activities/131"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.details[0].code").value("invalid_format"))
        .andExpect(jsonPath("$.error.details[0].target").value("id"));
  }

  /** 查不到時回 404 與 activity_not_found。 */
  @Test
  void getActivityReturnsNotFound() throws Exception {
    when(activityService.getActivity(MISSING_ID))
        .thenThrow(new BusinessException(ApiErrorCode.ACTIVITY_NOT_FOUND));

    mockMvc
        .perform(get("/api/activities/" + MISSING_ID))
        .andExpect(status().isNotFound())
        .andExpect(header().string("X-Error-Code", "activity_not_found"))
        .andExpect(jsonPath("$.error.code").value("activity_not_found"));
  }

  /** id 不是 UUID 時回 400，明細代碼 invalid_format，target 是參數名稱 id。 */
  @Test
  void getActivityWithNonNumericIdReturnsInvalidFormat() throws Exception {
    mockMvc
        .perform(get("/api/activities/abc"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("validation_failed"))
        .andExpect(jsonPath("$.error.details[0].code").value("invalid_format"))
        .andExpect(jsonPath("$.error.details[0].target").value("id"));
  }

  /** 還有下一頁時，回 value 與 nextLink；nextLink 是完整網址，只把 page 加 1，其他參數不變。 */
  @Test
  void listActivitiesReturnsValueAndNextLinkWhenMoreExist() throws Exception {
    when(activityService.listActivities(0, 1))
        .thenReturn(new SliceImpl<>(List.of(sampleResponse()), PageRequest.of(0, 1), true));

    mockMvc
        .perform(get("/api/activities").param("page", "0").param("size", "1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.value.length()").value(1))
        .andExpect(jsonPath("$.value[0].code").value("XMAS-2026"))
        .andExpect(jsonPath("$.nextLink").value("http://localhost/api/activities?page=1&size=1"));
  }

  /** 最後一頁不輸出 nextLink 欄位。 */
  @Test
  void listActivitiesOmitsNextLinkOnLastPage() throws Exception {
    when(activityService.listActivities(0, 20))
        .thenReturn(new SliceImpl<>(List.of(sampleResponse()), PageRequest.of(0, 20), false));

    mockMvc
        .perform(get("/api/activities"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.value.length()").value(1))
        .andExpect(jsonPath("$.nextLink").doesNotExist());
  }

  /** 沒帶參數時，使用預設值 page=0、size=20。 */
  @Test
  void listActivitiesUsesDefaultPaging() throws Exception {
    when(activityService.listActivities(0, 20))
        .thenReturn(new SliceImpl<>(List.of(), PageRequest.of(0, 20), false));

    mockMvc.perform(get("/api/activities")).andExpect(status().isOk());

    verify(activityService).listActivities(0, 20);
  }

  /** size 超過上限時回 400，明細代碼 out_of_range，target 是 size。 */
  @Test
  void listActivitiesRejectsSizeOverLimit() throws Exception {
    mockMvc
        .perform(get("/api/activities").param("size", "101"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("validation_failed"))
        .andExpect(jsonPath("$.error.details[0].code").value("out_of_range"))
        .andExpect(jsonPath("$.error.details[0].target").value("size"));
  }

  /** page 為負數時回 400，明細代碼 out_of_range，target 是 page。 */
  @Test
  void listActivitiesRejectsNegativePage() throws Exception {
    mockMvc
        .perform(get("/api/activities").param("page", "-1"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.details[0].code").value("out_of_range"))
        .andExpect(jsonPath("$.error.details[0].target").value("page"));
  }

  /** 新增成功：回 201，Location 是新資源的完整網址，ETag 是 "0"，body 是新資料。 */
  @Test
  void createActivityReturnsCreatedWithLocationAndETag() throws Exception {
    var expectedRequest =
        new ActivityCreateRequest(
            "XMAS-2026",
            "聖誕節限量搶購",
            "event@example.com",
            Instant.parse("2026-12-24T02:00:00Z"),
            Instant.parse("2026-12-24T04:00:00Z"),
            100);
    when(activityService.createActivity(eq(expectedRequest)))
        .thenReturn(new Versioned<>(sampleResponse(), 0L));

    mockMvc
        .perform(
            post("/api/activities")
                .header("Idempotency-Key", "test-key")
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID_CREATE_BODY))
        .andExpect(status().isCreated())
        .andExpect(header().string("Location", "http://localhost/api/activities/" + ID))
        .andExpect(header().string("ETag", "\"0\""))
        .andExpect(jsonPath("$.id").value(ID.toString()))
        .andExpect(jsonPath("$.code").value("XMAS-2026"));
  }

  /** 空的 body：每個必填欄位各一筆 required 明細，不會呼叫 Service。 */
  @Test
  void createActivityWithEmptyBodyReportsEveryRequiredField() throws Exception {
    mockMvc
        .perform(
            post("/api/activities")
                .header("Idempotency-Key", "test-key")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("validation_failed"))
        .andExpect(jsonPath("$.error.details.length()").value(6))
        .andExpect(jsonPath("$.error.details[?(@.target == 'code')].code").value("required"))
        .andExpect(jsonPath("$.error.details[?(@.target == 'name')].code").value("required"))
        .andExpect(
            jsonPath("$.error.details[?(@.target == 'organizerEmail')].code").value("required"))
        .andExpect(jsonPath("$.error.details[?(@.target == 'startsAt')].code").value("required"))
        .andExpect(jsonPath("$.error.details[?(@.target == 'endsAt')].code").value("required"))
        .andExpect(jsonPath("$.error.details[?(@.target == 'totalQuota')].code").value("required"));
  }

  /** 格式與範圍錯誤：代碼不符規則、信箱格式錯、名稱太長、名額為 0，各自回對應的明細代碼。 */
  @Test
  void createActivityReportsFormatAndRangeErrors() throws Exception {
    var body =
        """
        {
          "code": "xmas 2026",
          "name": "%s",
          "organizerEmail": "not-an-email",
          "startsAt": "2026-12-24T02:00:00Z",
          "endsAt": "2026-12-24T04:00:00Z",
          "totalQuota": 0
        }
        """
            .formatted("名".repeat(101));

    mockMvc
        .perform(
            post("/api/activities")
                .header("Idempotency-Key", "test-key")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.details.length()").value(4))
        .andExpect(jsonPath("$.error.details[?(@.target == 'code')].code").value("invalid_format"))
        // 訊息要讓使用者看得懂，不可直接露出正規表示式
        .andExpect(
            jsonPath("$.error.details[?(@.target == 'code')].message")
                .value("只能包含大寫英文字母、數字與 -，長度 3 到 32"))
        .andExpect(jsonPath("$.error.details[?(@.target == 'name')].code").value("out_of_range"))
        .andExpect(
            jsonPath("$.error.details[?(@.target == 'organizerEmail')].code")
                .value("invalid_format"))
        .andExpect(
            jsonPath("$.error.details[?(@.target == 'totalQuota')].code").value("out_of_range"));
  }

  /** Service 的跨欄位檢查失敗時，回應格式跟欄位驗證失敗相同：明細放在 details，外層不放 target。 */
  @Test
  void crossFieldValidationErrorUsesDetailsFormat() throws Exception {
    when(activityService.createActivity(any()))
        .thenThrow(
            new InvalidParameterException(
                ValidationDetailCode.INVALID_VALUE, "endsAt", "結束時間必須晚於開始時間"));

    mockMvc
        .perform(
            post("/api/activities")
                .header("Idempotency-Key", "test-key")
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID_CREATE_BODY))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("validation_failed"))
        .andExpect(jsonPath("$.error.target").doesNotExist())
        .andExpect(jsonPath("$.error.details[0].code").value("invalid_value"))
        .andExpect(jsonPath("$.error.details[0].target").value("endsAt"))
        .andExpect(jsonPath("$.error.details[0].message").value("結束時間必須晚於開始時間"));
  }

  /** 代碼重複時回 409 與 activity_code_duplicated。 */
  @Test
  void createActivityReturnsConflictWhenCodeDuplicated() throws Exception {
    when(activityService.createActivity(any()))
        .thenThrow(new BusinessException(ApiErrorCode.ACTIVITY_CODE_DUPLICATED));

    mockMvc
        .perform(
            post("/api/activities")
                .header("Idempotency-Key", "test-key")
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID_CREATE_BODY))
        .andExpect(status().isConflict())
        .andExpect(header().string("X-Error-Code", "activity_code_duplicated"));
  }

  /** 修改成功：If-Match 的版本號交給 Service，回 200 與新的 ETag。 */
  @Test
  void updateActivityPassesIfMatchVersionAndReturnsNewETag() throws Exception {
    var expectedRequest =
        new ActivityUpdateRequest(
            "聖誕節加碼",
            "event@example.com",
            Instant.parse("2026-12-24T02:00:00Z"),
            Instant.parse("2026-12-24T04:00:00Z"),
            200);
    when(activityService.updateActivity(eq(ID), eq(3L), eq(expectedRequest)))
        .thenReturn(new Versioned<>(sampleResponse(), 4L));

    mockMvc
        .perform(
            put("/api/activities/" + ID)
                .header("If-Match", "\"3\"")
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID_UPDATE_BODY))
        .andExpect(status().isOk())
        .andExpect(header().string("ETag", "\"4\""))
        .andExpect(jsonPath("$.id").value(ID.toString()));
  }

  /** 沒帶 If-Match：回 400，明細 required，target 是標頭名稱。 */
  @Test
  void updateActivityWithoutIfMatchReturnsRequired() throws Exception {
    mockMvc
        .perform(
            put("/api/activities/" + ID)
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID_UPDATE_BODY))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.details[0].code").value("required"))
        .andExpect(jsonPath("$.error.details[0].target").value("If-Match"));
  }

  /** If-Match 格式不對：回 412，不呼叫 Service。 */
  @Test
  void updateActivityWithMalformedIfMatchReturnsPreconditionFailed() throws Exception {
    mockMvc
        .perform(
            put("/api/activities/" + ID)
                .header("If-Match", "3")
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID_UPDATE_BODY))
        .andExpect(status().isPreconditionFailed())
        .andExpect(header().string("X-Error-Code", "precondition_failed"));
    verify(activityService, never()).updateActivity(any(UUID.class), any(Long.class), any());
  }

  /** 第二道防線：寫入時 @Version 發現被別人搶先改掉，由全域處理轉成 412。 */
  @Test
  void optimisticLockFailureBecomesPreconditionFailed() throws Exception {
    when(activityService.updateActivity(eq(ID), eq(3L), any()))
        .thenThrow(new ObjectOptimisticLockingFailureException("Activity", 1L));

    mockMvc
        .perform(
            put("/api/activities/" + ID)
                .header("If-Match", "\"3\"")
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID_UPDATE_BODY))
        .andExpect(status().isPreconditionFailed())
        .andExpect(header().string("X-Error-Code", "precondition_failed"))
        .andExpect(jsonPath("$.error.code").value("precondition_failed"));
  }

  /** 修改的 body 一樣要驗證：空 body 回五個 required（沒有 code，代碼不可修改）。 */
  @Test
  void updateActivityWithEmptyBodyReportsEveryRequiredField() throws Exception {
    mockMvc
        .perform(
            put("/api/activities/" + ID)
                .header("If-Match", "\"3\"")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.details.length()").value(5));
  }

  /** 刪除成功：回 204，沒有 body，If-Match 的版本號交給 Service。 */
  @Test
  void deleteActivityReturnsNoContent() throws Exception {
    mockMvc
        .perform(delete("/api/activities/" + ID).header("If-Match", "\"3\""))
        .andExpect(status().isNoContent())
        .andExpect(content().string(""));

    verify(activityService).deleteActivity(ID, 3L);
  }

  /** 刪除一樣必須帶 If-Match，沒帶回 400 required。 */
  @Test
  void deleteActivityWithoutIfMatchReturnsRequired() throws Exception {
    mockMvc
        .perform(delete("/api/activities/" + ID))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.details[0].target").value("If-Match"));
  }

  /** 刪除時版本不符，回 412。 */
  @Test
  void deleteActivityWithStaleVersionReturnsPreconditionFailed() throws Exception {
    doThrow(new BusinessException(ApiErrorCode.PRECONDITION_FAILED))
        .when(activityService)
        .deleteActivity(ID, 2L);

    mockMvc
        .perform(delete("/api/activities/" + ID).header("If-Match", "\"2\""))
        .andExpect(status().isPreconditionFailed())
        .andExpect(header().string("X-Error-Code", "precondition_failed"));
  }

  /** 刪除不存在的活動，回 404；同一筆刪第二次也是這個結果。 */
  @Test
  void deleteActivityReturnsNotFound() throws Exception {
    doThrow(new BusinessException(ApiErrorCode.ACTIVITY_NOT_FOUND))
        .when(activityService)
        .deleteActivity(MISSING_ID, 0L);

    mockMvc
        .perform(delete("/api/activities/" + MISSING_ID).header("If-Match", "\"0\""))
        .andExpect(status().isNotFound())
        .andExpect(header().string("X-Error-Code", "activity_not_found"));
  }

  /**
   * 缺少必要標頭時，不論錯誤是 Controller 參數綁定（If-Match）還是 Filter（Idempotency-Key）產生的，回應結構都必須一樣。
   *
   * <p>把兩份回應的標頭名稱換成同一個字後整份比對，任何欄位位置或有無的差異都會失敗。
   */
  @Test
  void missingHeaderErrorsHaveIdenticalStructureRegardlessOfSource() throws Exception {
    var missingIfMatch =
        mockMvc
            .perform(
                put("/api/activities/" + ID)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(VALID_UPDATE_BODY))
            .andReturn()
            .getResponse()
            .getContentAsString();
    var missingIdempotencyKey =
        mockMvc
            .perform(
                post("/api/activities")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(VALID_CREATE_BODY))
            .andReturn()
            .getResponse()
            .getContentAsString();

    var json = JsonMapper.builder().build();
    var fromController = json.readValue(missingIfMatch.replace("If-Match", "HEADER"), Map.class);
    var fromFilter =
        json.readValue(missingIdempotencyKey.replace("Idempotency-Key", "HEADER"), Map.class);
    assertThat(fromFilter).isEqualTo(fromController);
  }

  /** 建立一筆固定內容的回應資料。 */
  private static ActivityResponse sampleResponse() {
    return new ActivityResponse(
        ID,
        "XMAS-2026",
        "聖誕節限量搶購",
        "event@example.com",
        Instant.parse("2026-12-24T02:00:00Z"),
        Instant.parse("2026-12-24T04:00:00Z"),
        100);
  }
}
