package com.weather.simulation.constant;

/** Vai trò trong claim "roles" của JWT (Spring authority = ROLE_&lt;vai trò&gt;). */
public final class Roles {

    public static final String USER = "USER";
    public static final String RESEARCHER = "RESEARCHER";
    public static final String ADMIN = "ADMIN";

    private Roles() {
    }
}
