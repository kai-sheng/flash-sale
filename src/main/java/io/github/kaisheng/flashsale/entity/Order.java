package io.github.kaisheng.flashsale.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * 訂單，對應資料表 {@code orders}。一筆訂單代表一個人在一個活動搶到一個名額。
 *
 * <p>建立後目前沒有任何欄位可以修改，所以不提供 setter，所有欄位都是 {@code updatable = false}。
 */
@Entity
@Table(name = "orders")
public class Order {

  /** (activity_id, user_id) 唯一鍵的名稱，與 Flyway 建表 SQL 一致；Service 用它從資料庫錯誤中辨認「重複下單」。 */
  public static final String ACTIVITY_USER_UNIQUE_CONSTRAINT = "uq_orders_activity_user";

  /** 訂單指向活動的外鍵名稱，與 Flyway 建表 SQL 一致；Service 用它辨認「活動已有訂單，不能刪除」。 */
  public static final String ACTIVITY_FOREIGN_KEY = "fk_orders_activity";

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "public_id", nullable = false, updatable = false, unique = true)
  private UUID publicId;

  // LAZY：查訂單時不一定需要活動；需要時由 Repository 指定一起查（見 OrderRepository）
  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "activity_id", nullable = false, updatable = false)
  private Activity activity;

  @Column(name = "user_id", nullable = false, updatable = false)
  private UUID userId;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 20, updatable = false)
  private OrderStatus status;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  /** 給 JPA 從資料庫讀出時建立物件用，程式不直接呼叫。 */
  protected Order() {}

  /**
   * 建立一筆尚未存入資料庫的新訂單，狀態為 {@link OrderStatus#CREATED}。
   *
   * @param activity 下單的活動
   * @param userId 下單的使用者
   * @param createdAt 下單時間（UTC），由呼叫端用注入的 Clock 取得
   */
  public Order(Activity activity, UUID userId, Instant createdAt) {
    this.publicId = UUID.randomUUID();
    this.activity = activity;
    this.userId = userId;
    this.status = OrderStatus.CREATED;
    this.createdAt = createdAt;
  }

  /** 資料庫產生的流水號，只在內部使用，不可出現在 API；尚未存入時為 null。 */
  public Long getId() {
    return id;
  }

  /** 對外 id，API 的網址與回應都用它。 */
  public UUID getPublicId() {
    return publicId;
  }

  /** 下單的活動。查詢時若沒有一起查活動，第一次存取會再查一次資料庫，而且必須在交易內。 */
  public Activity getActivity() {
    return activity;
  }

  /** 下單的使用者。 */
  public UUID getUserId() {
    return userId;
  }

  /** 訂單狀態。 */
  public OrderStatus getStatus() {
    return status;
  }

  /** 下單時間（UTC）。 */
  public Instant getCreatedAt() {
    return createdAt;
  }
}
