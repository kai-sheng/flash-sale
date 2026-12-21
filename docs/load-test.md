# 壓測

用 k6 對下單與查詢 API 施壓，量出單機的處理量與延遲，並確認尖峰下不超賣、不重複下單。

> 這份文件的結果欄位都是空的，等實際跑完再填。腳本不會、也不應該由任何人估計數字填入。

## 檔案

| 檔案 | 用途 |
| --- | --- |
| `load-test/docker-compose.yml` | 啟動壓測用的 SQL Server、Redis，並建立 `flash_sale` 資料庫 |
| `load-test/lib/common.js` | 三個情境共用：API 呼叫、結果分類、逐級加壓設定、結果摘要 |
| `load-test/scenario-a-spike.js` | 情境 A：搶購尖峰 |
| `load-test/scenario-b-sustained.js` | 情境 B：持續成交 |
| `load-test/scenario-c-read.js` | 情境 C：讀取基準 |
| `load-test/verify.sql` | 情境 A 跑完後到資料庫核對 |

壓測不在 CI 執行，只在本機手動跑。

## 三個情境

| 情境 | 做什麼 | 看什麼 |
| --- | --- | --- |
| A 搶購尖峰 | 名額 100 的活動，5,000 個不同使用者在短時間內各下一筆訂單（500 個虛擬使用者分著送） | 正確性：剛好 100 筆成功、4,900 筆 `sold_out`；尖峰下的延遲 |
| B 持續成交 | 名額 1,000,000 的活動，固定到達率逐級加壓：每秒 100、200、400、800 筆，各 30 秒，下單全部會成功 | 延遲從哪一級開始明顯變差。每筆下單都更新 `activity` 表的同一列，量的是「同一列被更新」的上限 |
| C 讀取基準 | 對 `GET /api/activities/{id}` 用跟 B 一樣的逐級到達率施壓 | 沒有寫入時的延遲，當作 B 的對照 |

共同規則：

- 每個請求都帶新的 `X-User-Id`（UUID）與新的 `Idempotency-Key`。GET 用不到這兩個標頭，照樣帶，讓三個情境的請求形狀一致。
- 腳本開頭（k6 的 `setup`）用 API 建立測試用的活動，不直接寫資料庫。活動代碼加上時間戳，重跑不會撞到。
- 建立活動的請求不算進結果。

每個情境跑完會印出、並寫一份 JSON 到 `load-test/results/`（不提交）：

| 項目 | 怎麼算 |
| --- | --- |
| 總請求數 | 情境本身送出的請求數（下單或查詢） |
| 各狀態碼與錯誤碼的筆數 | 依「狀態碼_錯誤碼」分組，例如 `201`、`409_sold_out`；錯誤碼取自 `X-Error-Code` 標頭 |
| 每秒處理量 | 總請求數 ÷（第一個請求送出到最後一個請求結束的秒數） |
| 延遲 p50、p95、p99、最大值 | 從 k6 送出請求到收完回應，單位毫秒。連線失敗的請求不算進延遲，筆數記在 `network_error` |
| 送不出去（B、C） | k6 的 `dropped_iterations`：虛擬使用者都在等回應，該送的請求送不出去。不是 0 時，那一級的實際到達率低於設定 |

B、C 會分成「全部」與每一級（`rate_100`、`rate_200`…）各列一組。

### 內建的正確性檢查

下列任何一條不成立，摘要最後一行會列出來，k6 的結束碼也不是 0：

- 所有情境：`500_internal_error`、`network_error`、未預期的回應（`other`）都要是 0 筆。
- A：`201` 剛好等於名額，`409_sold_out` 剛好等於「人數 − 名額」。
- B：`409_sold_out` 要是 0 筆。

### 可調整的參數

用 `k6 run -e 名稱=值` 傳入。

