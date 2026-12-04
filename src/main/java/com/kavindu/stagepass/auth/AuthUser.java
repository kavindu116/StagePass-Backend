package com.kavindu.stagepass.auth;

import com.kavindu.stagepass.entity.Enums.UserRole;
import org.springframework.security.oauth2.jwt.Jwt;

/** The signed-in user, as proven by the access token. Passed explicitly into services (easy to test). */
public record AuthUser(Long id, String email, UserRole role) {

    public static AuthUser from(Jwt jwt) {
        return new AuthUser(Long.valueOf(jwt.getSubject()), jwt.getClaimAsString("email"),
                UserRole.valueOf(jwt.getClaimAsString("role")));
    }

    public boolean isStaff() {
        return role == UserRole.ORGANIZER || role == UserRole.ADMIN;
    }

    /** Owners see their own orders/tickets; organizers and admins can see any (support, refunds). */
    public boolean canAccessOrderOf(Long ownerId) {
        return isStaff() || id.equals(ownerId);
    }
}
