package com.kavindu.stagepass.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Email is not here on purpose: changing it needs a verification step (not built yet). */
public record UpdateProfileRequest(
        @NotBlank @Size(max = 120) String fullName,
        @Pattern(regexp = "^$|^\\+?[0-9 ]{9,15}$", message = "must be a phone number") String phone,
        @Size(max = 60) String city
) {
}
