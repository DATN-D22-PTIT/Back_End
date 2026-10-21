package com.weather.simulation.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.simulation.component.RegionLookup;
import com.weather.simulation.config.AppProperties;
import com.weather.simulation.constant.MessageKeys;
import com.weather.simulation.dto.response.IngestionResponse;
import com.weather.simulation.dto.response.IngestionSummaryResponse;
import com.weather.simulation.dto.response.PageResponse;
import com.weather.simulation.mapper.IngestionMapper;
import com.weather.simulation.model.RawWeatherIngestion;
import com.weather.simulation.model.WeatherDataSource;
import com.weather.simulation.repository.RawWeatherIngestionRepository;
import com.weather.simulation.repository.WeatherDataSourceRepository;
import com.weather.simulation.repository.support.IngestionFilter;
import com.weather.simulation.service.IngestionService;
import com.weather.simulation.util.PagingUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class IngestionServiceImpl implements IngestionService {

    private final AppProperties props;
    private final RawWeatherIngestionRepository ingestionRepository;
    private final WeatherDataSourceRepository sourceRepository;
    private final RegionLookup regions;
    private final IngestionMapper mapper;

    @Override
    public PageResponse<IngestionResponse> list(Instant from, Instant to, String regionCode, String sourceCode,
                                                String status, String dataType, Integer page, Integer size) {
        checkRange(from, to);
        IngestionFilter filter = new IngestionFilter(from, to, blank(regionCode) == null ? null : List.of(regionCode.trim()),
                upper(sourceCode), upper(status), upper(dataType));
        Pageable pageable = PagingUtils.pageable(page, size, props.getPaging());
        long total = ingestionRepository.count(filter);
        List<RawWeatherIngestion> rows = ingestionRepository.findPage(filter, pageable.getOffset(), pageable.getPageSize());
        Map<String, String> sourceNames = sourceNames();
        Map<String, String> regionNames = regions.names(rows.stream().map(RawWeatherIngestion::getRegionCode)
                .filter(Objects::nonNull).distinct().toList());
        List<IngestionResponse> items = rows.stream()
                .map(r -> mapper.toResponse(r, sourceNames.get(r.getSourceCode()),
                        r.getRegionCode() == null ? null : regionNames.get(r.getRegionCode())))
                .toList();
        return PagingUtils.page(items, pageable, total);
    }

    @Override
    public IngestionSummaryResponse summary(Instant from, Instant to) {
        checkRange(from, to);
        return mapper.toSummary(ingestionRepository.summarize(from, to), sourceNames());
    }

    private Map<String, String> sourceNames() {
        Map<String, String> out = new HashMap<>();
        for (WeatherDataSource s : sourceRepository.findAll()) {
            out.put(s.getId(), s.getName());
        }
        return out;
    }

    private static void checkRange(Instant from, Instant to) {
        if (from != null && to != null && !from.isBefore(to)) {
            throw AppException.badRequest(MessageKeys.RANGE_INVALID);
        }
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static String upper(String s) {
        String v = blank(s);
        return v == null ? null : v.toUpperCase();
    }
}
