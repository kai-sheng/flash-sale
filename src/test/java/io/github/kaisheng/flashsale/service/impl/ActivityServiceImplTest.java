package io.github.kaisheng.flashsale.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.kaisheng.flashsale.common.error.ApiErrorCode;
import io.github.kaisheng.flashsale.common.error.BusinessException;
import io.github.kaisheng.flashsale.common.error.InvalidParameterException;
import io.github.kaisheng.flashsale.common.error.ValidationDetailCode;
import io.github.kaisheng.flashsale.dto.activity.ActivityCreateRequest;
import io.github.kaisheng.flashsale.dto.activity.ActivityResponse;
import io.github.kaisheng.flashsale.dto.activity.ActivityUpdateRequest;
import io.github.kaisheng.flashsale.entity.Activity;
import io.github.kaisheng.flashsale.entity.Order;
import io.github.kaisheng.flashsale.repository.ActivityJdbcRepository;
import io.github.kaisheng.flashsale.repository.ActivityQuotaState;
import io.github.kaisheng.flashsale.repository.ActivityRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.SliceImpl;
import org.springframework.data.domain.Sort;
import org.springframework.test.util.ReflectionTestUtils;

/** ActivityServiceImpl 的單元測試：Repository 用 Mockito 假造，不連資料庫，只驗證業務邏輯。 */
class ActivityServiceImplTest {

  private static final Instant STARTS_AT = Instant.parse("2026-12-24T02:00:00Z");
  private static final Instant ENDS_AT = Instant.parse("2026-12-24T04:00:00Z");

  private static final UUID MISSING_ID = UUID.fromString("00000000-0000-4000-8000-000000000099");

  private final ActivityRepository repository = mock(ActivityRepository.class);
  private final ActivityJdbcRepository jdbcRepository = mock(ActivityJdbcRepository.class);
  private final ActivityServiceImpl service = new ActivityServiceImpl(repository, jdbcRepository);

  /** 查得到時，回傳轉換後的資料與目前的版本號。 */
  @Test
  void getActivityReturnsResponseWithVersion() {
    var stored = storedActivity(3L);
    when(repository.findByPublicId(stored.getPublicId())).thenReturn(Optional.of(stored));

    var result = service.getActivity(stored.getPublicId());

    assertThat(result.version()).isEqualTo(3L);
    assertThat(result.body().id()).isEqualTo(stored.getPublicId());
    assertThat(result.body().code()).isEqualTo("XMAS-2026");
    assertThat(result.body().name()).isEqualTo("聖誕節限量搶購");
    assertThat(result.body().organizerEmail()).isEqualTo("event@example.com");
    assertThat(result.body().startsAt()).isEqualTo(STARTS_AT);
    assertThat(result.body().endsAt()).isEqualTo(ENDS_AT);
    assertThat(result.body().totalQuota()).isEqualTo(100);
  }

