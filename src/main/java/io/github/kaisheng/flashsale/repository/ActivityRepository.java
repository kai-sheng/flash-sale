package io.github.kaisheng.flashsale.repository;

import io.github.kaisheng.flashsale.entity.Activity;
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
}
