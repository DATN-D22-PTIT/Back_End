package com.weather.authen.entity;

import java.util.Arrays;
import java.util.Optional;

/**
 * Nhà cung cấp định danh bên ngoài. registrationId khớp với
 * spring.security.oauth2.client.registration.{registrationId}.
 */
public enum AuthProvider {
    GOOGLE("google"),
    MICROSOFT("microsoft");

    private final String registrationId;

    AuthProvider(String registrationId) {
        this.registrationId = registrationId;
    }

    public String getRegistrationId() {
        return registrationId;
    }

    public static Optional<AuthProvider> fromRegistrationId(String registrationId) {
        return Arrays.stream(values())
                .filter(p -> p.registrationId.equalsIgnoreCase(registrationId))
                .findFirst();
    }
}
