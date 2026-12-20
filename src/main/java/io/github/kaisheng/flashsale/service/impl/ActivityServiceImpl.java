package io.github.kaisheng.flashsale.service.impl;

import io.github.kaisheng.flashsale.common.error.ApiErrorCode;
import io.github.kaisheng.flashsale.common.error.BusinessException;
import io.github.kaisheng.flashsale.common.error.InvalidParameterException;
import io.github.kaisheng.flashsale.common.error.ValidationDetailCode;
import io.github.kaisheng.flashsale.common.web.Versioned;
import io.github.kaisheng.flashsale.dto.activity.ActivityCreateRequest;
import io.github.kaisheng.flashsale.dto.activity.ActivityResponse;
import io.github.kaisheng.flashsale.dto.activity.ActivityUpdateRequest;
import io.github.kaisheng.flashsale.entity.Activity;
import io.github.kaisheng.flashsale.repository.ActivityRepository;
import io.github.kaisheng.flashsale.service.ActivityService;
import java.time.Instant;
import java.util.UUID;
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
  public Versioned<ActivityResponse> getActivity(UUID id) {
    var activity = findOrThrow(id);
    return new Versioned<>(ActivityResponse.from(activity), activity.getVersion());
  }

  /** {@inheritDoc} */
  @Override
  @Transactional(readOnly = true)
  public Slice<ActivityResponse> listActivities(int page, int size) {
    // 一定要指定排序：沒有 ORDER BY 時資料庫不保證順序，換頁可能重複或漏掉資料。
    // 用內部流水號排序（等於建立順序，走叢集索引），只用來排序，不會回傳給用戶端
    var pageable = PageRequest.of(page, size, Sort.by("id"));
    return activityRepository.findAllBy(pageable).map(ActivityResponse::from);
  }

  /** {@inheritDoc} */
  @Override
  @Transactional
  public Versioned<ActivityResponse> createActivity(ActivityCreateRequest request) {
    requireEndAfterStart(request.startsAt(), request.endsAt());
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

  /** {@inheritDoc} */
  @Override
  @Transactional
  public Versioned<ActivityResponse> updateActivity(
      UUID id, long expectedVersion, ActivityUpdateRequest request) {
    requireEndAfterStart(request.startsAt(), request.endsAt());
    var activity = findWithVersion(id, expectedVersion);
    activity.update(
        request.name(),
        request.organizerEmail(),
        request.startsAt(),
        request.endsAt(),
        request.totalQuota());
    // 第二道防線：saveAndFlush 立刻執行 UPDATE ... WHERE version = ?；比對之後才被別人改掉的話，
    // 會丟出樂觀鎖例外，交易回滾，由 GlobalExceptionHandler 轉成 412。
    // 立刻寫入也才拿得到加 1 後的版本號，放進回應的 ETag。
    var saved = activityRepository.saveAndFlush(activity);
    return new Versioned<>(ActivityResponse.from(saved), saved.getVersion());
  }

  /** {@inheritDoc} */
  @Override
  @Transactional
  public void deleteActivity(UUID id, long expectedVersion) {
    var activity = findWithVersion(id, expectedVersion);
    activityRepository.delete(activity);
    // 第二道防線：flush 立刻執行 DELETE ... WHERE id = ? AND version = ?，衝突時在這裡就丟出樂觀鎖例外
    activityRepository.flush();
  }

  /**
   * 讀出活動並比對版本號，修改與刪除共用。
   *
   * <p>第一道防線：用戶端看到的版本已經不是最新的，代表在他編輯期間有人改過，不可覆蓋或刪除。
   */
  private Activity findWithVersion(UUID id, long expectedVersion) {
    var activity = findOrThrow(id);
    if (activity.getVersion() != expectedVersion) {
      throw new BusinessException(ApiErrorCode.PRECONDITION_FAILED);
    }
    return activity;
  }

  /** 用對外 id 讀出活動，查不到就丟 activity_not_found。 */
  private Activity findOrThrow(UUID id) {
    return activityRepository
        .findByPublicId(id)
        .orElseThrow(() -> new BusinessException(ApiErrorCode.ACTIVITY_NOT_FOUND));
  }

  /**
   * 結束時間必須晚於開始時間。
   *
   * <p>這是驗證錯誤，不是業務錯誤：丟 {@link InvalidParameterException}，回應才會跟欄位驗證一樣放在 {@code details}（明細代碼 {@code
   * invalid_value}、target 是 {@code endsAt}）。
   */
  private static void requireEndAfterStart(Instant startsAt, Instant endsAt) {
    if (!endsAt.isAfter(startsAt)) {
      throw new InvalidParameterException(
          ValidationDetailCode.INVALID_VALUE, "endsAt", "結束時間必須晚於開始時間");
    }
  }

  /** 從資料庫錯誤訊息裡的索引名稱，判斷是不是代碼重複；其他約束違反不可誤判。 */
  private static boolean isCodeDuplicate(DataIntegrityViolationException ex) {
    var message = ex.getMostSpecificCause().getMessage();
    return message != null && message.contains(Activity.CODE_UNIQUE_CONSTRAINT);
  }
}
