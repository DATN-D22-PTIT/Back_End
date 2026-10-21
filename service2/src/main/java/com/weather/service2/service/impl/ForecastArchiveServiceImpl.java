package com.weather.service2.service.impl;

import com.weather.service2.component.ForecastRefreshPolicy;
import com.weather.service2.config.AppProperties;
import com.weather.service2.mapper.ForecastArchiveMapper;
import com.weather.service2.model.ForecastArchive;
import com.weather.service2.model.HourlyForecast;
import com.weather.service2.repository.ForecastArchiveRepository;
import com.weather.service2.service.ForecastArchiveService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Ghi forecast_archive cho tỉnh sau mỗi lượt nạp dự báo thành công; lỗi chỉ log, không làm hỏng lượt nạp. */
@Slf4j
@Service
@RequiredArgsConstructor
public class ForecastArchiveServiceImpl implements ForecastArchiveService {

    private final ForecastArchiveRepository repository;
    private final ForecastArchiveMapper mapper;
    private final ForecastRefreshPolicy refreshPolicy;
    private final AppProperties props;

    @Override
    public boolean archive(String regionCode, Instant issuedAt, List<HourlyForecast> hours) {
        AppProperties.Archive cfg = props.getForecast().getArchive();
        if (!cfg.isEnabled() || !refreshPolicy.isProvince(regionCode)) {
            return false;
        }
        try {
            Optional<ForecastArchive> doc = mapper.toArchive(regionCode, issuedAt, hours, cfg.getMaxLeadHours(), Instant.now());
            if (doc.isEmpty()) {
                return false;
            }
            repository.upsert(doc.get());
            return true;
        } catch (RuntimeException e) {
            log.warn("Không ghi được forecast_archive cho {} (issuedAt {}): {}", regionCode, issuedAt, e.getMessage());
            return false;
        }
    }
}
