# flash-sale-service 開發規則

## 這個專案是什麼

限量搶購訂單服務：活動有固定名額，很多人同時下單，系統要保證不超賣、不重複下單，
而且每一筆訂單最後的狀態都正確。

這是我學 Spring Boot 的練習作品。我有十年 .NET 後端經驗，正在照一門線上課一章一章學
Spring Boot。你寫程式，我做 code review，目的是讓我透過讀你的程式學會每一章的觀念。
所以程式要小、要清楚、要只用到我當下學到的東西，比一次做完重要。

## 每次工作的規則

1. 每次只做我指定的那一個功能。不要順手做其他功能或重構。
2. 只使用我在指令中列出的「已學過」技術。還沒學到的一律不要用，即使它是更好的做法。
3. 在允許的範圍內，照你認為最好的方式寫：命名、分層、錯誤處理、測試都要是可以上正式
   環境的水準。
4. 每次改動控制在 150 行以內（不含測試）。超過就先停下來，告訴我你打算怎麼拆。
5. 先寫測試、再寫實作（TDD）。每個功能都要有單元測試。
6. 完成後在 PR 說明寫三段：
   - 這次用到了哪些觀念，各出現在哪個檔案
   - 你做的設計取捨，以及為什麼
   - 如果不受限制你會怎麼寫：會改用的技術、好在哪、代價是什麼
7. 所有命名、結構、設定都從零設計。不要使用任何公司內部的程式碼、命名、資料結構或設定。
8. Code style 採用 Google Java Style Guide，用工具自動格式化並在 CI 檢查，不自訂風格。

## 技術選型

| 項目 | 選擇 |
| --- | --- |
| 語言與框架 | Java、Spring Boot |
| JSON | Jackson（Spring Boot 預設） |
| 資料存取 | Spring Data JPA、HikariCP |
| 資料庫 | SQL Server |
| 登入與權限 | Spring Security、JWT（第 2 段才加入） |
| 快取與名額 | Redis（第 2 段才加入） |
| 訊息佇列 | RabbitMQ（第 3 段才加入） |
| CI | GitHub Actions |

Java 與 Spring Boot 的版本、熔斷用的函式庫尚未決定，需要時先問我。

## 設定與機密

- 資料庫連線字串、帳號、密碼一律從環境變數讀取。
- 不要把任何密碼、金鑰、內部 IP 寫進程式或提交到版本庫。
- repo 裡只放範例設定檔，值用佔位字串。

## 實作分段

| 段 | 範圍 |
| --- | --- |
| 1 | 活動與名額查詢、同步下單、取消；分層、交易、測試；Correlation ID 與健康檢查；Docker、GitHub Actions |
| 2 | JWT 登入與權限、Redis 保留名額、冪等、每人限購、限流、本機快取 |
| 3 | 等候室、非同步下單、模擬付款服務（逾時、重試、熔斷）、逾時釋放、Outbox、RabbitMQ、事件消費者 |
| 4 | 對帳、Kubernetes 多實例、指標與追蹤、壓測 |

目前進行到哪一段、哪一章，以我每次的指令為準。不要提前做後面的段落。

## Correlation ID

- 標頭名稱：`X-Correlation-Id`。
- 請求進來時讀標頭，沒有就產生；回應時放回標頭。
- 放進 MDC，讓每一行 log 自動帶上。
- 換執行緒時（執行緒池、`@Async`、排程、訊息消費者）要自己傳遞，MDC 不會自動跟過去。

## 套件結構

根套件是 `io.github.kaisheng.flashsale`，所有類別都放在它底下。Spring 只從
`FlashSaleApplication` 所在的套件往下做元件掃描，放在外面的類別不會被註冊。

```
io.github.kaisheng.flashsale
├── common
│   ├── error        錯誤碼與業務例外
│   ├── web          Correlation ID 等 web 共用元件
│   └── config       共用設定
├── controller       接請求與回應，不寫業務邏輯
├── service          業務邏輯的介面
│   └── impl         介面的實作，也是交易邊界
├── repository       資料存取
├── dto
│   └── {資源}       請求與回應的資料形狀，例如 dto.activity、dto.order
└── entity           對應資料表的類別
```

- 套件名小寫、單數。
- 類別以資源名開頭，例如 `OrderController`、`OrderService`、`OrderServiceImpl`。
- 一個類別一個檔案。
- 不建立空套件，等到有類別要放時才建。

## 錯誤處理

- 回應格式（成功、失敗、標頭）以 [`docs/api-response.md`](docs/api-response.md) 為準。
- 業務錯誤一律丟 `BusinessException(ApiErrorCode, ...)`，由 `GlobalExceptionHandler` 統一轉成失敗回應。
- Controller 不自行 try/catch 包裝錯誤回應。
- 新增錯誤碼時，同步更新 `docs/api-response.md` 的錯誤代碼表。
