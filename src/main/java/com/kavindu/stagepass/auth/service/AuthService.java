package com.kavindu.stagepass.auth.service;

import com.kavindu.stagepass.auth.dto.AuthResponse;
import com.kavindu.stagepass.auth.dto.LoginRequest;
import com.kavindu.stagepass.auth.dto.RegisterRequest;
import com.kavindu.stagepass.auth.dto.UserResponse;
import com.kavindu.stagepass.common.exception.AuthenticationFailedException;
import com.kavindu.stagepass.common.exception.ConflictException;
import com.kavindu.stagepass.common.exception.ResourceNotFoundException;
import com.kavindu.stagepass.entity.Enums.AuthProvider;
import com.kavindu.stagepass.entity.Enums.UserRole;
import com.kavindu.stagepass.entity.User;
import com.kavindu.stagepass.user.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private static final String BAD_CREDENTIALS = "Incorrect email or password";

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final AccessTokenService accessTokens;
    private final RefreshTokenService refreshTokens;
    private final LoginAttemptLimiter limiter;

    /** Hash of a random string: lets "unknown email" take as long as "wrong password" (no timing leak). */
    private String dummyHash;

    @Transactional
    public AuthResponse register(RegisterRequest request, String userAgent) {
        String email = normalize(request.email());
        if (users.findByEmailIgnoreCase(email).isPresent()) {
            throw new ConflictException("An account with this email already exists. Try signing in.");
        }
        User user;
        try {
            user = users.saveAndFlush(User.builder()
                    .email(email)
                    .passwordHash(passwordEncoder.encode(request.password()))
                    .fullName(request.fullName().trim())
                    .phone(request.phone() == null || request.phone().isBlank() ? null : request.phone().replace(" ", ""))
                    .role(UserRole.CUSTOMER)                       // never taken from the request
                    .authProvider(AuthProvider.LOCAL)
                    .build());
        } catch (DataIntegrityViolationException e) {              // same email registered at the same moment
            throw new ConflictException("An account with this email already exists. Try signing in.");
        }
        log.info("New account {}", user.getId());
        return tokensFor(user, refreshTokens.startSession(user, userAgent));
    }

    @Transactional
    public AuthResponse login(LoginRequest request, String userAgent) {
        String email = normalize(request.email());
        limiter.checkAllowed(email);

        User user = users.findByEmailIgnoreCase(email).orElse(null);
        String hash = user != null && user.getPasswordHash() != null ? user.getPasswordHash() : dummyHash();
        boolean passwordOk = passwordEncoder.matches(request.password(), hash);   // always runs: same timing

        if (user == null || user.getPasswordHash() == null || !passwordOk || !user.isEnabled()) {
            limiter.recordFailure(email);
            throw new AuthenticationFailedException(BAD_CREDENTIALS);
        }
        limiter.reset(email);
        return tokensFor(user, refreshTokens.startSession(user, userAgent));
    }

    @Transactional(noRollbackFor = {AuthenticationFailedException.class, ConflictException.class})
    public AuthResponse refresh(String refreshToken, String userAgent) {
        RefreshTokenService.Rotated rotated = refreshTokens.rotate(refreshToken, userAgent);
        return tokensFor(rotated.user(), rotated.token());
    }

    @Transactional
    public void logout(String refreshToken) {
        refreshTokens.revoke(refreshToken);
    }

    @Transactional(readOnly = true)
    public UserResponse me(Long userId) {
        return users.findById(userId).map(UserResponse::of)
                .orElseThrow(() -> new ResourceNotFoundException("User", String.valueOf(userId)));
    }

    private AuthResponse tokensFor(User user, RefreshTokenService.Issued refresh) {
        AccessTokenService.IssuedToken access = accessTokens.issue(user);
        return new AuthResponse(access.value(), access.expiresAt(), refresh.raw(), refresh.expiresAt(), UserResponse.of(user));
    }

    private String dummyHash() {
        if (dummyHash == null) {
            dummyHash = passwordEncoder.encode("not-a-real-password-" + System.nanoTime());
        }
        return dummyHash;
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
