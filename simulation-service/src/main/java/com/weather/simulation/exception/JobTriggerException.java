package com.weather.simulation.exception;

import lombok.Getter;

/** Lỗi khi gọi endpoint chạy job nội bộ của service1 / service2 (POST /internal/jobs/{sourceCode}/run). */
@Getter
public class JobTriggerException extends RuntimeException {

    public enum Kind {
        /** Service sở hữu không có job cho nguồn này (404 job.source.unknown). */
        UNSUPPORTED,
        /** Service sở hữu từ chối token (401 / 403). */
        FORBIDDEN,
        /** Service sở hữu không chạy / lỗi / không có instance trên Eureka. */
        FAILED
    }

    private final Kind kind;

    public JobTriggerException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
    }
}
