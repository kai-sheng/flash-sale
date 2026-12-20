package io.github.kaisheng.flashsale.repository;

import io.github.kaisheng.flashsale.entity.Order;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

/** 訂單的資料存取，實作由 Spring Data 在啟動時產生。 */
public interface OrderRepository extends JpaRepository<Order, Long> {

  /**
   * 用對外 id 查詢訂單，並一起查出所屬活動。
   *
   * <p>{@code @EntityGraph}：用一句 JOIN 把活動一起查出來。回應需要活動的對外 id，不這樣做的話，讀取活動時會再多查一次資料庫。
   */
  @EntityGraph(attributePaths = "activity")
  Optional<Order> findByPublicId(UUID publicId);
}
