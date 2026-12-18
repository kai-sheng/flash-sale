package io.github.kaisheng.flashsale.common.web;

import java.util.List;

/**
 * 失敗回應中的一筆錯誤，同時用於最外層的 {@code error} 與 {@code details} 裡的每一筆。
 *
 * <p>{@code details} 裡的每一筆只會有 code、message、target；{@code target}、{@code details} 為 null 時不輸出。
 */
public record ErrorDetail(String code, String message, String target, List<ErrorDetail> details) {

  public ErrorDetail(String code, String message, String target) {
    this(code, message, target, null);
  }
}
