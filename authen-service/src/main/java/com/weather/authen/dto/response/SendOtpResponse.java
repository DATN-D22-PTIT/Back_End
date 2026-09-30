package com.weather.authen.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * devOtp chỉ có giá trị khi app.sms.provider=console và app.sms.expose-otp-in-response=true.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SendOtpResponse(
        String phone,
        long expiresIn,
        long resendAfter,
        boolean registered,
        String devOtp
) {
}
