package io.github.kaisheng.flashsale.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.github.kaisheng.flashsale.common.error.ApiErrorCode;
import io.github.kaisheng.flashsale.common.error.BusinessException;
import io.github.kaisheng.flashsale.dto.activity.ActivityResponse;
import io.github.kaisheng.flashsale.entity.Activity;
import io.github.kaisheng.flashsale.repository.ActivityRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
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