  /** 查不到時，丟出 activity_not_found 業務例外。 */
  @Test
  void getActivityThrowsWhenNotFound() {
    when(repository.findByPublicId(MISSING_ID)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.getActivity(MISSING_ID))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.errorCode()).isEqualTo(ApiErrorCode.ACTIVITY_NOT_FOUND));
  }

  /** 列表依 id 由小到大排序查詢，並把每筆 Entity 轉成回應資料，保留「是否有下一頁」。 */
  @Test
  void listActivitiesQueriesSortedByIdAndMapsToResponses() {
    var pageable = PageRequest.of(1, 2, Sort.by("id"));
    var stored = storedActivity(0L);
    when(repository.findAllBy(pageable))
        .thenReturn(new SliceImpl<>(List.of(stored), pageable, true));

    var result = service.listActivities(1, 2);

    assertThat(result.getContent())
        .extracting(ActivityResponse::id)
        .containsExactly(stored.getPublicId());
    assertThat(result.hasNext()).isTrue();
  }

  /** 新增成功：存入資料庫，回傳資料庫產生的 id 與版本號 0；剩餘名額一開始等於總名額。 */
  @Test
  void createActivitySavesAndReturnsVersionZero() {
    when(repository.existsByCode("XMAS-2026")).thenReturn(false);
    when(repository.saveAndFlush(any(Activity.class)))
        .thenAnswer(invocation -> {
          Activity saved = invocation.getArgument(0);
          ReflectionTestUtils.setField(saved, "id", 1L);
          ReflectionTestUtils.setField(saved, "version", 0L);
          return saved;
        });

    var result = service.createActivity(createRequest(STARTS_AT, ENDS_AT));

    assertThat(result.version()).isZero();
    assertThat(result.body().id()).isNotNull();
    assertThat(result.body().code()).isEqualTo("XMAS-2026");
    assertThat(result.body().totalQuota()).isEqualTo(100);
    assertThat(result.body().remainingQuota()).isEqualTo(100);
  }

  /**
   * 結束時間沒有晚於開始時間：丟出單一參數驗證錯誤（明細代碼 invalid_value、target 是 endsAt），而且不寫入資料庫。
   *
   * <p>跟欄位驗證失敗走同一種例外，回應才會一樣放在 details 裡（docs/api-response.md 的驗證失敗規格）。
   */
  @Test
  void createActivityRejectsEndNotAfterStart() {
    assertThatThrownBy(() -> service.createActivity(createRequest(STARTS_AT, STARTS_AT)))
        .isInstanceOfSatisfying(
            InvalidParameterException.class,
            ex -> {
              assertThat(ex.detailCode()).isEqualTo(ValidationDetailCode.INVALID_VALUE);
              assertThat(ex.target()).isEqualTo("endsAt");
            });
    verify(repository, never()).saveAndFlush(any());
  }

  /** 第一道防線：代碼已存在就回 activity_code_duplicated，不寫入資料庫。 */
  @Test
  void createActivityRejectsExistingCode() {
    when(repository.existsByCode("XMAS-2026")).thenReturn(true);

    assertThatThrownBy(() -> service.createActivity(createRequest(STARTS_AT, ENDS_AT)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.errorCode()).isEqualTo(ApiErrorCode.ACTIVITY_CODE_DUPLICATED));
    verify(repository, never()).saveAndFlush(any());
  }

  /** 第二道防線：兩個請求同時通過第一道檢查，後到的被唯一索引擋下，一樣轉成 activity_code_duplicated。 */
  @Test
  void createActivityTranslatesUniqueIndexViolation() {
    when(repository.existsByCode("XMAS-2026")).thenReturn(false);
    when(repository.saveAndFlush(any(Activity.class)))
        .thenThrow(
            new DataIntegrityViolationException(
                "Violation of UNIQUE KEY constraint '" + Activity.CODE_UNIQUE_CONSTRAINT + "'."));

    assertThatThrownBy(() -> service.createActivity(createRequest(STARTS_AT, ENDS_AT)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.errorCode()).isEqualTo(ApiErrorCode.ACTIVITY_CODE_DUPLICATED));
  }

  /** 其他約束違反不是用戶端的錯，原樣往上丟，最後由全域處理回 500，不可誤判成代碼重複。 */
  @Test
  void createActivityRethrowsOtherIntegrityViolations() {
    when(repository.existsByCode("XMAS-2026")).thenReturn(false);
    var other = new DataIntegrityViolationException("CHECK constraint 'ck_activity_total_quota'");
    when(repository.saveAndFlush(any(Activity.class))).thenThrow(other);

    assertThatThrownBy(() -> service.createActivity(createRequest(STARTS_AT, ENDS_AT)))
        .isSameAs(other);
  }

  /** 修改成功：用一句 SQL 整組更新（含版本號比對），再讀回最新資料，回傳新的版本號與剩餘名額。 */
  @Test
  void updateActivityUpdatesInOneStatementAndReturnsReloadedActivity() {
    var reloaded = storedActivity(4L);
    var id = reloaded.getPublicId();
    when(jdbcRepository.update(id, 3L, "聖誕節加碼", "event@example.com", STARTS_AT, ENDS_AT, 200))
        .thenReturn(true);
    when(repository.findByPublicId(id)).thenReturn(Optional.of(reloaded));

    var result = service.updateActivity(id, 3L, updateRequest(STARTS_AT, ENDS_AT));

    assertThat(result.version()).isEqualTo(4L);
    assertThat(result.body().id()).isEqualTo(id);
    assertThat(result.body().code()).isEqualTo("XMAS-2026");
  }

  /** 更新 0 列、活動的版本號跟用戶端帶來的不同：資料已被別人改過，回 precondition_failed。 */
  @Test
  void updateActivityRejectsStaleVersion() {
    var id = UUID.randomUUID();
    when(jdbcRepository.update(any(), anyLong(), any(), any(), any(), any(), anyInt()))
        .thenReturn(false);
    when(jdbcRepository.findQuotaState(id))
        .thenReturn(Optional.of(new ActivityQuotaState(4L, STARTS_AT, ENDS_AT, 100, 100)));

    assertThatThrownBy(() -> service.updateActivity(id, 3L, updateRequest(STARTS_AT, ENDS_AT)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.errorCode()).isEqualTo(ApiErrorCode.PRECONDITION_FAILED));
  }

  /** 更新 0 列、活動不存在：回 activity_not_found。 */
  @Test
  void updateActivityThrowsWhenNotFound() {
    when(jdbcRepository.update(any(), anyLong(), any(), any(), any(), any(), anyInt()))
        .thenReturn(false);
    when(jdbcRepository.findQuotaState(MISSING_ID)).thenReturn(Optional.empty());

    assertThatThrownBy(
            () -> service.updateActivity(MISSING_ID, 0L, updateRequest(STARTS_AT, ENDS_AT)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.errorCode()).isEqualTo(ApiErrorCode.ACTIVITY_NOT_FOUND));
  }

  /** 更新 0 列、版本號相同：新的總名額小於已售出數量，回 total_quota_below_sold，target 是 totalQuota。 */
  @Test
  void updateActivityRejectsTotalQuotaBelowSold() {
    var id = UUID.randomUUID();
    when(jdbcRepository.update(any(), anyLong(), any(), any(), any(), any(), anyInt()))
        .thenReturn(false);
    // 總名額 300、剩 50，已售出 250；請求要改成 200
    when(jdbcRepository.findQuotaState(id))
        .thenReturn(Optional.of(new ActivityQuotaState(3L, STARTS_AT, ENDS_AT, 300, 50)));

    assertThatThrownBy(() -> service.updateActivity(id, 3L, updateRequest(STARTS_AT, ENDS_AT)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> {
              assertThat(ex.errorCode()).isEqualTo(ApiErrorCode.TOTAL_QUOTA_BELOW_SOLD);
              assertThat(ex.target()).isEqualTo("totalQuota");
            });
  }

  /** 修改時一樣檢查結束時間要晚於開始時間，不合法就不查資料庫。 */
  @Test
  void updateActivityRejectsEndNotAfterStart() {
    assertThatThrownBy(
            () -> service.updateActivity(MISSING_ID, 3L, updateRequest(ENDS_AT, STARTS_AT)))
        .isInstanceOfSatisfying(
            InvalidParameterException.class,
            ex -> {
              assertThat(ex.detailCode()).isEqualTo(ValidationDetailCode.INVALID_VALUE);
              assertThat(ex.target()).isEqualTo("endsAt");
            });
    verify(jdbcRepository, never()).update(any(), anyLong(), any(), any(), any(), any(), anyInt());
  }

  /** 刪除成功：刪除後立刻 flush，讓版本衝突在這個方法裡就發生。 */
  @Test
  void deleteActivityDeletesAndFlushes() {
    var stored = storedActivity(3L);
    when(repository.findByPublicId(stored.getPublicId())).thenReturn(Optional.of(stored));

    service.deleteActivity(stored.getPublicId(), 3L);

    verify(repository).delete(stored);
    verify(repository).flush();
  }

  /** 活動已經有訂單：外鍵 fk_orders_activity 擋下 DELETE，轉成 activity_has_orders。 */
  @Test
  void deleteActivityTranslatesOrdersForeignKeyViolation() {
    var stored = storedActivity(3L);
    when(repository.findByPublicId(stored.getPublicId())).thenReturn(Optional.of(stored));
    doThrow(
            new DataIntegrityViolationException(
                "The DELETE statement conflicted with the REFERENCE constraint \""
                    + Order.ACTIVITY_FOREIGN_KEY
                    + "\"."))
        .when(repository)
        .flush();

    assertThatThrownBy(() -> service.deleteActivity(stored.getPublicId(), 3L))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.errorCode()).isEqualTo(ApiErrorCode.ACTIVITY_HAS_ORDERS));
  }

  /** 刪除時其他資料完整性錯誤不是「有訂單」，原樣往上丟，不可誤判。 */
  @Test
  void deleteActivityRethrowsOtherIntegrityViolations() {
    var stored = storedActivity(3L);
    when(repository.findByPublicId(stored.getPublicId())).thenReturn(Optional.of(stored));
    var other = new DataIntegrityViolationException("REFERENCE constraint \"fk_other_table\"");
    doThrow(other).when(repository).flush();

    assertThatThrownBy(() -> service.deleteActivity(stored.getPublicId(), 3L)).isSameAs(other);
  }

  /** 版本不符時不刪除，回 precondition_failed。 */
  @Test
  void deleteActivityRejectsStaleVersion() {
    var stored = storedActivity(3L);
    when(repository.findByPublicId(stored.getPublicId())).thenReturn(Optional.of(stored));

    assertThatThrownBy(() -> service.deleteActivity(stored.getPublicId(), 2L))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.errorCode()).isEqualTo(ApiErrorCode.PRECONDITION_FAILED));
    verify(repository, never()).delete(any());
  }

  /** 要刪除的活動不存在時，回 activity_not_found。 */
  @Test
  void deleteActivityThrowsWhenNotFound() {
    when(repository.findByPublicId(MISSING_ID)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.deleteActivity(MISSING_ID, 0L))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.errorCode()).isEqualTo(ApiErrorCode.ACTIVITY_NOT_FOUND));
  }

  /** 建立一筆修改請求，只有時間由呼叫端指定。 */
  private static ActivityUpdateRequest updateRequest(Instant startsAt, Instant endsAt) {
    return new ActivityUpdateRequest("聖誕節加碼", "event@example.com", startsAt, endsAt, 200);
  }

  /** 建立一筆新增請求，只有時間由呼叫端指定。 */
  private static ActivityCreateRequest createRequest(Instant startsAt, Instant endsAt) {
    return new ActivityCreateRequest(
        "XMAS-2026", "聖誕節限量搶購", "event@example.com", startsAt, endsAt, 100);
  }

  /**
   * 模擬一筆已存在資料庫的活動。
   *
   * <p>內部 id 與版本號平常由資料庫和 JPA 設定；對外的 publicId 由建構子產生，Entity 沒有 setter，所以測試用反射直接寫入欄位。
   */
  private static Activity storedActivity(long version) {
    var activity =
        new Activity("XMAS-2026", "聖誕節限量搶購", "event@example.com", STARTS_AT, ENDS_AT, 100);
    ReflectionTestUtils.setField(activity, "id", 1L);
    ReflectionTestUtils.setField(activity, "version", version);
    return activity;
  }
}
