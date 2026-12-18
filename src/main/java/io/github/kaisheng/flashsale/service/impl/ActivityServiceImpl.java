package io.github.kaisheng.flashsale.service.impl;

import io.github.kaisheng.flashsale.common.error.ApiErrorCode;
import io.github.kaisheng.flashsale.common.error.BusinessException;
import io.github.kaisheng.flashsale.common.web.Versioned;
import io.github.kaisheng.flashsale.dto.activity.ActivityResponse;
import io.github.kaisheng.flashsale.repository.ActivityRepository;
import io.github.kaisheng.flashsale.service.ActivityService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link ActivityService} 的實作，也是交易邊界。
 *
 * <p>Entity 只在這一層使用，離開前一律轉成 DTO，Controller 不會拿到 Entity。
 */
@Service
@RequiredArgsConstructor
public class ActivityServiceImpl implements ActivityService {

  private final ActivityRepository activityRepository;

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

  /** {@inheritDoc} */
  @Override
  @Transactional(readOnly = true)
  public Slice<ActivityResponse> listActivities(int page, int size) {
    // 一定要指定排序：沒有 ORDER BY 時資料庫不保證順序，換頁可能重複或漏掉資料
    var pageable = PageRequest.of(page, size, Sort.by("id"));
    return activityRepository.findAllBy(pageable).map(ActivityResponse::from);
  }
}
