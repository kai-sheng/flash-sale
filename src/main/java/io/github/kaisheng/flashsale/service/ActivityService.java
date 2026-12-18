package io.github.kaisheng.flashsale.service;

import io.github.kaisheng.flashsale.common.web.Versioned;
import io.github.kaisheng.flashsale.dto.activity.ActivityResponse;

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
}
