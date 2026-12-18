package io.github.kaisheng.flashsale.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/**
 * 限量搶購活動，對應資料表 {@code activity}。
 *
 * <p>只開放建構子與 {@link #update} 改資料，不提供 setter：欄位只能整組一起改，不會出現只改到一半的狀態。
 *
 * <p>{@code @Column} 上的長度與 nullable 只是文件，資料表由 Flyway 的 SQL 檔建立；啟動時 {@code ddl-auto=validate} 會比對兩邊，
 * 對不上就啟動失敗。
 */
@Entity
@Table(name = "activity")
public class Activity {

  /** 代碼唯一索引的名稱，與 Flyway 建表 SQL 一致；Service 用它從資料庫錯誤中辨認「代碼重複」。 */
  public static final String CODE_UNIQUE_CONSTRAINT = "uq_activity_code";

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  // 對外 id：建立時由程式產生（UUID v4，完全隨機），之後不可修改
  @Column(name = "public_id", nullable = false, updatable = false, unique = true)
  private UUID publicId;

  @Column(name = "code", nullable = false, length = 32, updatable = false)
  private String code;

  @Column(name = "name", nullable = false, length = 100)
  private String name;

  @Column(name = "organizer_email", nullable = false, length = 254)
  private String organizerEmail;

  @Column(name = "starts_at", nullable = false)
  private Instant startsAt;

  @Column(name = "ends_at", nullable = false)
  private Instant endsAt;

  @Column(name = "total_quota", nullable = false)
  private int totalQuota;

  // 包裝型別：新物件為 null，寫入時 JPA 設為 0，之後每次 UPDATE 自動加 1
  @Version
  @Column(name = "version", nullable = false)
  private Long version;

  /** 給 JPA 從資料庫讀出時建立物件用，程式不直接呼叫。 */
  protected Activity() {}

  /** 建立一筆尚未存入資料庫的新活動。 */
  public Activity(
      String code,
      String name,
      String organizerEmail,
      Instant startsAt,
      Instant endsAt,
      int totalQuota) {
    this.publicId = UUID.randomUUID();
    this.code = code;
    this.name = name;
    this.organizerEmail = organizerEmail;
    this.startsAt = startsAt;
    this.endsAt = endsAt;
    this.totalQuota = totalQuota;
  }

  /** 整組更新可修改的欄位。代碼建立後不可修改，所以不在參數裡。 */
  public void update(
      String name, String organizerEmail, Instant startsAt, Instant endsAt, int totalQuota) {
    this.name = name;
    this.organizerEmail = organizerEmail;
    this.startsAt = startsAt;
    this.endsAt = endsAt;
    this.totalQuota = totalQuota;
  }

  /** 資料庫產生的流水號，只在內部使用（資料表關聯、排序），不可出現在 API；尚未存入時為 null。 */
  public Long getId() {
    return id;
  }

  /** 對外 id，API 的網址與回應都用它。建立物件時就產生，不必等存入資料庫。 */
  public UUID getPublicId() {
    return publicId;
  }

  /** 活動代碼，例如 XMAS-2026，全表唯一。 */
  public String getCode() {
    return code;
  }

  /** 活動名稱。 */
  public String getName() {
    return name;
  }

  /** 主辦人聯絡信箱。 */
  public String getOrganizerEmail() {
    return organizerEmail;
  }

  /** 開始時間（UTC）。 */
  public Instant getStartsAt() {
    return startsAt;
  }

  /** 結束時間（UTC），一定晚於開始時間。 */
  public Instant getEndsAt() {
    return endsAt;
  }

  /** 總名額，大於 0。 */
  public int getTotalQuota() {
    return totalQuota;
  }

  /** 樂觀鎖版本號；尚未存入時為 null，存入後從 0 開始。 */
  public Long getVersion() {
    return version;
  }
}
