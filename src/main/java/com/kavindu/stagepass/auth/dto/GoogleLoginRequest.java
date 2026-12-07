package com.kavindu.stagepass.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** credential = the ID token from the Google Identity Services button. */
public record GoogleLoginRequest(@NotBlank @Size(max = 4096) String credential) {
}
