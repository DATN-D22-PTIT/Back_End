package com.weather.service2.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.service2.constant.ApiPaths;
import com.weather.service2.dto.response.CompareYesterdayResponse;
import com.weather.service2.dto.response.DailyForecastResponse;
import com.weather.service2.dto.response.HourlyForecastResponse;
import com.weather.service2.service.CompareYesterdayService;
import com.weather.service2.service.DailyForecastService;
import com.weather.service2.service.HourlyForecastService;
import com.weather.service2.service.WeatherHistoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** UC2.3 dự báo giờ, UC2.4 dự báo ngày, UC2.5 đối chiếu ngày trước, lịch sử thời tiết (quan trắc) theo giờ / ngày. */
@RestController
@RequestMapping(ApiPaths.FORECAST)
@RequiredArgsConstructor
public class ForecastController {

    private final HourlyForecastService hourlyForecastService;
    private final DailyForecastService dailyForecastService;
    private final CompareYesterdayService compareYesterdayService;
    private final WeatherHistoryService weatherHistoryService;

    @GetMapping("/hourly")
    public ApiResponse<HourlyForecastResponse> hourly(@RequestParam String locationId,
                                                      @RequestParam(required = false) String date,
                                                      @RequestParam(required = false) Integer hours) {
        return ApiResponse.ok(hourlyForecastService.hourly(locationId, date, hours));
    }

    @GetMapping("/daily")
    public ApiResponse<DailyForecastResponse> daily(@RequestParam String locationId,
                                                    @RequestParam(required = false) Integer days) {
        return ApiResponse.ok(dailyForecastService.daily(locationId, days));
    }

    @GetMapping("/compare-yesterday")
    public ApiResponse<CompareYesterdayResponse> compare(@RequestParam String locationId) {
        return ApiResponse.ok(compareYesterdayService.compare(locationId));
    }

    @GetMapping("/history/hourly")
    public ApiResponse<HourlyForecastResponse> historyHourly(@RequestParam String locationId,
                                                             @RequestParam(required = false) String from,
                                                             @RequestParam(required = false) String to) {
        return ApiResponse.ok(weatherHistoryService.hourly(locationId, from, to));
    }

    @GetMapping("/history/daily")
    public ApiResponse<DailyForecastResponse> historyDaily(@RequestParam String locationId,
                                                           @RequestParam(required = false) String from,
                                                           @RequestParam(required = false) String to) {
        return ApiResponse.ok(weatherHistoryService.daily(locationId, from, to));
    }
}
