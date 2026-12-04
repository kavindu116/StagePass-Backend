package com.kavindu.stagepass.auth.dto;

import com.kavindu.stagepass.entity.Enums.UserRole;
import com.kavindu.stagepass.entity.User;

public record UserResponse(Long id, String fullName, String email, String phone, UserRole role) {

    public static UserResponse of(User u) {
        return new UserResponse(u.getId(), u.getFullName(), u.getEmail(), u.getPhone(), u.getRole());
    }
}
