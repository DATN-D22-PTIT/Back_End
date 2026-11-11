package com.weather.service1.mapper;

import com.weather.service1.dto.response.DeviceResponse;
import com.weather.service1.model.UserDevice;
import org.springframework.stereotype.Component;

import java.time.Instant;

/** user_devices -> DTO (không trả token: client đã có). */
@Component
public class DeviceMapper {

    public DeviceResponse toResponse(UserDevice device, boolean pushAvailable) {
        return new DeviceResponse(device.getPlatform() == null ? null : device.getPlatform().name(), device.getLocale(),
                device.getAppVersion(), iso(device.getCreatedAt()), iso(device.getLastSeenAt()), pushAvailable);
    }

    private static String iso(Instant t) {
        return t == null ? null : t.toString();
    }
}
