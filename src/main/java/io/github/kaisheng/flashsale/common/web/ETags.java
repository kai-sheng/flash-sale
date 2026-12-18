package io.github.kaisheng.flashsale.common.web;

import io.github.kaisheng.flashsale.common.error.ApiErrorCode;
import io.github.kaisheng.flashsale.common.error.BusinessException;
import java.util.regex.Pattern;

/**
 * 解析 {@code If-Match} 標頭。
 *
 * <p>本服務發出的 ETag 一律是雙引號包住的版本號，例如 {@code "3"}。其他格式（沒有雙引號、弱 ETag {@code W/"3"}、{@code *}、
 * 多個值）都不可能符合，依 HTTP 規範視為前提條件不成立，回 412。
 */
public final class ETags {

  private static final Pattern QUOTED_VERSION = Pattern.compile("^\"(\\d{1,18})\"$");

  /** 只提供靜態方法，不允許建立物件。 */
  private ETags() {}

  /**
   * 從 {@code If-Match} 標頭取出版本號。
   *
   * @param ifMatch 標頭的值，例如 {@code "3"}（含雙引號）
   * @return 版本號
   * @throws BusinessException 格式不符時，錯誤碼 {@code precondition_failed}
   */
  public static long parseIfMatch(String ifMatch) {
    var matcher = QUOTED_VERSION.matcher(ifMatch.trim());
    if (!matcher.matches()) {
      throw new BusinessException(ApiErrorCode.PRECONDITION_FAILED, "If-Match 格式不正確", "If-Match");
    }
    return Long.parseLong(matcher.group(1));
  }
}