| 參數 | 用在 | 預設 |
| --- | --- | --- |
| `BASE_URL` | 全部 | `http://localhost:8080` |
| `RESULTS_DIR` | 全部 | `results`（相對於執行 k6 的目錄） |
| `QUOTA` | A、B | A：`100`；B：`1000000` |
| `USERS` | A | `5000` |
| `VUS` | A | `500` |
| `RATES` | B、C | `100,200,400,800` |
| `STAGE_SECONDS` | B、C | `30` |
| `MAX_VUS` | B、C | `1000`（每一級最多同時幾個虛擬使用者） |

## 怎麼執行

### 需要安裝

| 工具 | 用途 |
| --- | --- |
| Docker（含 Compose v2） | 跑 SQL Server 與 Redis |
| k6 | 壓測工具，例如 macOS 用 `brew install k6` |
| JDK 25 | 建置與執行應用程式 |

### 環境變數

| 變數 | 用途 |
| --- | --- |
| `MSSQL_SA_PASSWORD` | SQL Server `sa` 帳號的密碼，自己設定。SQL Server 要求至少 8 碼，且包含大寫、小寫、數字、符號其中三類 |
| `MSSQL_HOST_PORT` | 選填，預設 `1433`。SQL Server 容器對應到本機的連接埠 |
| `REDIS_HOST_PORT` | 選填，預設 `6379`。Redis 容器對應到本機的連接埠 |

應用程式需要的 `DB_*`、`REDIS_*` 在下面的步驟裡設定，值都指向本機的容器。

### 本機已經有 SQL Server 或 Redis 占用預設連接埠

本機已經裝了 SQL Server（占用 1433）或 Redis（占用 6379）時，`docker compose up` 會因為連接埠被占用而失敗。
改用其他沒被占用的連接埠，例如 11433、16379：

```bash
export MSSQL_HOST_PORT=11433
export REDIS_HOST_PORT=16379
```

這兩個變數要在執行 `docker compose` 的終端機設定（步驟 1、6 都要）。

應用程式連的是本機的連接埠，所以步驟 2 的 `DB_URL` 與 `REDIS_PORT` 要跟著改成同一個值，取代步驟 2 對應的那兩行：

```bash
export DB_URL='jdbc:sqlserver://localhost:11433;databaseName=flash_sale;encrypt=false'
export REDIS_HOST=localhost REDIS_PORT=16379
```

`verify.sql` 與查鎖等待的指令是在 SQL Server 容器裡面執行、連容器內部的 1433，不受影響，不用改。

### Windows 的注意事項

- 這份文件的指令都是 bash 語法（`export`、`\` 換行、單引號字串），Windows 請在 Git Bash 或 WSL 裡執行，不要用 PowerShell 或命令提示字元。
- 步驟 4 執行 `verify.sql` 時用了 `<` 把檔案內容送進容器，PowerShell 不支援這種寫法，一定要在 Git Bash 或 WSL 執行。

### 步驟

以下指令都在 repo 根目錄執行，除非另外註明。

**1. 啟動 SQL Server 與 Redis**

```bash
export MSSQL_SA_PASSWORD='<自己設定的密碼>'
docker compose -f load-test/docker-compose.yml up -d

# 等 sqlserver-init 顯示 Exited (0)，代表 flash_sale 資料庫已建立
docker compose -f load-test/docker-compose.yml ps -a
```

**2. 建置並啟動應用程式（另開一個終端機）**

```bash
./mvnw -DskipTests package

export DB_URL='jdbc:sqlserver://localhost:1433;databaseName=flash_sale;encrypt=false'
export DB_USERNAME=sa DB_PASSWORD="$MSSQL_SA_PASSWORD"
export REDIS_HOST=localhost REDIS_PORT=6379
# 每 30 秒印一行連線池狀態（Pool stats ... waiting=N），情境 B 的對照實驗要用
export LOGGING_LEVEL_COM_ZAXXER_HIKARI=DEBUG

