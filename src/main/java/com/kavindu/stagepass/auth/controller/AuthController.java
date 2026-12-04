package com.kavindu.stagepass.auth.controller;

import com.kavindu.stagepass.auth.AuthUser;
import com.kavindu.stagepass.auth.dto.AuthResponse;
import com.kavindu.stagepass.auth.dto.LoginRequest;
import com.kavindu.stagepass.auth.dto.RefreshRequest;
import com.kavindu.stagepass.auth.dto.RegisterRequest;
import com.kavindu.stagepass.auth.dto.UserResponse;
import com.kavindu.stagepass.auth.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
@Tag(name = "Auth", description = "Register, sign in, refresh and sign out (JWT access + rotating refresh tokens)")
public class AuthController {

    private final AuthService authService;

    @PostMapping("/auth/register")
    @Operation(summary = "Create a customer account and sign in")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest request,
                                                 @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String userAgent) {
        return ResponseEntity.status(HttpStatus.CREATED).body(authService.register(request, userAgent));
    }

    @PostMapping("/auth/login")
    @Operation(summary = "Sign in with email + password (429 after too many failures)")
    public AuthResponse login(@Valid @RequestBody LoginRequest request,
                              @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String userAgent) {
        return authService.login(request, userAgent);
    }

    @PostMapping("/auth/refresh")
    @Operation(summary = "Swap a refresh token for a new access + refresh token (the old one stops working)")
    public AuthResponse refresh(@Valid @RequestBody RefreshRequest request,
                                @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String userAgent) {
        return authService.refresh(request.refreshToken(), userAgent);
    }

    @PostMapping("/auth/logout")
    @Operation(summary = "Sign out: revokes the refresh token (and the rest of its sign-in session)")
    public ResponseEntity<Void> logout(@Valid @RequestBody RefreshRequest request) {
        authService.logout(request.refreshToken());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    @Operation(summary = "The signed-in user")
    public UserResponse me(@AuthenticationPrincipal Jwt jwt) {
        return authService.me(AuthUser.from(jwt).id());
    }
}
