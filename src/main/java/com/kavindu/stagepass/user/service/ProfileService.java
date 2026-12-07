package com.kavindu.stagepass.user.service;

import com.kavindu.stagepass.auth.repository.RefreshTokenRepository;
import com.kavindu.stagepass.auth.service.LoginAttemptLimiter;
import com.kavindu.stagepass.common.exception.AuthenticationFailedException;
import com.kavindu.stagepass.common.exception.BusinessRuleException;
import com.kavindu.stagepass.common.exception.ResourceNotFoundException;
import com.kavindu.stagepass.entity.User;
import com.kavindu.stagepass.user.UserRepository;
import com.kavindu.stagepass.user.dto.ChangePasswordRequest;
import com.kavindu.stagepass.user.dto.ProfileResponse;
import com.kavindu.stagepass.user.dto.UpdateNotificationsRequest;
import com.kavindu.stagepass.user.dto.UpdateProfileRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProfileService {

    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final LoginAttemptLimiter limiter;

    @Transactional(readOnly = true)
    public ProfileResponse get(Long userId) {
        return ProfileResponse.of(load(userId));
    }

    @Transactional
    public ProfileResponse update(Long userId, UpdateProfileRequest request) {
        User user = load(userId);
        user.setFullName(request.fullName().trim());
        user.setPhone(blankToNull(request.phone() == null ? null : request.phone().replace(" ", "")));
        user.setCity(blankToNull(request.city()));
        return ProfileResponse.of(users.saveAndFlush(user));
    }

    @Transactional
    public ProfileResponse updateNotifications(Long userId, UpdateNotificationsRequest request) {
        User user = load(userId);
        if (request.booking() != null) user.setNotifyBooking(request.booking());
        if (request.onSale() != null) user.setNotifyOnSale(request.onSale());
        if (request.reminder() != null) user.setNotifyReminder(request.reminder());
        return ProfileResponse.of(users.saveAndFlush(user));
    }

    /**
     * Changes (or, for a Google-only account, sets) the password and ends every session of this user,
     * so a thief who had a refresh token is locked out. The caller starts a fresh session for this device.
     * The current-password check shares the login rate limit (it's also a password guess).
     */
    @Transactional(noRollbackFor = AuthenticationFailedException.class)
    public void changePassword(Long userId, ChangePasswordRequest request) {
        User user = load(userId);
        if (user.getPasswordHash() != null) {
            limiter.checkAllowed(user.getEmail());
            if (request.currentPassword() == null
                    || !passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
                limiter.recordFailure(user.getEmail());
                throw new BusinessRuleException("Your current password is incorrect");
            }
            if (passwordEncoder.matches(request.newPassword(), user.getPasswordHash())) {
                throw new BusinessRuleException("The new password must be different from the current one");
            }
        }
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        int ended = refreshTokens.revokeAllForUser(userId, Instant.now());
        log.info("User {} changed password - ended {} session(s)", userId, ended);
    }

    @Transactional
    public int signOutEverywhere(Long userId) {
        return refreshTokens.revokeAllForUser(userId, Instant.now());
    }

    private User load(Long userId) {
        return users.findById(userId).orElseThrow(() -> new ResourceNotFoundException("User", String.valueOf(userId)));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
