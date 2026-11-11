package com.weather.service1.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.commons.i18n.Messages;
import com.weather.service1.constant.ApiPaths;
import com.weather.service1.dto.request.BroadcastRequest;
import com.weather.service1.dto.request.DeviceRequest;
import com.weather.service1.dto.request.NotificationSettingsRequest;
import com.weather.service1.dto.response.BroadcastListResponse;
import com.weather.service1.dto.response.BroadcastResponse;
import com.weather.service1.dto.response.DeviceResponse;
import com.weather.service1.dto.response.NotificationItemResponse;
import com.weather.service1.dto.response.NotificationListResponse;
import com.weather.service1.dto.response.NotificationSettingsResponse;
import com.weather.service1.dto.response.ReadAllResponse;
import com.weather.service1.dto.response.UnreadCountResponse;
import com.weather.service1.service.DeviceService;
import com.weather.service1.service.NotificationBroadcastService;
import com.weather.service1.service.NotificationService;
import com.weather.service1.service.NotificationSettingsService;
import com.weather.service1.util.CurrentUserUtils;
import com.weather.security.jwt.JwtUserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Thông báo của người dùng đăng nhập. /api/v1/notifications/** KHÔNG public ở gateway (bắt buộc access token); service tự
 * giải mã token (config/SecurityConfig): thiếu / sai token -> 401 error.unauthorized, hết hạn -> 403 auth.token.expired,
 * broadcast(s) không phải ADMIN -> 403 error.forbidden.
 */
@RestController
@RequestMapping(ApiPaths.NOTIFICATIONS)
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;
    private final NotificationSettingsService settingsService;
    private final NotificationBroadcastService broadcastService;
    private final DeviceService deviceService;
    private final Messages messages;

    /** Trang thông báo: status=all|unread, type (loại thông báo), page (từ 0), size. */
    @GetMapping
    public ApiResponse<NotificationListResponse> list(@RequestParam(required = false) String status,
                                                      @RequestParam(required = false) String type,
                                                      @RequestParam(required = false) Integer page,
                                                      @RequestParam(required = false) Integer size,
                                                      @AuthenticationPrincipal JwtUserPrincipal user) {
        return ApiResponse.ok(notificationService.list(CurrentUserUtils.userId(user), status, type, page, size));
    }

    @GetMapping(ApiPaths.NOTIFICATIONS_UNREAD_COUNT)
    public ApiResponse<UnreadCountResponse> unreadCount(@AuthenticationPrincipal JwtUserPrincipal user) {
        return ApiResponse.ok(notificationService.unreadCount(CurrentUserUtils.userId(user)));
    }

    /** Đánh dấu đã đọc một thông báo (id = id sự kiện trong danh sách). */
    @PostMapping(ApiPaths.NOTIFICATIONS_READ)
    public ApiResponse<NotificationItemResponse> markRead(@PathVariable String id,
                                                          @AuthenticationPrincipal JwtUserPrincipal user) {
        return ApiResponse.ok(notificationService.markRead(CurrentUserUtils.userId(user), id));
    }

    @PostMapping(ApiPaths.NOTIFICATIONS_READ_ALL)
    public ApiResponse<ReadAllResponse> markAllRead(@AuthenticationPrincipal JwtUserPrincipal user) {
        return ApiResponse.ok(notificationService.markAllRead(CurrentUserUtils.userId(user)));
    }

    /** Ẩn một thông báo khỏi danh sách của người dùng. */
    @DeleteMapping(ApiPaths.NOTIFICATIONS_ITEM)
    public ApiResponse<Void> delete(@PathVariable String id,
                                    @AuthenticationPrincipal JwtUserPrincipal user) {
        notificationService.delete(CurrentUserUtils.userId(user), id);
        return ApiResponse.ok("notification.deleted", messages.get("notification.deleted"), null);
    }

    @GetMapping(ApiPaths.NOTIFICATIONS_SETTINGS)
    public ApiResponse<NotificationSettingsResponse> settings(
            @AuthenticationPrincipal JwtUserPrincipal user) {
        return ApiResponse.ok(settingsService.get(CurrentUserUtils.userId(user)));
    }

    @PutMapping(ApiPaths.NOTIFICATIONS_SETTINGS)
    public ApiResponse<NotificationSettingsResponse> saveSettings(
            @Valid @RequestBody NotificationSettingsRequest request,
            @AuthenticationPrincipal JwtUserPrincipal user) {
        return ApiResponse.ok(settingsService.save(CurrentUserUtils.userId(user), request));
    }

    /** Đăng ký / làm mới thiết bị nhận thông báo đẩy (app gọi sau khi đăng nhập và mỗi lần mở). */
    @PostMapping(ApiPaths.NOTIFICATIONS_DEVICES)
    public ApiResponse<DeviceResponse> registerDevice(@Valid @RequestBody DeviceRequest request,
                                                      @AuthenticationPrincipal JwtUserPrincipal user) {
        return ApiResponse.ok(deviceService.register(CurrentUserUtils.userId(user), request));
    }

    /** Bỏ thiết bị (app gọi trước khi đăng xuất); không có cũng trả thành công. */
    @DeleteMapping(ApiPaths.NOTIFICATIONS_DEVICE)
    public ApiResponse<Void> unregisterDevice(@PathVariable String token,
                                              @AuthenticationPrincipal JwtUserPrincipal user) {
        deviceService.unregister(CurrentUserUtils.userId(user), token);
        return ApiResponse.ok("notification.device.unregistered", messages.get("notification.device.unregistered"), null);
    }

    /** Gửi thông báo hệ thống tới mọi người dùng (chỉ ADMIN). */
    @PostMapping(ApiPaths.NOTIFICATIONS_BROADCAST)
    public ApiResponse<BroadcastResponse> broadcast(@Valid @RequestBody BroadcastRequest request,
                                                    @AuthenticationPrincipal JwtUserPrincipal user) {
        return ApiResponse.ok("notification.broadcast.sent", messages.get("notification.broadcast.sent"),
                broadcastService.send(CurrentUserUtils.userId(user), CurrentUserUtils.roles(user), request));
    }

    /** Thông báo hệ thống đã gửi (chỉ ADMIN). */
    @GetMapping(ApiPaths.NOTIFICATIONS_BROADCASTS)
    public ApiResponse<BroadcastListResponse> broadcasts(@RequestParam(required = false) Integer page,
                                                         @RequestParam(required = false) Integer size,
                                                         @AuthenticationPrincipal JwtUserPrincipal user) {
        return ApiResponse.ok(broadcastService.list(CurrentUserUtils.userId(user), CurrentUserUtils.roles(user), page, size));
    }
}
