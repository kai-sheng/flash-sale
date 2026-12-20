package io.github.kaisheng.flashsale.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.kaisheng.flashsale.TestcontainersInitializer;
import io.github.kaisheng.flashsale.entity.Activity;
import io.github.kaisheng.flashsale.entity.Order;
import io.github.kaisheng.flashsale.entity.OrderStatus;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ContextConfiguration;

/** 用測試容器裡真的 SQL Server 測試訂單資料表：欄位型別、唯一鍵，以及查訂單時一併取得活動。 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(initializers = TestcontainersInitializer.class)
class OrderRepositoryTest {

  private static final Instant CREATED_AT = Instant.parse("2026-12-24T03:00:00.123456Z");

  @Autowired private OrderRepository orderRepository;

  @Autowired private ActivityRepository activityRepository;

  @Autowired private EntityManager entityManager;

  /** 存入後用對外 id 查回來，欄位不變，活動的對外 id 也拿得到。 */
  @Test
  void savedOrderIsFoundByPublicIdWithActivity() {
    var activity = saveActivity();
    var userId = UUID.randomUUID();
    var saved = orderRepository.saveAndFlush(new Order(activity, userId, CREATED_AT));
    entityManager.clear();

    var found = orderRepository.findByPublicId(saved.getPublicId()).orElseThrow();

    assertThat(found.getUserId()).isEqualTo(userId);
    assertThat(found.getStatus()).isEqualTo(OrderStatus.CREATED);
    assertThat(found.getCreatedAt()).isEqualTo(CREATED_AT);
    assertThat(found.getActivity().getPublicId()).isEqualTo(activity.getPublicId());
  }

  /** 同一個人在同一個活動存第二筆：被唯一鍵擋下，錯誤訊息帶有唯一鍵名稱，Service 靠它辨認。 */
  @Test
  void secondOrderOfSameUserForSameActivityViolatesUniqueKey() {
    var activity = saveActivity();
    var userId = UUID.randomUUID();
    orderRepository.saveAndFlush(new Order(activity, userId, CREATED_AT));

    assertThatThrownBy(() -> orderRepository.saveAndFlush(new Order(activity, userId, CREATED_AT)))
        .isInstanceOfSatisfying(
            DataIntegrityViolationException.class,
            ex ->
                assertThat(ex.getMostSpecificCause().getMessage())
                    .contains(Order.ACTIVITY_USER_UNIQUE_CONSTRAINT));
  }

  /** 同一個人在不同活動各下一筆是允許的。 */
  @Test
  void sameUserCanOrderInDifferentActivities() {
    var userId = UUID.randomUUID();
    orderRepository.saveAndFlush(new Order(saveActivity(), userId, CREATED_AT));
    orderRepository.saveAndFlush(new Order(saveActivity(), userId, CREATED_AT));
  }

  private Activity saveActivity() {
    return activityRepository.saveAndFlush(
        new Activity(
            "T-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(),
            "聖誕節限量搶購",
            "event@example.com",
            Instant.parse("2026-12-24T02:00:00Z"),
            Instant.parse("2026-12-24T04:00:00Z"),
            10));
  }
}
