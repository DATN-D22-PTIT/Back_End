package com.weather.chatbot.repository;

import com.weather.chatbot.model.AdministrativeProvince;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;

import java.util.List;

/** Đọc danh sách tỉnh / thành hiện hành. */
public interface AdministrativeProvinceRepository extends MongoRepository<AdministrativeProvince, String> {

    @Query(value = "{ 'level': 'PROVINCE' }", fields = "{ 'name': 1, 'mergedFrom': 1 }")
    List<AdministrativeProvince> findProvinces();
}
