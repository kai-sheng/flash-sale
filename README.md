# flash-sale-service

限量搶購訂單服務：活動有固定名額，很多人同時下單，系統要保證不超賣、不重複下單，
而且每一筆訂單最後的狀態都正確。

功能很少，難的是把流量一層一層擋下來，只讓搶得到名額的請求走到資料庫。

> 狀態：開發中，目前在第 1 段。下方的架構是完整設計，尚未全部實作。

## 架構

```mermaid
flowchart TB
    client[用戶端與壓測]
    pay[付款服務（模擬）]
 
    subgraph svc[flash-sale-service（多實例）]
        direction TB
        rl[限流]
        wr[等候室]
        api[下單 API]
        hold[名額保留]
        worker[下單工作者]
        jobs[背景工作]
        obs[可觀測性：Correlation ID、指標、追蹤]
    end
 
    redis[(Redis)]
    db[(SQL Server)]
    mq[[RabbitMQ]]
    consumer[事件消費者]
 
    client --> svc
    svc --> pay
    svc --> redis
    svc --> db
    svc --> mq
    mq --> consumer
```

| 元件 | 負責什麼 | 實作段 |
| --- | --- | --- |
| 限流 | 每人、每 IP、全站的頻率上限 | 2 |
| 等候室 | 發排隊號碼，輪到才放行 | 3 |
| 下單 API | JWT 驗證、冪等鍵、本機快取 | 1、2 |
| 名額保留 | 保留、確認、逾時釋放 | 2、3 |
| 下單工作者 | 從佇列取單，寫訂單與 Outbox | 3 |
| 背景工作 | 事件發布、逾時釋放、對帳 | 3、4 |
| 可觀測性 | Correlation ID、指標、追蹤 | 1 起 |

## 下單流程

```mermaid
flowchart TB
    a[收到下單請求<br/>檢查冪等鍵] --> b[Redis 保留名額]
    b -- 名額不足 --> x[回覆已額滿]
    b --> c[寫入訂單與 Outbox<br/>同一個資料庫交易]
    c -- 交易失敗 --> y[補回 Redis 名額<br/>回覆下單失敗]
    c --> d[回覆下單成功]
    d --> e[背景工作發布訂單事件]
```

要處理的失敗情況：

- Redis 扣減成功、資料庫交易失敗：把名額補回 Redis；補回也失敗時由對帳修正。
- 下單成功但一直沒付款：背景工作逾時取消訂單並釋放名額。
- 事件發布失敗或重複發布：Outbox 重試，消費者用事件編號去重，多次失敗進死信佇列。

## 實作分段

| 段 | 範圍 | 完成標準 |
| --- | --- | --- |
| 1 | 活動與名額查詢、同步下單、取消；分層、交易、TDD；Correlation ID 與健康檢查；Docker、GitHub Actions | 能下單與取消，資料寫進 SQL Server，每個功能有測試，每行 log 帶 Correlation ID |
| 2 | JWT 登入與權限、Redis 保留名額、冪等、每人限購、限流、本機快取 | 100 人同時搶 10 個名額，剛好成立 10 筆；同一請求送兩次只成立一筆 |
| 3 | 等候室、非同步下單、模擬付款服務、逾時釋放、Outbox、RabbitMQ、事件消費者 | 下單立刻回覆處理中，再查得到結果；不付款會自動釋放名額 |
| 4 | 對帳、Kubernetes 多實例、指標與追蹤、壓測 | 兩個實例同時執行結果仍正確；有壓測數字 |

## 技術

Java、Spring Boot、Spring Data JPA、SQL Server。
之後各段會加入 Spring Security、Redis、RabbitMQ、Docker、Kubernetes。

## 如何執行

需要 JDK 25（專案內附 Maven Wrapper，不需另外安裝 Maven）。

### 環境變數

| 變數 | 必填 | 範例（佔位值） |
| --- | --- | --- |
| `DB_URL` | 是 | `jdbc:sqlserver://localhost:1433;databaseName=flash_sale;encrypt=false` |
| `DB_USERNAME` | 是 | `<db-user>` |
| `DB_PASSWORD` | 是 | `<db-password>` |
| `REDIS_HOST` | 是 | `localhost` |
| `REDIS_PORT` | 是 | `6379` |
| `REDIS_USERNAME` | 否，預設為空 | `<redis-user>` |
| `REDIS_PASSWORD` | 否，預設為空 | `<redis-password>` |

資料庫要先建好；資料表由 Flyway 在啟動時建立。

### 本機啟動

```bash
export DB_URL='jdbc:sqlserver://localhost:1433;databaseName=flash_sale;encrypt=false'
export DB_USERNAME='<db-user>' DB_PASSWORD='<db-password>'
export REDIS_HOST=localhost REDIS_PORT=6379
./mvnw spring-boot:run
```

```bash
# 新增活動（POST 一律要帶 Idempotency-Key）
curl -i -X POST http://localhost:8080/api/activities \
  -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-activity-1' \
  -d '{"code":"XMAS-2026","name":"聖誕節限量搶購","organizerEmail":"event@example.com","startsAt":"2026-12-24T02:00:00Z","endsAt":"2026-12-24T04:00:00Z","totalQuota":100}'

# 下單（X-User-Id 是暫時做法，之後由登入取代）
curl -i -X POST http://localhost:8080/api/activities/<activityId>/orders \
  -H 'Idempotency-Key: demo-order-1' -H 'X-User-Id: 7d0b1c2e-4f5a-4b6c-8d7e-9f0a1b2c3d4e'
```

API 的回應格式與錯誤代碼見 [`docs/api-response.md`](docs/api-response.md)。

### 測試

```bash
./mvnw verify
```

- 需要 Docker，**不需要**任何 `DB_*`、`REDIS_*` 環境變數：SQL Server 與 Redis 由 Testcontainers 在測試時啟動。
- 第一次執行要下載映像檔，比較久。SQL Server 映像只有 x86-64 版本，在 Apple Silicon 上要靠 Docker 的模擬執行。
- `verify` 也會執行格式檢查（Spotless）；排版不符時先跑 `./mvnw spotless:apply`。

## 不做的事

驗證碼與防機器人辨識、真實金流、座位圖選位、購物車、活動搜尋、前端頁面。
 