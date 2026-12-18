package io.github.kaisheng.flashsale.dto.activity;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/**
 * 修改活動的請求 body：整組取代可修改的欄位。
 *
 * <p>跟新增分開：代碼建立後不可修改，所以這裡沒有 {@code code}；用戶端就算多送也會被忽略。
 *
 * @param name 活動名稱，最多 100 字
 * @param organizerEmail 主辦人聯絡信箱
 * @param startsAt 開始時間，RFC 3339 格式
 * @param endsAt 結束時間，RFC 3339 格式
 * @param totalQuota 總名額，大於 0
 */
public record ActivityUpdateRequest(
    @NotBlank @Size(max = 100) String name,
    @NotBlank @Email @Size(max = 254) String organizerEmail,
    @NotNull Instant startsAt,
    @NotNull Instant endsAt,
    @NotNull @Positive Integer totalQuota) {}
