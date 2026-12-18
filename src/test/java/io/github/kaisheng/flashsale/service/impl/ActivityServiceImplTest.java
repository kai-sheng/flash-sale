package io.github.kaisheng.flashsale.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.kaisheng.flashsale.common.error.ApiErrorCode;
import io.github.kaisheng.flashsale.common.error.BusinessException;
import io.github.kaisheng.flashsale.dto.activity.ActivityCreateRequest;
import io.github.kaisheng.flashsale.dto.activity.ActivityResponse;
import io.github.kaisheng.flashsale.dto.activity.ActivityUpdateRequest;
import io.github.kaisheng.flashsale.entity.Activity;
import io.github.kaisheng.flashsale.repository.ActivityRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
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

  private final ActivityRepository repository = mock(ActivityRepository.class);
  private final ActivityServiceImpl service = new ActivityServiceImpl(repository);

  /** 查得到時，回傳轉換後的資料與目前的版本號。 */
  @Test
  void getActivityReturnsResponseWithVersion() {
    when(repository.findById(1L)).thenReturn(Optional.of(storedActivity(1L, 3L)));

    var result = service.getActivity(1L);

    assertThat(result.version()).isEqualTo(3L);
    assertThat(result.body().id()).isEqualTo(1L);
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
    when(repository.findById(99L)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.getActivity(99L))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.errorCode()).isEqualTo(ApiErrorCode.ACTIVITY_NOT_FOUND));
  }

  /** 列表依 id 由小到大排序查詢，並把每筆 Entity 轉成回應資料，保留「是否有下一頁」。 */
  @Test
  void listActivitiesQueriesSortedByIdAndMapsToResponses() {
    var pageable = PageRequest.of(1, 2, Sort.by("id"));
    when(repository.findAllBy(pageable))
        .thenReturn(new SliceImpl<>(List.of(storedActivity(3L, 0L)), pageable, true));

    var result = service.listActivities(1, 2);

    assertThat(result.getContent()).extracting(ActivityResponse::id).containsExactly(3L);
    assertThat(result.hasNext()).isTrue();
  }

  /** 新增成功：存入資料庫，回傳資料庫產生的 id 與版本號 0。 */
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
    assertThat(result.body().id()).isEqualTo(1L);
    assertThat(result.body().code()).isEqualTo("XMAS-2026");
    assertThat(result.body().totalQuota()).isEqualTo(100);
  }

  /** 結束時間沒有晚於開始時間：回 validation_failed，target 是 endsAt，而且不寫入資料庫。 */
  @Test
  void createActivityRejectsEndNotAfterStart() {
    assertThatThrownBy(() -> service.createActivity(createRequest(STARTS_AT, STARTS_AT)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> {
              assertThat(ex.errorCode()).isEqualTo(ApiErrorCode.VALIDATION_FAILED);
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

  /** 修改成功：欄位整組更新，回傳寫入後的新版本號。 */
  @Test
  void updateActivityAppliesChangesAndReturnsNewVersion() {
    var stored = storedActivity(1L, 3L);
    when(repository.findById(1L)).thenReturn(Optional.of(stored));
    when(repository.saveAndFlush(stored))
        .thenAnswer(invocation -> {
          // 模擬 JPA 寫入時把版本號加 1
          ReflectionTestUtils.setField(stored, "version", 4L);
          return stored;
        });

    var result = service.updateActivity(1L, 3L, updateRequest(STARTS_AT, ENDS_AT));

    assertThat(result.version()).isEqualTo(4L);
    assertThat(result.body().name()).isEqualTo("聖誕節加碼");
    assertThat(result.body().totalQuota()).isEqualTo(200);
    assertThat(result.body().code()).isEqualTo("XMAS-2026");
  }

  /** 第一道防線：用戶端帶來的版本跟資料庫目前的不同，回 precondition_failed，而且不寫入。 */
  @Test
  void updateActivityRejectsStaleVersion() {
    when(repository.findById(1L)).thenReturn(Optional.of(storedActivity(1L, 3L)));

    assertThatThrownBy(() -> service.updateActivity(1L, 2L, updateRequest(STARTS_AT, ENDS_AT)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.errorCode()).isEqualTo(ApiErrorCode.PRECONDITION_FAILED));
    verify(repository, never()).saveAndFlush(any());
  }

  /** 要修改的活動不存在時，回 activity_not_found。 */
  @Test
  void updateActivityThrowsWhenNotFound() {
    when(repository.findById(99L)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.updateActivity(99L, 0L, updateRequest(STARTS_AT, ENDS_AT)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.errorCode()).isEqualTo(ApiErrorCode.ACTIVITY_NOT_FOUND));
  }

  /** 修改時一樣檢查結束時間要晚於開始時間，不合法就不查資料庫。 */
  @Test
  void updateActivityRejectsEndNotAfterStart() {
    assertThatThrownBy(() -> service.updateActivity(1L, 3L, updateRequest(ENDS_AT, STARTS_AT)))
        .isInstanceOfSatisfying(
            BusinessException.class, ex -> assertThat(ex.target()).isEqualTo("endsAt"));
    verify(repository, never()).findById(any());
  }

  /** 刪除成功：刪除後立刻 flush，讓版本衝突在這個方法裡就發生。 */
  @Test
  void deleteActivityDeletesAndFlushes() {
    var stored = storedActivity(1L, 3L);
    when(repository.findById(1L)).thenReturn(Optional.of(stored));

    service.deleteActivity(1L, 3L);

    verify(repository).delete(stored);
    verify(repository).flush();
  }

  /** 版本不符時不刪除，回 precondition_failed。 */
  @Test
  void deleteActivityRejectsStaleVersion() {
    when(repository.findById(1L)).thenReturn(Optional.of(storedActivity(1L, 3L)));

    assertThatThrownBy(() -> service.deleteActivity(1L, 2L))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.errorCode()).isEqualTo(ApiErrorCode.PRECONDITION_FAILED));
    verify(repository, never()).delete(any());
  }

  /** 要刪除的活動不存在時，回 activity_not_found。 */
  @Test
  void deleteActivityThrowsWhenNotFound() {
    when(repository.findById(99L)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.deleteActivity(99L, 0L))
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
   * <p>id 與版本號平常由資料庫和 JPA 設定，Entity 沒有 setter，所以測試用反射直接寫入欄位。
   */
  private static Activity storedActivity(long id, long version) {
    var activity =
        new Activity("XMAS-2026", "聖誕節限量搶購", "event@example.com", STARTS_AT, ENDS_AT, 100);
    ReflectionTestUtils.setField(activity, "id", id);
    ReflectionTestUtils.setField(activity, "version", version);
    return activity;
  }
}
