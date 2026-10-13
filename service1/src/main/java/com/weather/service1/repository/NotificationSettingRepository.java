package com.weather.service1.repository;

import com.weather.service1.model.NotificationChannel;
import com.weather.service1.model.NotificationSetting;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;

import java.util.Collection;
import java.util.List;

/** Truy cập notification_settings (bật / tắt từng loại thông báo, cài đặt chung: regionCode null). */
public interface NotificationSettingRepository extends MongoRepository<NotificationSetting, String>, NotificationSettingRepositoryCustom {

    /** Các dòng cài đặt chung của một người dùng trên một kênh. */
    @Query(value = "{ 'userId': ?0, 'channel': ?1, 'regionCode': null }",
            fields = "{ 'userId': 1, 'notificationType': 1, 'channel': 1, 'enabled': 1 }")
    List<NotificationSetting> findGeneral(String userId, NotificationChannel channel);

    /** Các dòng cài đặt chung của nhiều người dùng trên một kênh (job sinh thông báo). */
    @Query(value = "{ 'userId': { '$in': ?0 }, 'channel': ?1, 'regionCode': null }",
            fields = "{ 'userId': 1, 'notificationType': 1, 'channel': 1, 'enabled': 1 }")
    List<NotificationSetting> findGeneralIn(Collection<String> userIds, NotificationChannel channel);
}
