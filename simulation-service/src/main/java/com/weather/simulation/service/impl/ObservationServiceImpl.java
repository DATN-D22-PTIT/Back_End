package com.weather.simulation.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.simulation.component.RegionLookup;
import com.weather.simulation.config.AppProperties;
import com.weather.simulation.constant.MessageKeys;
import com.weather.simulation.constant.SimulationStatuses;
import com.weather.simulation.dto.response.ObservationResponse;
import com.weather.simulation.dto.response.PageResponse;
import com.weather.simulation.mapper.ObservationMapper;
import com.weather.simulation.model.ObservedWeatherHistory;
import com.weather.simulation.repository.ObservedWeatherHistoryRepository;
import com.weather.simulation.service.ObservationService;
import com.weather.simulation.util.PagingUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class ObservationServiceImpl implements ObservationService {

    /** Giá trị sort để sắp mới nhất trước. */
    private static final String SORT_DESC = "desc";

    private final AppProperties props;
    private final ObservedWeatherHistoryRepository observedRepository;
    private final RegionLookup regions;
    private final ObservationMapper mapper;

    @Override
    public PageResponse<ObservationResponse> list(String regionCode, Instant from, Instant to, String granularity,
                                                  String sort, Integer page, Integer size) {
        String g = granularity == null || granularity.isBlank() ? SimulationStatuses.GRANULARITY_HOURLY
                : granularity.trim().toUpperCase();
        if (!SimulationStatuses.GRANULARITIES.contains(g)) {
            throw AppException.badRequest(MessageKeys.GRANULARITY_INVALID);
        }
        Instant end = to == null ? Instant.now() : to;
        Instant start = from == null ? end.minus(props.getData().getObservationDefaultRange()) : from;
        if (!start.isBefore(end)) {
            throw AppException.badRequest(MessageKeys.RANGE_INVALID);
        }
        int maxDays = props.getData().getObservationMaxRangeDays();
        if (Duration.between(start, end).compareTo(Duration.ofDays(maxDays)) > 0) {
            throw AppException.badRequest(MessageKeys.RANGE_TOO_LARGE, maxDays);
        }
        List<String> codes = regionCode == null || regionCode.isBlank() ? null : List.of(regionCode.trim());
        Pageable pageable = PagingUtils.pageable(page, size, props.getPaging());
        long total = observedRepository.count(codes, g, start, end);
        List<ObservedWeatherHistory> rows = observedRepository.findPage(codes, g, start, end,
                !SORT_DESC.equalsIgnoreCase(sort), pageable.getOffset(), pageable.getPageSize());
        Map<String, String> names = regions.names(rows.stream()
                .map(o -> o.getMeta() == null ? null : o.getMeta().getRegionCode())
                .filter(Objects::nonNull).distinct().toList());
        List<ObservationResponse> items = rows.stream()
                .map(o -> mapper.toResponse(o, o.getMeta() == null ? null : names.get(o.getMeta().getRegionCode())))
                .toList();
        return PagingUtils.page(items, pageable, total);
    }
}
