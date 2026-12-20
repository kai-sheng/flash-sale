package io.github.kaisheng.flashsale.common.web;

import java.util.List;

/**
 * 列表回應的共用格式（docs/api-response.md）：{@code { "value": [...], "nextLink": "..." }}。
 *
 * @param value 這一頁的資料
 * @param nextLink 下一頁的完整網址；最後一頁為 null，因設定了 null 欄位不輸出，JSON 裡不會出現這個欄位
 * @param <T> 每筆資料的型別
 */
public record PageResponse<T>(List<T> value, String nextLink) {}
