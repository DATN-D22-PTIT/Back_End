package com.weather.service1.constant;

/** Vai trò trong claim roles của access token (Spring authority = "ROLE_" + vai trò). */
public final class Roles {

    /** Quản trị viên: gửi thông báo hệ thống, chạy job đồng bộ nội bộ. */
    public static final String ADMIN = "ADMIN";

    private Roles() {
    }
}
