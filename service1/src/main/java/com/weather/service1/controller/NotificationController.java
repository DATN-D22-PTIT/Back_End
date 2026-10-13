package com.weather.service1.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.commons.i18n.Messages;
import com.weather.service1.constant.ApiPaths;
import com.weather.service1.constant.UserHeaders;
import com.weather.service1.dto.request.BroadcastRequest;
import com.weather.service1.dto.request.NotificationSettingsRequest;
import com.weather.service1.dto.response.BroadcastListResponse;
import com.weather.service1.dto.response.BroadcastResponse;
import com.weather.service1.dto.response.NotificationItemResponse;
import com.weather.service1.dto.response.NotificationListResponse;
import com.weather.service1.dto.response.NotificationSettingsResponse;
import com.weather.service1.dto.response.ReadAllResponse;
import com.weather.service1.dto.response.UnreadCountResponse;
import com.weather.service1.service.NotificationBroadcastService;
import com.weather.service1.service.NotificationService;
import com.weather.service1.service.NotificationSettingsService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Thông báo của người dùng đăng nhập. /api/v1/notifications/** KHÔNG public ở gateway (bắt buộc access token, gateway gắn
 * X-User-Id / X-User-Roles); service vẫn kiểm tra: thiếu X-User-Id -> 401 error.unauthorized, broadcast(s) không phải ADMIN ->
 * 403 error.forbidden.
 */
@RestController
@RequestMapping(ApiPaths.NOTIFICATIONS)
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;
    private final NotificationSettingsService settingsService;
    private final NotificationBroadcastService broadcastService;
    private final Messages messages;

    /** Trang thông báo: status=all|unread, type (loại thông báo), page (từ 0), size. */
    @GetMapping
    public ApiResponse<NotificationListResponse> list(@RequestParam(required = false) String status,
                                                      @RequestParam(required = false) String type,
                                                      @RequestParam(required = false) Integer page,
                                                      @RequestParam(required = false) Integer size,
                                                      @RequestHeader(value = UserHeaders.USER_ID, required = false) String userId) {
        return ApiResponse.ok(notificationService.list(userId, status, type, page, size));
    }

    @GetMapping(ApiPaths.NOTIFICATIONS_UNREAD_COUNT)
    public ApiResponse<UnreadCountResponse> unreadCount(@RequestHeader(value = UserHeaders.USER_ID, required = false) String userId) {
        return ApiResponse.ok(notificationService.unreadCount(userId));
    }

    /** Đánh dấu đã đọc một thông báo (id = id sự kiện trong danh sách). */
    @PostMapping(ApiPaths.NOTIFICATIONS_READ)
    public ApiResponse<NotificationItemResponse> markRead(@PathVariable String id,
                                                          @RequestHeader(value = UserHeaders.USER_ID, required = false) String userId) {
        return ApiResponse.ok(notificationService.markRead(userId, id));
    }

    @PostMapping(ApiPaths.NOTIFICATIONS_READ_ALL)
    public ApiResponse<ReadAllResponse> markAllRead(@RequestHeader(value = UserHeaders.USER_ID, required = false) String userId) {
        return ApiResponse.ok(notificationService.markAllRead(userId));
    }

    /** Ẩn một thông báo khỏi danh sách của người dùng. */
    @DeleteMapping(ApiPaths.NOTIFICATIONS_ITEM)
    public ApiResponse<Void> delete(@PathVariable String id,
                                    @RequestHeader(value = UserHeaders.USER_ID, required = false) String userId) {
        notificationService.delete(userId, id);
        return ApiResponse.ok("notification.deleted", messages.get("notification.deleted"), null);
    }

    @GetMapping(ApiPaths.NOTIFICATIONS_SETTINGS)
    public ApiResponse<NotificationSettingsResponse> settings(
            @RequestHeader(value = UserHeaders.USER_ID, required = false) String userId) {
        return ApiResponse.ok(settingsService.get(userId));
    }

    @PutMapping(ApiPaths.NOTIFICATIONS_SETTINGS)
    public ApiResponse<NotificationSettingsResponse> saveSettings(
            @Valid @RequestBody NotificationSettingsRequest request,
            @RequestHeader(value = UserHeaders.USER_ID, required = false) String userId) {
        return ApiResponse.ok(settingsService.save(userId, request));
    }

    /** Gửi thông báo hệ thống tới mọi người dùng (chỉ ADMIN). */
    @PostMapping(ApiPaths.NOTIFICATIONS_BROADCAST)
    public ApiResponse<BroadcastResponse> broadcast(@Valid @RequestBody BroadcastRequest request,
                                                    @RequestHeader(value = UserHeaders.USER_ID, required = false) String userId,
                                                    @RequestHeader(value = UserHeaders.USER_ROLES, required = false) String roles) {
        return ApiResponse.ok("notification.broadcast.sent", messages.get("notification.broadcast.sent"),
                broadcastService.send(userId, roles, request));
    }

    /** Thông báo hệ thống đã gửi (chỉ ADMIN). */
    @GetMapping(ApiPaths.NOTIFICATIONS_BROADCASTS)
    public ApiResponse<BroadcastListResponse> broadcasts(@RequestParam(required = false) Integer page,
                                                         @RequestParam(required = false) Integer size,
                                                         @RequestHeader(value = UserHeaders.USER_ID, required = false) String userId,
                                                         @RequestHeader(value = UserHeaders.USER_ROLES, required = false) String roles) {
        return ApiResponse.ok(broadcastService.list(userId, roles, page, size));
    }
}
