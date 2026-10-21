package com.weather.hazelcast.constant;

/** Vai trò trong claim roles của access token (Spring authority = "ROLE_" + vai trò). */
public final class Roles {

    /** Quản trị viên: xem thống kê và xóa dữ liệu cache. */
    public static final String ADMIN = "ADMIN";

    private Roles() {
    }
}