java -jar target/flash-sale-service-0.0.1-SNAPSHOT.jar
```

資料表由 Flyway 在啟動時建立。

**3. 暖身（結果不記錄）**

應用程式剛啟動時，Java 還在把熱門的程式碼編譯成機器碼，前幾十秒比較慢。正式量測前先用低流量跑一輪：

```bash
cd load-test
mkdir -p results
k6 run -e RATES=50 -e STAGE_SECONDS=30 scenario-c-read.js
```

**4. 情境 A 與核對**

```bash
k6 run scenario-a-spike.js
```

結束時會印出 `activityId=...`，用它執行核對查詢（回到 repo 根目錄）：

```bash
docker compose -f load-test/docker-compose.yml exec -T sqlserver \
  bash -c '/opt/mssql-tools18/bin/sqlcmd -C -S localhost -U sa -P "$MSSQL_SA_PASSWORD" -d flash_sale -v ACTIVITY_ID=<activityId> -i /dev/stdin' \
  < load-test/verify.sql
```

預期：第一個結果是訂單數 100、不重複使用者數 100、剩餘名額 0、`OK`；第二、三個結果沒有任何一列。

**5. 情境 C 與 B**

```bash
cd load-test
k6 run scenario-c-read.js
k6 run scenario-b-sustained.js
```

B 跑的時候，同時留意應用程式的 log（連線池狀態）並在另一個終端機抓資料庫的鎖等待，見下方「對照實驗」。

**6. 結束**

```bash
docker compose -f load-test/docker-compose.yml down -v
```

## 對照實驗：瓶頸在連線池，還是在那一列

情境 B 的每一筆下單都要更新 `activity` 表的同一列。資料庫會在這一列上加鎖，直到交易提交才放開，所以同一個活動的下單只能一筆接一筆通過這段。
另一方面，應用程式最多同時拿著連線池大小那麼多條資料庫連線，其他請求要排隊等連線。

延遲變差時，可能是卡在其中一個，這個實驗用來分辨：

1. 用預設的連線池大小（HikariCP 預設 10）跑一次情境 B。
2. 停掉應用程式，`down -v` 再 `up -d` 讓資料庫從空的開始，用連線池 30 重新啟動應用程式，再跑一次情境 B。只改設定，不改程式：

   ```bash
   # 任選一種
   export SPRING_DATASOURCE_HIKARI_MAXIMUMPOOLSIZE=30
   java -jar target/flash-sale-service-0.0.1-SNAPSHOT.jar

   java -jar target/flash-sale-service-0.0.1-SNAPSHOT.jar --spring.datasource.hikari.maximum-pool-size=30
   ```

3. 兩次都在加壓到最後兩級時，記下兩個訊號：
   - **連線池**：應用程式 log 裡 `Pool stats (total=..., active=..., idle=..., waiting=...)` 的 `waiting`，代表在排隊等連線的請求數。
   - **資料庫的鎖**：另一個終端機反覆執行，看有多少請求被別的交易的鎖擋住（`LCK_M_` 開頭的等待類型）：

     ```bash
     docker compose -f load-test/docker-compose.yml exec -T sqlserver \
       bash -c '/opt/mssql-tools18/bin/sqlcmd -C -S localhost -U sa -P "$MSSQL_SA_PASSWORD" -d flash_sale -Q "SELECT wait_type, COUNT(*) AS waiting FROM sys.dm_exec_requests WHERE blocking_session_id <> 0 GROUP BY wait_type"'
     ```

判讀方式：

| 觀察 | 代表 |
| --- | --- |
| 連線池 10 時 `waiting` 長期大於 0；調到 30 後同一級的延遲明顯下降、處理量上升 | 瓶頸主要在連線池 |
| 調到 30 後延遲差不多或更差；被鎖擋住的請求數跟著連線數變多 | 瓶頸在那一列：多出來的連線只是多了在同一列前面排隊的人 |
| 兩者都沒有明顯訊號，但資料庫容器的 CPU 已經滿了 | 瓶頸在資料庫的運算資源（在模擬執行的 SQL Server 上特別可能，見「限制」） |

## 測試環境

每次跑都要記錄，換環境後的數字不能直接比較。

| 項目 | 值 | 說明 |
| --- | --- | --- |
| commit | | `git rev-parse --short HEAD` |
| CPU | | 型號與核心數 |
| 記憶體 | | |
| 作業系統 | | |
| Docker 可用的 CPU 與記憶體 | | Docker Desktop 的資源設定 |
| SQL Server 是否模擬執行 | | Apple Silicon 上執行 x86-64 映像時為「是」 |
| 應用程式實例數 | | |
| 資料庫連線池大小 | | 沒有另外設定時是 HikariCP 預設值 |
| Tomcat 執行緒數 | | 沒有另外設定時是 Spring Boot 預設值 |
| JDK 版本 | | `java -version` |
| k6 版本 | | `k6 version` |
| 壓測工具與應用程式是否在同一台機器 | | |

## 結果

### 情境 A：搶購尖峰

| 項目 | 值 |
| --- | --- |
| 總請求數 | |
| `201` | |
| `409_sold_out` | |
| 其他結果 | |
| 每秒處理量 | |
| 延遲 p50 / p95 / p99 / 最大值（ms） | |
| `verify.sql`：訂單數 / 不重複使用者數 / 剩餘名額 / 結果 | |

### 情境 B：持續成交

| 連線池 | 目標每秒 | 實際每秒處理量 | 總請求數 | `201` | 其他結果 | 送不出去 | p50（ms） | p95（ms） | p99（ms） | 最大值（ms） | 連線池 `waiting` | 被鎖擋住的請求數 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 預設 | 100 | | | | | | | | | | | |
| 預設 | 200 | | | | | | | | | | | |
| 預設 | 400 | | | | | | | | | | | |
| 預設 | 800 | | | | | | | | | | | |
| 30 | 100 | | | | | | | | | | | |
| 30 | 200 | | | | | | | | | | | |
| 30 | 400 | | | | | | | | | | | |
| 30 | 800 | | | | | | | | | | | |

### 情境 C：讀取基準

| 目標每秒 | 實際每秒處理量 | 總請求數 | `200` | 其他結果 | 送不出去 | p50（ms） | p95（ms） | p99（ms） | 最大值（ms） |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 100 | | | | | | | | | |
| 200 | | | | | | | | | |
| 400 | | | | | | | | | |
| 800 | | | | | | | | | |

## 結果怎麼解讀

（等有實際數字再寫。）

## 限制

這份結果只能用來比較「同一台機器、同一份設定」下的變化，**不能直接推算正式環境的容量**：

- **單機**：應用程式只有一個實例，資料庫、Redis 都在同一台機器的容器裡，沒有網路延遲，也沒有多實例之間的競爭。
- **壓測工具與應用程式搶同一台機器的資源**：k6、應用程式、SQL Server、Redis 共用 CPU 與記憶體。某一方吃滿 CPU 時，其他每一方都會變慢，量到的延遲包含這個干擾。
- **SQL Server 可能是模擬執行**：SQL Server 映像只有 x86-64 版本，在 Apple Silicon 上透過模擬執行，資料庫的運算會明顯比原生慢，瓶頸可能提早出現在資料庫的 CPU，而不是設計本身。
- **資料量小**：資料表從空的開始，索引都在記憶體裡；正式環境的資料量、硬碟與資料庫設定都不同。
- **到達率是固定的**：真實的搶購流量是瞬間湧入再快速消退，跟固定到達率的形狀不同。
- **每一級之間會重疊**：一級結束時還沒回來的請求最多再等 10 秒，這段時間跟下一級的開頭重疊。
- **只代表這個 commit**：之後加入 Redis 保留名額、非同步下單等設計後，數字會完全不同，要重跑。
