package com.kavindu.stagepass.user.controller;

import com.kavindu.stagepass.auth.AuthUser;
import com.kavindu.stagepass.auth.dto.AuthResponse;
import com.kavindu.stagepass.auth.service.AuthService;
import com.kavindu.stagepass.user.dto.ChangePasswordRequest;
import com.kavindu.stagepass.user.dto.ProfileResponse;
import com.kavindu.stagepass.user.dto.UpdateNotificationsRequest;
import com.kavindu.stagepass.user.dto.UpdateProfileRequest;
import com.kavindu.stagepass.user.service.ProfileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in user's own account. Every endpoint works on the user in the token - never an id from the URL. */
@RestController
@RequestMapping("/api/me")
@RequiredArgsConstructor
@Tag(name = "Profile", description = "Personal details, notifications, password and sessions")
public class ProfileController {

    private final ProfileService profileService;
    private final AuthService authService;

    @GetMapping
    @Operation(summary = "My profile")
    public ProfileResponse me(@AuthenticationPrincipal Jwt jwt) {
        return profileService.get(AuthUser.from(jwt).id());
    }

    @PatchMapping
    @Operation(summary = "Update name, phone and city")
    public ProfileResponse update(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody UpdateProfileRequest request) {
        return profileService.update(AuthUser.from(jwt).id(), request);
    }

    @PatchMapping("/notifications")
    @Operation(summary = "Turn email/SMS notifications on or off")
    public ProfileResponse notifications(@AuthenticationPrincipal Jwt jwt, @RequestBody UpdateNotificationsRequest request) {
        return profileService.updateNotifications(AuthUser.from(jwt).id(), request);
    }

    @PostMapping("/password")
    @Operation(summary = "Change (or set) the password. Ends all sessions and returns a new one for this device")
    public AuthResponse changePassword(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ChangePasswordRequest request,
                                       @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String userAgent) {
        Long userId = AuthUser.from(jwt).id();
        profileService.changePassword(userId, request);
        return authService.newSession(userId, userAgent);
    }

    @PostMapping("/sessions/revoke-all")
    @Operation(summary = "Sign out everywhere (all devices, including this one)")
    public ResponseEntity<Void> signOutEverywhere(@AuthenticationPrincipal Jwt jwt) {
        profileService.signOutEverywhere(AuthUser.from(jwt).id());
        return ResponseEntity.noContent().build();
    }
}
