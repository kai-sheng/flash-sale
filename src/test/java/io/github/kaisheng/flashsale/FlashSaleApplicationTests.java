package io.github.kaisheng.flashsale;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;

/** 確認整個 Spring 應用程式能啟動：設定或元件組裝出錯時，這個測試會先失敗。資料庫與 Redis 用測試容器。 */
@SpringBootTest
@ContextConfiguration(initializers = TestcontainersInitializer.class)
class FlashSaleApplicationTests {

  @Test
  void contextLoads() {}
}
