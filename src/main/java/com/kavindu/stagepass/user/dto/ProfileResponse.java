package com.kavindu.stagepass.user.dto;

import com.kavindu.stagepass.entity.Enums.AuthProvider;
import com.kavindu.stagepass.entity.Enums.UserRole;
import com.kavindu.stagepass.entity.User;

import java.time.Instant;

/** Everything the profile page shows. Never contains the password hash. */
public record ProfileResponse(
        Long id,
        String fullName,
        String email,
        String phone,
        String city,
        UserRole role,
        AuthProvider authProvider,
        boolean hasPassword,          // false for Google-only accounts -> "Set a password"
        boolean googleLinked,
        boolean emailVerified,
        Notifications notifications,
        Instant memberSince
) {
    public record Notifications(boolean booking, boolean onSale, boolean reminder) {
    }

    public static ProfileResponse of(User u) {
        return new ProfileResponse(u.getId(), u.getFullName(), u.getEmail(), u.getPhone(), u.getCity(), u.getRole(),
                u.getAuthProvider(), u.getPasswordHash() != null, u.getProviderId() != null, u.isEmailVerified(),
                new Notifications(u.isNotifyBooking(), u.isNotifyOnSale(), u.isNotifyReminder()), u.getCreatedAt());
    }
}
