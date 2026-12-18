package io.github.kaisheng.flashsale.common.error;

import java.util.Set;

/**
 * 驗證失敗時，{@code details} 裡每一筆的代碼。外層的 {@code error.code} 一律是 {@code validation_failed}。
 *
 * <p>依驗證註解的簡單名稱（例如 {@code NotBlank}）分類，不認得的一律歸為 {@link #INVALID_VALUE}，所以自訂的驗證註解也有代碼可用。
 */
public enum ValidationDetailCode {
  REQUIRED("required", Set.of("NotNull", "NotBlank", "NotEmpty")),
  OUT_OF_RANGE(
      "out_of_range",
      Set.of(
          "Min",
          "Max",
          "DecimalMin",
          "DecimalMax",
          "Size",
          "Positive",
          "PositiveOrZero",
          "Negative",
          "NegativeOrZero")),
  INVALID_FORMAT("invalid_format", Set.of("Pattern", "Email")),
  INVALID_VALUE("invalid_value", Set.of());

  private final String code;
  private final Set<String> constraintNames;

  ValidationDetailCode(String code, Set<String> constraintNames) {
    this.code = code;
    this.constraintNames = constraintNames;
  }

  /** 由驗證註解的簡單名稱找出明細代碼；null、空字串或不認得的名稱回傳 {@link #INVALID_VALUE}。 */
  public static ValidationDetailCode fromConstraint(String constraintName) {
    // 不可變 Set 的 contains(null) 會丟 NullPointerException，所以先擋掉 null
    if (constraintName == null) {
      return INVALID_VALUE;
    }
    for (var detailCode : values()) {
      if (detailCode.constraintNames.contains(constraintName)) {
        return detailCode;
      }
    }
    return INVALID_VALUE;
  }

  public String code() {
    return code;
  }
}
