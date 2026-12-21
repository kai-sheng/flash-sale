package io.github.kaisheng.flashsale;

import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.mssqlserver.MSSQLServerContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * 測試用的 SQL Server 與 Redis：由 Docker 啟動，測試不連任何外部機器，也不需要 DB_*、REDIS_* 環境變數。
 *
 * <p>用法：需要資料庫或 Redis 的 Spring 測試加上 {@code @ContextConfiguration(initializers =
 * TestcontainersInitializer.class)}。
 *
 * <p>兩個容器整個測試執行只啟動一次，所有測試類別共用（SQL Server 啟動要十幾秒，每個類別各起一次太慢）。測試結束後由 Testcontainers 的清理容器自動移除。
 *
 * <p>為什麼用 {@link ApplicationContextInitializer}：它在 Spring 容器建立任何 Bean 之前執行，連線屬性一開始就是容器的實際位址。
 * application.properties 的連線設定是 {@code ${DB_URL}}、{@code ${REDIS_PORT}} 這類佔位字串，沒有環境變數時會綁定失敗； 啟動真的
 * Tomcat 的測試（{@code RANDOM_PORT}）會在一般 Bean 之前先建立 Filter，而冪等 Filter 一路依賴到 Redis 設定，所以屬性必須在最早的時間點就位。
 */
public class TestcontainersInitializer
    implements ApplicationContextInitializer<ConfigurableApplicationContext> {

  private static final int REDIS_PORT = 6379;

  // 固定版本標籤：latest 會隨微軟發布新版而改變，同一個 commit 在不同時間跑可能拿到不同版本的資料庫
  private static final MSSQLServerContainer SQL_SERVER =
      new MSSQLServerContainer(
              DockerImageName.parse("mcr.microsoft.com/mssql/server:2022-CU27-ubuntu-22.04"))
          .acceptLicense();

  private static final GenericContainer<?> REDIS =
      new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine"))
          .withExposedPorts(REDIS_PORT);

  static {
    // 兩個容器同時啟動，縮短等待時間
    Startables.deepStart(SQL_SERVER, REDIS).join();
  }

  /** 把容器的連線位址加進設定，蓋過 application.properties 裡的環境變數佔位字串。 */
  @Override
  public void initialize(ConfigurableApplicationContext context) {
    TestPropertyValues.of(
            "spring.datasource.url=" + SQL_SERVER.getJdbcUrl(),
            "spring.datasource.username=" + SQL_SERVER.getUsername(),
            "spring.datasource.password=" + SQL_SERVER.getPassword(),
            "spring.data.redis.host=" + REDIS.getHost(),
            "spring.data.redis.port=" + REDIS.getMappedPort(REDIS_PORT))
        .applyTo(context.getEnvironment());
  }
}
