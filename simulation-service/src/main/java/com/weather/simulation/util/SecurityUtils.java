package com.weather.simulation.util;

import com.weather.security.jwt.JwtUserPrincipal;
import com.weather.simulation.constant.Roles;

import java.util.Objects;

/** Kiểm tra vai trò / quyền sở hữu từ principal JWT. */
public final class SecurityUtils {

    private SecurityUtils() {
    }

    public static boolean isAdmin(JwtUserPrincipal user) {
        return user != null && user.roles() != null && user.roles().contains(Roles.ADMIN);
    }

    /** true nếu {@code user} là chủ sở hữu ({@code ownerId}) hoặc ADMIN. */
    public static boolean canAccess(JwtUserPrincipal user, String ownerId) {
        return user != null && (isAdmin(user) || Objects.equals(user.userId(), ownerId));
    }
}
