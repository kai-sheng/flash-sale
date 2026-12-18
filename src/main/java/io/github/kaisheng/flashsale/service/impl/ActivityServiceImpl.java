package io.github.kaisheng.flashsale.service.impl;

import io.github.kaisheng.flashsale.common.error.ApiErrorCode;
import io.github.kaisheng.flashsale.common.error.BusinessException;
import io.github.kaisheng.flashsale.common.web.Versioned;
import io.github.kaisheng.flashsale.dto.activity.ActivityCreateRequest;
import io.github.kaisheng.flashsale.dto.activity.ActivityResponse;
import io.github.kaisheng.flashsale.entity.Activity;
import io.github.kaisheng.flashsale.repository.ActivityRepository;
import io.github.kaisheng.flashsale.service.ActivityService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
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

  /** {@inheritDoc} */
  @Override
  @Transactional
  public Versioned<ActivityResponse> createActivity(ActivityCreateRequest request) {
    if (!request.endsAt().isAfter(request.startsAt())) {
      throw new BusinessException(ApiErrorCode.VALIDATION_FAILED, "結束時間必須晚於開始時間", "endsAt");
    }
    // 第一道防線：先查一次，絕大多數的重複在這裡就擋下，訊息也比較明確
    if (activityRepository.existsByCode(request.code())) {
      throw new BusinessException(ApiErrorCode.ACTIVITY_CODE_DUPLICATED, null, "code");
    }
    var activity =
        new Activity(
            request.code(),
            request.name(),
            request.organizerEmail(),
            request.startsAt(),
            request.endsAt(),
            request.totalQuota());
    try {
      // saveAndFlush 立刻執行 INSERT，違反唯一索引的錯誤才會在這裡發生，而不是等到交易提交時
      var saved = activityRepository.saveAndFlush(activity);
      return new Versioned<>(ActivityResponse.from(saved), saved.getVersion());
    } catch (DataIntegrityViolationException ex) {
      // 第二道防線：兩個請求同時通過上面的檢查，後到的會被資料庫的唯一索引擋下
      if (isCodeDuplicate(ex)) {
        throw new BusinessException(ApiErrorCode.ACTIVITY_CODE_DUPLICATED, null, "code", ex);
      }
      throw ex;
    }
  }

  /** 從資料庫錯誤訊息裡的索引名稱，判斷是不是代碼重複；其他約束違反不可誤判。 */
  private static boolean isCodeDuplicate(DataIntegrityViolationException ex) {
    var message = ex.getMostSpecificCause().getMessage();
    return message != null && message.contains(Activity.CODE_UNIQUE_CONSTRAINT);
  }
}
