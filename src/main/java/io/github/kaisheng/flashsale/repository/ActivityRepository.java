package io.github.kaisheng.flashsale.repository;

import io.github.kaisheng.flashsale.entity.Activity;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * 活動的資料存取。
 *
 * <p>只宣告介面，實作由 Spring Data 在啟動時產生：{@code findById}、{@code save}、{@code deleteById}、分頁查詢等 CRUD
 * 方法都繼承自 {@link JpaRepository}。
 */
public interface ActivityRepository extends JpaRepository<Activity, Long> {

  /**
   * 代碼是否已存在。
   *
   * <p>Spring Data 依方法名稱產生查詢：{@code existsBy} + 欄位名 {@code Code}，等於 {@code SELECT ... WHERE code =
   * ?}。
   */
  boolean existsByCode(String code);

  /**
   * 分頁查詢全部活動，只取一頁。
   *
   * <p>回傳 {@link Slice} 而不是 {@code Page}：{@code Page} 每次都要多執行一次 {@code COUNT(*)} 算總筆數，資料多時很慢；
   * {@code Slice} 只多查一筆，用來判斷有沒有下一頁。
   */
  Slice<Activity> findAllBy(Pageable pageable);

  /** 用對外 id 查詢，走 public_id 的唯一索引。 */
  Optional<Activity> findByPublicId(UUID publicId);
}
