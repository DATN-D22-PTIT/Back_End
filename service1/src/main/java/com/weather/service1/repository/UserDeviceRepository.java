package com.weather.service1.repository;

import com.weather.service1.model.UserDevice;
import org.springframework.data.mongodb.repository.MongoRepository;

/** Thiết bị nhận thông báo đẩy (user_devices). */
public interface UserDeviceRepository extends MongoRepository<UserDevice, String>, UserDeviceRepositoryCustom {
}
