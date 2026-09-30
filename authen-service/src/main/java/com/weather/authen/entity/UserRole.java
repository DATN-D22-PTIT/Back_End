package com.weather.authen.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * Vai trò nhúng trong users.roles.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserRole {

    private Role role;

    private Instant assignedAt;

    /** userId của admin đã gán vai trò này; null nếu hệ thống tự gán khi đăng ký. */
    private String assignedBy;
}
