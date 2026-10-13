package com.weather.authen.constant;

/** Tên header HTTP không có sẵn trong org.springframework.http.HttpHeaders. */
public final class HttpHeaderNames {

    /** Chuỗi IP do proxy (api-gateway) gắn: "client, proxy1, ..."; IP đầu tiên là của client. */
    public static final String X_FORWARDED_FOR = "X-Forwarded-For";

    private HttpHeaderNames() {
    }
}
