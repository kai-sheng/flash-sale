package io.github.kaisheng.flashsale.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.kaisheng.flashsale.common.error.ApiErrorCode;
import io.github.kaisheng.flashsale.common.error.BusinessException;
import io.github.kaisheng.flashsale.common.web.Versioned;
import io.github.kaisheng.flashsale.dto.activity.ActivityCreateRequest;
import io.github.kaisheng.flashsale.dto.activity.ActivityResponse;
import io.github.kaisheng.flashsale.service.ActivityService;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.SliceImpl;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * ActivityController 的測試：只載入 Web 層，Service 用 Mockito 假造。
 *
 * <p>驗證的是 HTTP 這一層：路徑、狀態碼、標頭、JSON 格式，以及錯誤是否轉成統一的失敗回應。
 */
@WebMvcTest(ActivityController.class)
class ActivityControllerTest {

  @Autowired private MockMvc mockMvc;

  @MockitoBean private ActivityService activityService;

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
    when(activityService.getActivity(1L)).thenReturn(new Versioned<>(sampleResponse(), 3L));

    mockMvc
        .perform(get("/api/activities/1"))
        .andExpect(status().isOk())
        .andExpect(header().string("ETag", "\"3\""))
        .andExpect(
            content()
                .json(
                    """
                    {
                      "id": 1,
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

  /** 查不到時回 404 與 activity_not_found。 */
  @Test
  void getActivityReturnsNotFound() throws Exception {
    when(activityService.getActivity(99L))
        .thenThrow(new BusinessException(ApiErrorCode.ACTIVITY_NOT_FOUND));

    mockMvc
        .perform(get("/api/activities/99"))
        .andExpect(status().isNotFound())
        .andExpect(header().string("X-Error-Code", "activity_not_found"))
        .andExpect(jsonPath("$.error.code").value("activity_not_found"));
  }

  /** id 不是數字時回 400，明細代碼 invalid_format，target 是參數名稱 id。 */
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
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID_CREATE_BODY))
        .andExpect(status().isCreated())
        .andExpect(header().string("Location", "http://localhost/api/activities/1"))
        .andExpect(header().string("ETag", "\"0\""))
        .andExpect(jsonPath("$.id").value(1))
        .andExpect(jsonPath("$.code").value("XMAS-2026"));
  }

  /** 空的 body：每個必填欄位各一筆 required 明細，不會呼叫 Service。 */
  @Test
  void createActivityWithEmptyBodyReportsEveryRequiredField() throws Exception {
    mockMvc
        .perform(post("/api/activities").contentType(MediaType.APPLICATION_JSON).content("{}"))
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
        .perform(post("/api/activities").contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.details.length()").value(4))
        .andExpect(jsonPath("$.error.details[?(@.target == 'code')].code").value("invalid_format"))
        .andExpect(jsonPath("$.error.details[?(@.target == 'name')].code").value("out_of_range"))
        .andExpect(
            jsonPath("$.error.details[?(@.target == 'organizerEmail')].code")
                .value("invalid_format"))
        .andExpect(
            jsonPath("$.error.details[?(@.target == 'totalQuota')].code").value("out_of_range"));
  }

  /** 代碼重複時回 409 與 activity_code_duplicated。 */
  @Test
  void createActivityReturnsConflictWhenCodeDuplicated() throws Exception {
    when(activityService.createActivity(any()))
        .thenThrow(new BusinessException(ApiErrorCode.ACTIVITY_CODE_DUPLICATED));

    mockMvc
        .perform(
            post("/api/activities")
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID_CREATE_BODY))
        .andExpect(status().isConflict())
        .andExpect(header().string("X-Error-Code", "activity_code_duplicated"));
  }

  /** 建立一筆固定內容的回應資料。 */
  private static ActivityResponse sampleResponse() {
    return new ActivityResponse(
        1L,
        "XMAS-2026",
        "聖誕節限量搶購",
        "event@example.com",
        Instant.parse("2026-12-24T02:00:00Z"),
        Instant.parse("2026-12-24T04:00:00Z"),
        100);
  }
}
