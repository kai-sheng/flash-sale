package io.github.kaisheng.flashsale.common.web;

/** 失敗回應的 body：{@code { "error": { ... } }}，格式見 docs/api-response.md。 */
public record ApiErrorResponse(ErrorDetail error) {}
