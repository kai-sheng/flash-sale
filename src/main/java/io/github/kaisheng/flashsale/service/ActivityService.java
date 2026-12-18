package io.github.kaisheng.flashsale.service;

import io.github.kaisheng.flashsale.common.web.Versioned;
import io.github.kaisheng.flashsale.dto.activity.ActivityCreateRequest;
import io.github.kaisheng.flashsale.dto.activity.ActivityResponse;
import org.springframework.data.domain.Slice;

/** 活動的業務邏輯。Controller 只依賴這個介面，不直接依賴實作。 */
public interface ActivityService {

  /**
   * 查詢單一活動。
   *
   * @param id 活動 id
   * @return 活動資料與目前的版本號
   * @throws io.github.kaisheng.flashsale.common.error.BusinessException 活動不存在時，錯誤碼 {@code
   *     activity_not_found}
   */
  Versioned<ActivityResponse> getActivity(long id);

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
   * @throws io.github.kaisheng.flashsale.common.error.BusinessException 結束時間沒有晚於開始時間時為 {@code
   *     validation_failed}；代碼已存在時為 {@code activity_code_duplicated}
   */
  Versioned<ActivityResponse> createActivity(ActivityCreateRequest request);
}
