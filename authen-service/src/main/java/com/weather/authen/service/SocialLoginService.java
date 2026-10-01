package com.weather.authen.service;

import com.weather.authen.dto.response.AuthResponse;
import com.weather.authen.dto.response.ProviderResponse;
import com.weather.authen.model.SocialProfile;

import java.util.List;

/**
 * Xử lý đăng nhập SSO qua Google (Gmail) và Microsoft (Outlook / Hotmail / Office 365).
 */
public interface SocialLoginService {

    /** Đăng nhập (tự tạo/liên kết tài khoản nếu cần) bằng hồ sơ từ nhà cung cấp SSO, trả về cặp token. */
    AuthResponse login(SocialProfile profile);

    /** Danh sách nhà cung cấp SSO (Google, Microsoft) kèm URL bắt đầu đăng nhập và trạng thái đã cấu hình client-id hay chưa. */
    List<ProviderResponse> providers();
}
