package com.weather.service2.service;

import com.weather.service2.dto.response.CompareYesterdayResponse;

/** UC2.5: đối chiếu dữ liệu hôm nay với hôm qua. */
public interface CompareYesterdayService {

    CompareYesterdayResponse compare(String locationId);
}
