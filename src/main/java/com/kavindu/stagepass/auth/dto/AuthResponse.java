package com.kavindu.stagepass.auth.dto;

import java.time.Instant;

/**
 * Returned by register / login / refresh. The caller (the Next.js server) keeps both tokens in
 * HttpOnly cookies, so browser JavaScript never sees them.
 */
public record AuthResponse(
        String accessToken,
        Instant accessTokenExpiresAt,
        String refreshToken,
        Instant refreshTokenExpiresAt,
        UserResponse user
) {
}
