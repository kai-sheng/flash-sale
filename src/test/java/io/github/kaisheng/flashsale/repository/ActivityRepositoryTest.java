package io.github.kaisheng.flashsale.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.kaisheng.flashsale.TestcontainersConfig;
import io.github.kaisheng.flashsale.entity.Activity;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

/**
 * 用測試容器裡真的 SQL Server 測試：資料表結構、型別對應、唯一索引與版本號是否如預期。資料表由 Flyway 照常建立。
 *
 * <p>{@code @DataJpaTest} 只載入 JPA 相關元件，每個測試結束自動 Rollback，不會留下資料。 預設會換成記憶體資料庫，所以用 {@code replace =
 * NONE} 指定沿用 {@link TestcontainersConfig} 提供的 SQL Server。
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestcontainersConfig.class)
class ActivityRepositoryTest {

  private static final Instant STARTS_AT = Instant.parse("2026-12-24T02:00:00Z");
  private static final Instant ENDS_AT = Instant.parse("2026-12-24T04:00:00Z");

  @Autowired private ActivityRepository repository;

  @Autowired private EntityManager entityManager;

  /** 新增後由資料庫產生 id，版本號從 0 開始。 */
  @Test
  void savingNewActivityAssignsIdAndVersionZero() {
    var code = uniqueCode();
    var saved = repository.saveAndFlush(newActivity(code));

    assertThat(saved.getId()).isNotNull();
    assertThat(saved.getVersion()).isZero();
  }

  /** 對外 id：建立時就產生，存入後可以用它查回同一筆；每筆都不一樣。 */
  @Test
  void publicIdIsAssignedAndFindable() {
    var first = repository.saveAndFlush(newActivity(uniqueCode()));
    var second = repository.saveAndFlush(newActivity(uniqueCode()));
    entityManager.clear();

    assertThat(first.getPublicId()).isNotNull().isNotEqualTo(second.getPublicId());
    assertThat(repository.findByPublicId(first.getPublicId()))
        .hasValueSatisfying(found -> assertThat(found.getId()).isEqualTo(first.getId()));
  }

  /** 不存在的對外 id 查不到資料。 */
  @Test
  void findByUnknownPublicIdReturnsEmpty() {
    assertThat(repository.findByPublicId(UUID.randomUUID())).isEmpty();
  }

  /** 中文名稱與 UTC 時間寫入再讀出後完全相同，證明欄位型別（NVARCHAR、DATETIMEOFFSET）正確。 */
  @Test
  void chineseNameAndUtcTimesSurviveRoundTrip() {
    var code = uniqueCode();
    var id = repository.saveAndFlush(newActivity(code)).getId();
    // 清掉 JPA 的快取，下一次 findById 才會真的去資料庫讀，而不是拿記憶體裡同一個物件
    entityManager.clear();

    var loaded = repository.findById(id).orElseThrow();

    assertThat(loaded.getName()).isEqualTo("聖誕節限量搶購");
    assertThat(loaded.getStartsAt()).isEqualTo(STARTS_AT);
    assertThat(loaded.getEndsAt()).isEqualTo(ENDS_AT);
  }

  /** 依代碼查詢是否存在：存過的回 true，沒存過的回 false。 */
  @Test
  void existsByCodeReflectsSavedCodes() {
    var code = uniqueCode();
    repository.saveAndFlush(newActivity(code));

    assertThat(repository.existsByCode(code)).isTrue();
    assertThat(repository.existsByCode(uniqueCode())).isFalse();
  }

  /** 代碼重複時，資料庫的唯一索引會擋下第二筆，錯誤訊息帶有索引名稱。 */
  @Test
  void duplicateCodeIsRejectedByUniqueIndex() {
    var code = uniqueCode();
    repository.saveAndFlush(newActivity(code));

    // Service 靠錯誤訊息裡的索引名稱，分辨「代碼重複」與其他約束違反，所以要確認 SQL Server 的訊息真的帶有這個名稱
    assertThatThrownBy(() -> repository.saveAndFlush(newActivity(code)))
        .isInstanceOfSatisfying(
            DataIntegrityViolationException.class,
            ex ->
                assertThat(ex.getMostSpecificCause().getMessage())
                    .contains(Activity.CODE_UNIQUE_CONSTRAINT));
  }

  /** 每次更新，版本號加 1。 */
  @Test
  void updateIncrementsVersion() {
    var code = uniqueCode();
    var activity = repository.saveAndFlush(newActivity(code));

    activity.update("聖誕節加碼", "event@example.com", STARTS_AT, ENDS_AT, 200);
    repository.saveAndFlush(activity);

    assertThat(activity.getVersion()).isEqualTo(1L);
  }

  /** 拿舊版本的資料存檔會失敗：模擬兩個人同時編輯，後存的人被擋下。 */
  @Test
  void updatingStaleCopyFailsWithOptimisticLock() {
    var code = uniqueCode();
    var id = repository.saveAndFlush(newActivity(code)).getId();
    entityManager.clear();

    // 兩個人都讀到版本 0
    var first = repository.findById(id).orElseThrow();
    entityManager.clear();
    var second = repository.findById(id).orElseThrow();
    entityManager.clear();

    // 第一個人先存，版本變成 1
    first.update("第一個人改的", "event@example.com", STARTS_AT, ENDS_AT, 200);
    repository.saveAndFlush(first);
    entityManager.clear();

    // 第二個人手上還是版本 0，存檔時 WHERE version = 0 找不到資料列
    second.update("第二個人改的", "event@example.com", STARTS_AT, ENDS_AT, 300);
    assertThatThrownBy(() -> repository.saveAndFlush(second))
        .isInstanceOf(ObjectOptimisticLockingFailureException.class);
  }

  /** 刪除也會比對版本號：拿舊版本的資料刪除，DELETE ... WHERE version = ? 找不到資料列而失敗。 */
  @Test
  void deletingStaleCopyFailsWithOptimisticLock() {
    var code = uniqueCode();
    var id = repository.saveAndFlush(newActivity(code)).getId();
    entityManager.clear();

    var stale = repository.findById(id).orElseThrow();
    entityManager.clear();
    var latest = repository.findById(id).orElseThrow();
    latest.update("別人先改了", "event@example.com", STARTS_AT, ENDS_AT, 200);
    repository.saveAndFlush(latest);
    entityManager.clear();

    assertThatThrownBy(
            () -> {
              repository.delete(stale);
              repository.flush();
            })
        .isInstanceOf(ObjectOptimisticLockingFailureException.class);
  }

  /** 分頁查詢只取一頁的筆數，並用多查一筆的方式得知還有沒有下一頁，不執行 COUNT。 */
  @Test
  void findAllByReturnsOneSliceAndTellsWhetherMoreExist() {
    repository.saveAndFlush(newActivity(uniqueCode()));
    repository.saveAndFlush(newActivity(uniqueCode()));
    repository.saveAndFlush(newActivity(uniqueCode()));

    var slice = repository.findAllBy(PageRequest.of(0, 2, Sort.by("id")));

    assertThat(slice.getContent()).hasSize(2);
    assertThat(slice.hasNext()).isTrue();
  }

  /**
   * 每次產生不同的活動代碼。
   *
   * <p>測試跟練習共用同一個資料庫，裡面可能已經有任何代碼的資料；寫死代碼會跟既有資料撞到唯一索引，所以每個測試用自己的隨機代碼，不假設資料庫是空的。
   */
  private static String uniqueCode() {
    return "T-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
  }

  /** 建立一筆欄位齊全的測試活動，代碼由呼叫端指定。 */
  private static Activity newActivity(String code) {
    return new Activity(code, "聖誕節限量搶購", "event@example.com", STARTS_AT, ENDS_AT, 100);
  }
}
