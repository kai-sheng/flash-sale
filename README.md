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

第 1 段完成後補上。

## 不做的事

驗證碼與防機器人辨識、真實金流、座位圖選位、購物車、活動搜尋、前端頁面。
 