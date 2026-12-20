# API 回應規格

所有 HTTP API 的回應都遵守這份規格。

## 實作狀態

| 項目 | 狀態 |
| --- | --- |
| 失敗回應格式 | 已實作 |
| `X-Correlation-Id` 標頭 | 已實作 |
| `X-Error-Code` 標頭 | 已實作 |
| 列表格式（`value`、`nextLink`） | 已實作 |
| 202 非同步回應、`Operation-Location` | 等非同步下單（第 3 段）時實作 |
| `Location` 標頭 | 已實作 |
| `Retry-After` 標頭 | 等 202 輪詢、限流（429）、服務不可用（503）出現時實作 |

## 回應標頭

| 標頭 | 何時出現 | 值 |
| --- | --- | --- |
| `X-Correlation-Id` | 每個回應 | 追蹤 ID。請求有帶且格式合法就沿用，否則由服務產生 |
| `X-Error-Code` | 失敗時 | 等於 body 的 `error.code` |
| `Content-Type: application/json` | 有 body 時 | |
| `Location` | 201 | 新資源的網址 |
| `Idempotent-Replayed` | 冪等重送、回傳第一次的回應時 | `true` |
| `ETag` | 查詢、新增、修改單筆資源成功時 | 資源目前的版本號，含雙引號，例如 `"3"` |
| `Operation-Location` | 202 | 查詢處理狀態的網址 |
| `Retry-After` | 202 輪詢中、429、503 | 建議幾秒後再試 |

`X-Correlation-Id` 的合法格式：長度 1–64，只含英數字與 `-`、`_`、`.`。不合法時直接重新產生，不回錯誤。

## 請求標頭

| 標頭 | 何時需要 | 值 |
| --- | --- | --- |
| `Idempotency-Key` | `/api/` 底下的 POST 必填 | 用戶端產生的唯一值，長度 1–64，只含英數字與 `-`、`_`、`.`。同一個鍵 24 小時內重送，回傳第一次的回應，不會重複處理。第一次失敗（非 2xx）時不保存，可用同一個鍵重試 |
| `If-Match` | 修改、刪除單筆資源時必填 | 上次取得的 `ETag`，原樣送回。沒帶回 400，格式不正確或版本不符回 412 |
| `X-User-Id` | 下單時必填 | 下單者的 id（UUID）。沒帶回 400 `required`，不是 UUID 回 400 `invalid_format`，`target` 都是 `X-User-Id`。**暫時做法**：目前沒有登入機制，任何人都能冒用別人的 id；之後由身分驗證取代，這個標頭會移除 |

## 成功

| 狀態碼 | body |
| --- | --- |
| 200 / 201 單筆 | 直接回資源本身，不包外層 |
| 200 列表 | `{ "value": [...], "nextLink": "..." }`，最後一頁不輸出 `nextLink` |
| 202 | `{ "id": "...", "status": "..." }` |
| 204 | 無 body |

202 的 `status` 只會是：`NotStarted`、`Running`、`Succeeded`、`Failed`、`Canceled`。

## 失敗

```json
{
  "error": {
    "code": "validation_failed",
    "message": "驗證失敗",
    "target": "order",
    "details": [
      { "code": "required", "message": "不得空白", "target": "name" }
    ]
  }
}
```

| 欄位 | 必有 | 說明 |
| --- | --- | --- |
| `code` | 是 | 錯誤代碼，小寫底線，給程式判斷用 |
| `message` | 是 | 給人看的說明 |
| `target` | 否 | 出錯的對象，例如欄位名稱或資源名稱 |
| `details` | 否 | 多個錯誤時的明細，每筆同樣是 `code`、`message`、`target` |

### 錯誤代碼

| code | HTTP 狀態 | 何時發生 |
| --- | --- | --- |
| `validation_failed` | 400 | body 或參數驗證失敗、body 無法解析、參數型別錯誤、缺少必要參數或標頭、`Idempotency-Key` 缺少或格式不正確、`X-User-Id` 缺少或不是 UUID |
| `invalid_request` | 框架給的 4xx（不固定） | 框架判定為用戶端錯誤，但不屬於這張表的其他任何一種。狀態碼沿用框架的判斷，例如 410、413 |
| `not_found` | 404 | 路徑不存在 |
| `activity_not_found` | 404 | 活動不存在 |
| `order_not_found` | 404 | 訂單不存在 |
| `method_not_allowed` | 405 | 路徑存在，但不支援這個 HTTP 方法 |
| `not_acceptable` | 406 | `Accept` 指定的格式無法產生。錯誤回應本身仍以 JSON 輸出 |
| `activity_code_duplicated` | 409 | 新增活動時，活動代碼已存在 |
| `idempotency_request_in_progress` | 409 | 相同 `Idempotency-Key` 的第一個請求還在處理中 |
| `activity_has_orders` | 409 | 刪除活動時，活動已經有訂單 |
| `activity_not_open` | 409 | 活動尚未開始或已結束 |
| `sold_out` | 409 | 名額已滿 |
| `order_already_exists` | 409 | 同一個人在同一個活動已經下過單 |
| `total_quota_below_sold` | 409 | 修改活動時，新的總名額小於已售出的數量 |
| `order_state_invalid` | 409 | 訂單狀態不允許此操作 |
| `precondition_failed` | 412 | `If-Match` 格式不正確，或版本號跟資料庫目前的不同（資料已被其他人修改）。用戶端應重新取得最新資料 |
| `idempotency_key_reused` | 422 | 同一個 `Idempotency-Key` 被用在內容不同的請求 |
| `unsupported_media_type` | 415 | 請求的 `Content-Type` 不支援 |
| `internal_error` | 500 | 未預期的錯誤 |

用戶端造成的錯誤一律回 4xx，不會回 500。只有未預期的錯誤（包含資料庫、第三方服務的錯誤）才回 `internal_error`。

### 驗證明細代碼

驗證失敗時，每個出錯的欄位或參數各一筆 `details`，`target` 是欄位、參數或標頭的名稱。外層的 `error.code` 一律是 `validation_failed`，每筆明細的 `code` 是下面四個之一：

| code | 何時發生 |
| --- | --- |
| `required` | 必填卻沒有值：`@NotNull`、`@NotBlank`、`@NotEmpty`，或缺少必要參數、必要標頭 |
| `out_of_range` | 超出範圍或長度：`@Min`、`@Max`、`@DecimalMin`、`@DecimalMax`、`@Size`、`@Positive`、`@PositiveOrZero`、`@Negative`、`@NegativeOrZero` |
| `invalid_format` | 格式不對：`@Pattern`、`@Email`，或參數型別錯誤（例如數字欄位傳入文字） |
| `invalid_value` | 其他驗證規則，包含自訂的驗證註解 |

## 通用規則

- 欄位名稱用 camelCase。
- 時間用 RFC 3339 格式，時區一律 UTC，例如 `2026-12-18T02:14:52Z`。
- 值為 null 的欄位不輸出。
- `message` 一律是繁體中文，不受伺服器語系或請求的 `Accept-Language` 影響。
- 追蹤 ID 只放在 `X-Correlation-Id` 標頭，不放進 body。
- 500 一律只回 `internal_error` 和固定訊息。例外內容與堆疊只寫進 log，不回給用戶端。
