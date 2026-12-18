package io.github.kaisheng.flashsale.service.impl;

import io.github.kaisheng.flashsale.common.error.ApiErrorCode;
import io.github.kaisheng.flashsale.common.error.BusinessException;
import io.github.kaisheng.flashsale.common.web.Versioned;
import io.github.kaisheng.flashsale.dto.activity.ActivityResponse;
import io.github.kaisheng.flashsale.repository.ActivityRepository;
import io.github.kaisheng.flashsale.service.ActivityService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link ActivityService} 的實作，也是交易邊界。
 *
 * <p>Entity 只在這一層使用，離開前一律轉成 DTO，Controller 不會拿到 Entity。
 */
@Service
public class ActivityServiceImpl implements ActivityService {

  private final ActivityRepository activityRepository;

  /** 建構子注入 Repository。 */
  public ActivityServiceImpl(ActivityRepository activityRepository) {
    this.activityRepository = activityRepository;
  }

  /** {@inheritDoc} */
  @Override
  @Transactional(readOnly = true)
  public Versioned<ActivityResponse> getActivity(long id) {
    var activity =
        activityRepository
            .findById(id)
            .orElseThrow(() -> new BusinessException(ApiErrorCode.ACTIVITY_NOT_FOUND));
    return new Versioned<>(ActivityResponse.from(activity), activity.getVersion());
  }
}
