package com.kavindu.stagepass.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** currentPassword is required unless the account has no password yet (Google-only). */
public record ChangePasswordRequest(
        @Size(max = 72) String currentPassword,
        @NotBlank @Size(min = 8, max = 72, message = "must be 8 to 72 characters") String newPassword
) {
}
