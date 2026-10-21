package com.weather.service2.constant;

/** Vai trò trong claim roles của access token (Spring authority = "ROLE_" + vai trò). */
public final class Roles {

    /** Quản trị viên: chạy job đồng bộ nội bộ (/internal/jobs/**). */
    public static final String ADMIN = "ADMIN";

    private Roles() {
    }
}
