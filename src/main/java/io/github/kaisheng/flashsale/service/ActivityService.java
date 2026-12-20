package io.github.kaisheng.flashsale.service;

import io.github.kaisheng.flashsale.common.web.Versioned;
import io.github.kaisheng.flashsale.dto.activity.ActivityCreateRequest;
import io.github.kaisheng.flashsale.dto.activity.ActivityResponse;
import io.github.kaisheng.flashsale.dto.activity.ActivityUpdateRequest;
import java.util.UUID;
import org.springframework.data.domain.Slice;

/** 活動的業務邏輯。Controller 只依賴這個介面，不直接依賴實作。 */
public interface ActivityService {

  /**
   * 查詢單一活動。
   *
   * @param id 活動的對外 id
   * @return 活動資料與目前的版本號
   * @throws io.github.kaisheng.flashsale.common.error.BusinessException 活動不存在時，錯誤碼 {@code
   *     activity_not_found}
   */
  Versioned<ActivityResponse> getActivity(UUID id);

  /**
   * 分頁查詢活動，依 id 由小到大排序。
   *
   * @param page 第幾頁，從 0 開始
   * @param size 每頁筆數
   * @return 這一頁的活動，以及是否還有下一頁
   */
  Slice<ActivityResponse> listActivities(int page, int size);

  /**
   * 新增活動。
   *
   * @param request 已通過欄位驗證的請求
   * @return 新活動的資料與版本號（0）
   * @throws io.github.kaisheng.flashsale.common.error.InvalidParameterException 結束時間沒有晚於開始時間（{@code
   *     invalid_value}，target 是 {@code endsAt}）
   * @throws io.github.kaisheng.flashsale.common.error.BusinessException 代碼已存在時為 {@code
   *     activity_code_duplicated}
   */
  Versioned<ActivityResponse> createActivity(ActivityCreateRequest request);

  /**
   * 修改活動，整組取代可修改的欄位。修改總名額時，剩餘名額跟著增減，已售出的數量不變。
   *
   * @param id 活動的對外 id
   * @param expectedVersion 用戶端手上的版本號，來自 {@code If-Match}
   * @param request 已通過欄位驗證的請求
   * @return 修改後的資料與新版本號
   * @throws io.github.kaisheng.flashsale.common.error.BusinessException 活動不存在為 {@code
   *     activity_not_found}；版本不符為 {@code precondition_failed}；新的總名額小於已售出數量為 {@code
   *     total_quota_below_sold}
   * @throws io.github.kaisheng.flashsale.common.error.InvalidParameterException 結束時間沒有晚於開始時間（{@code
   *     invalid_value}，target 是 {@code endsAt}）
   */
  Versioned<ActivityResponse> updateActivity(
      UUID id, long expectedVersion, ActivityUpdateRequest request);

  /**
   * 刪除活動。
   *
   * @param id 活動的對外 id
   * @param expectedVersion 用戶端手上的版本號，來自 {@code If-Match}
   * @throws io.github.kaisheng.flashsale.common.error.BusinessException 活動不存在為 {@code
   *     activity_not_found}；版本不符為 {@code precondition_failed}；活動已經有訂單為 {@code activity_has_orders}
   */
  void deleteActivity(UUID id, long expectedVersion);
}
