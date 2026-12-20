package io.github.kaisheng.flashsale.repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * 活動的條件更新：用 {@link JdbcClient} 直接執行 SQL，每個方法都是一句「條件都成立才更新」的 UPDATE。
 *
 * <p>為什麼不用 JPA：JPA 的修改是「先讀出、在記憶體改、再整筆寫回」。讀和寫之間別人可能已經改過，寫回時就會蓋掉別人的結果。 這裡把檢查和修改放在同一句
 * SQL，由資料庫在鎖住這一列時一次完成，中間不可能被插隊。
 *
 * <p>跟 JPA 共用同一個交易：Service 方法上的 {@code @Transactional} 開的交易，這裡的 SQL 也在裡面。
 */
@Repository
@RequiredArgsConstructor
public class ActivityJdbcRepository {

  private final JdbcClient jdbc;

  /**
   * 扣一個名額。只有「還有名額、而且現在在活動期間內」時才扣。
   *
   * <p>多個請求同時執行時，資料庫讓它們排隊更新同一列，每一句都看到前一句扣完的值；剩 0 時條件不成立，更新 0 列。所以成交數不會超過名額。
   *
   * @param activityId 活動的內部 id
   * @param now 現在時間（UTC）
   * @return 扣到了回傳 true；更新 0 列（不存在、不在期間內、名額已滿）回傳 false
   */
  public boolean decrementRemainingQuota(long activityId, Instant now) {
    var rows =
        jdbc.sql(
                """
                UPDATE activity
                SET remaining_quota = remaining_quota - 1
                WHERE id = :id
                  AND remaining_quota > 0
                  AND starts_at <= :now
                  AND ends_at > :now
                """)
            .param("id", activityId)
            .param("now", utc(now))
            .update();
    return rows == 1;
  }

  /**
   * 修改活動：整組欄位寫入，版本號加 1，剩餘名額依總名額的差額調整。
   *
   * <p>只有「版本號等於用戶端看到的、而且新的總名額不小於已售出數量」時才更新。SQL Server 的 SET 裡引用的欄位都是更新前的值， 所以 {@code
   * remaining_quota + (新總名額 - total_quota)} 用的是舊的總名額。
   *
   * @param publicId 活動的對外 id
   * @param expectedVersion 用戶端看到的版本號（來自 If-Match）
   * @return 更新成功回傳 true；更新 0 列（不存在、版本不符、總名額小於已售出）回傳 false
   */
  public boolean update(
      UUID publicId,
      long expectedVersion,
      String name,
      String organizerEmail,
      Instant startsAt,
      Instant endsAt,
      int totalQuota) {
    var rows =
        jdbc.sql(
                """
                UPDATE activity
                SET name = :name,
                    organizer_email = :organizerEmail,
                    starts_at = :startsAt,
                    ends_at = :endsAt,
                    remaining_quota = remaining_quota + (:totalQuota - total_quota),
                    total_quota = :totalQuota,
                    version = version + 1
                WHERE public_id = :publicId
                  AND version = :expectedVersion
                  AND total_quota - remaining_quota <= :totalQuota
                """)
            .param("name", name)
            .param("organizerEmail", organizerEmail)
            .param("startsAt", utc(startsAt))
            .param("endsAt", utc(endsAt))
            .param("totalQuota", totalQuota)
            .param("publicId", publicId.toString())
            .param("expectedVersion", expectedVersion)
            .update();
    return rows == 1;
  }

  /** 查詢活動目前的版本號、期間與名額，用來判斷條件更新為什麼失敗。查不到回傳空。 */
  public Optional<ActivityQuotaState> findQuotaState(UUID publicId) {
    return jdbc.sql(
            """
            SELECT version, starts_at, ends_at, total_quota, remaining_quota
            FROM activity
            WHERE public_id = :publicId
            """)
        .param("publicId", publicId.toString())
        .query((rs, rowNum) ->
            new ActivityQuotaState(
                rs.getLong("version"),
                rs.getObject("starts_at", OffsetDateTime.class).toInstant(),
                rs.getObject("ends_at", OffsetDateTime.class).toInstant(),
                rs.getInt("total_quota"),
                rs.getInt("remaining_quota")))
        .optional();
  }

  /** 時間參數一律以 UTC 的 OffsetDateTime 傳給驅動程式，對應 DATETIMEOFFSET 欄位。 */
  private static OffsetDateTime utc(Instant instant) {
    return instant.atOffset(ZoneOffset.UTC);
  }
}
