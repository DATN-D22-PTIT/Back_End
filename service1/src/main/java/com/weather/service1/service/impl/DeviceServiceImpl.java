package com.weather.service1.service.impl;

import com.weather.service1.client.FcmClient;
import com.weather.service1.config.AppProperties;
import com.weather.service1.dto.request.DeviceRequest;
import com.weather.service1.dto.response.DeviceResponse;
import com.weather.service1.mapper.DeviceMapper;
import com.weather.service1.model.DevicePlatform;
import com.weather.service1.model.UserDevice;
import com.weather.service1.repository.UserDeviceRepository;
import com.weather.service1.service.DeviceService;
import com.weather.service1.util.CurrentUserUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class DeviceServiceImpl implements DeviceService {

    private final UserDeviceRepository deviceRepository;
    private final DeviceMapper deviceMapper;
    private final FcmClient fcm;
    private final AppProperties props;

    @Override
    public DeviceResponse register(String userId, DeviceRequest request) {
        String uid = CurrentUserUtils.requireUser(userId);
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        String appVersion = request.appVersion() == null || request.appVersion().isBlank() ? null : request.appVersion().trim();
        String locale = request.locale() == null || request.locale().isBlank() ? null : request.locale();
        UserDevice device = deviceRepository.register(request.token().trim(), uid, DevicePlatform.valueOf(request.platform()),
                locale, appVersion, now);
        long trimmed = deviceRepository.trimToLatest(uid, Math.max(1, props.getNotification().getPush().getMaxDevicesPerUser()));
        if (trimmed > 0) {
            log.info("Người dùng {} vượt số thiết bị tối đa: bỏ {} thiết bị cũ", uid, trimmed);
        }
        return deviceMapper.toResponse(device, fcm.available());
    }

    @Override
    public void unregister(String userId, String token) {
        String uid = CurrentUserUtils.requireUser(userId);
        if (token != null && !token.isBlank()) {
            deviceRepository.delete(uid, token.trim());
        }
    }
}
