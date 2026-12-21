package io.github.kaisheng.flashsale.api;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.IntFunction;

/**
 * 讓多個工作盡量在同一瞬間開始，並等全部做完。
 *
 * <p>做法：每個工作各開一條虛擬執行緒，先在起跑線（{@link CountDownLatch}）前等待；全部就位後一次放行。不用固定的 sleep
 * 等結果，而是逐一等每個工作的回傳值，所以不會因為機器慢而誤判。
 */
final class Concurrently {

  private Concurrently() {}

  /**
   * 同時執行 {@code count} 個工作，依序回傳每個工作的結果。
   *
   * @param count 工作數量
   * @param task 第幾個工作（從 0 開始）要做的事
   */
  static <T> List<T> run(int count, IntFunction<T> task) throws Exception {
    var ready = new CountDownLatch(count);
    var start = new CountDownLatch(1);
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var futures = new ArrayList<Future<T>>(count);
      for (int i = 0; i < count; i++) {
        var index = i;
        futures.add(
            executor.submit(() -> {
              ready.countDown();
              start.await();
              return task.apply(index);
            }));
      }
      // 全部的執行緒都到了起跑線才放行
      ready.await();
      start.countDown();
      var results = new ArrayList<T>(count);
      for (var future : futures) {
        results.add(future.get());
      }
      return results;
    }
  }
}
