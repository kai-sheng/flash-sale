package io.github.kaisheng.flashsale.dto.activity;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/**
 * 新增活動的請求 body。
 *
 * <p>這裡的註解只檢查單一欄位；「結束時間要晚於開始時間」牽涉兩個欄位，在 Service 檢查。
 *
 * @param code 活動代碼：3 到 32 個大寫英文字母、數字或 {@code -}，建立後不可修改
 * @param name 活動名稱，最多 100 字
 * @param organizerEmail 主辦人聯絡信箱
 * @param startsAt 開始時間，RFC 3339 格式，例如 {@code 2026-12-24T02:00:00Z}
 * @param endsAt 結束時間，RFC 3339 格式
 * @param totalQuota 總名額，大於 0。用 {@code Integer} 而非 {@code int}：沒傳時才會是 null 而回 required，不會被當成 0
 */
public record ActivityCreateRequest(
    @NotBlank @Pattern(regexp = "^[A-Z0-9-]{3,32}$", message = "只能包含大寫英文字母、數字與 -，長度 3 到 32")
        String code,
    @NotBlank @Size(max = 100) String name,
    @NotBlank @Email @Size(max = 254) String organizerEmail,
    @NotNull Instant startsAt,
    @NotNull Instant endsAt,
    @NotNull @Positive Integer totalQuota) {}
