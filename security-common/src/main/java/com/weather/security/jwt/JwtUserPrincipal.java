package com.weather.security.jwt;

import java.util.List;

/**
 * Thông tin người dùng được giải mã từ access token. userId là ObjectId hex của weather_auth_db.users.
 */
public record JwtUserPrincipal(String userId, String email, String fullName, List<String> roles) {
}
