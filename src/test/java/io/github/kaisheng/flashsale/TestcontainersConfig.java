package io.github.kaisheng.flashsale;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.mssqlserver.MSSQLServerContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * 測試用的 SQL Server 與 Redis：由 Docker 啟動，測試不連任何外部機器，也不需要 DB_*、REDIS_* 環境變數。
 *
 * <p>用法：需要資料庫或 Redis 的 Spring 測試加上 {@code @Import(TestcontainersConfig.class)}。
 *
 * <p>兩個容器整個測試執行只啟動一次，所有測試類別共用（SQL Server 啟動要十幾秒，每個類別各起一次太慢）。測試結束後由 Testcontainers 的清理容器自動移除。
 *
 * <p>application.properties 的連線設定是 {@code ${DB_URL}}、{@code ${REDIS_PORT}}
 * 這類佔位字串，沒有環境變數時會綁定失敗（例如字串轉不成 port 的數字），所以這裡直接用容器的實際位址覆寫這幾個屬性。
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfig {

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

  /** 把容器的連線位址註冊成屬性，蓋過 application.properties 裡的環境變數佔位字串。 */
  @Bean
  DynamicPropertyRegistrar containerProperties() {
    return registry -> {
      registry.add("spring.datasource.url", SQL_SERVER::getJdbcUrl);
      registry.add("spring.datasource.username", SQL_SERVER::getUsername);
      registry.add("spring.datasource.password", SQL_SERVER::getPassword);
      registry.add("spring.data.redis.host", REDIS::getHost);
      registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(REDIS_PORT));
    };
  }
}
