package com.weather.simulation.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.simulation.client.JobTriggerClient;
import com.weather.simulation.client.dto.JobRunResult;
import com.weather.simulation.config.AppProperties;
import com.weather.simulation.constant.DataConstants;
import com.weather.simulation.constant.MessageKeys;
import com.weather.simulation.dto.request.DataSourceCreateRequest;
import com.weather.simulation.dto.request.DataSourceUpdateRequest;
import com.weather.simulation.dto.response.DataSourceResponse;
import com.weather.simulation.dto.response.SourceSyncResponse;
import com.weather.simulation.exception.JobTriggerException;
import com.weather.simulation.mapper.DataSourceMapper;
import com.weather.simulation.model.WeatherDataSource;
import com.weather.simulation.repository.RawWeatherIngestionRepository;
import com.weather.simulation.repository.WeatherDataSourceRepository;
import com.weather.simulation.repository.support.LastIngestion;
import com.weather.simulation.service.DataSourceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class DataSourceServiceImpl implements DataSourceService {

    private final AppProperties props;
    private final WeatherDataSourceRepository sourceRepository;
    private final RawWeatherIngestionRepository ingestionRepository;
    private final JobTriggerClient jobTriggerClient;
    private final DataSourceMapper mapper;

    @Override
    public List<DataSourceResponse> list() {
        Map<String, LastIngestion> last = ingestionRepository.findLastBySource();
        return sourceRepository.findAll(Sort.by(Sort.Direction.ASC, "_id")).stream()
                .map(s -> mapper.toResponse(s, owner(s.getId()).isPresent(), last.get(s.getId())))
                .toList();
    }

    @Override
    public DataSourceResponse get(String code) {
        return toResponse(load(code));
    }

    @Override
    public DataSourceResponse create(DataSourceCreateRequest request) {
        if (sourceRepository.existsById(request.code())) {
            throw AppException.conflict(MessageKeys.SOURCE_DUPLICATE);
        }
        Instant now = Instant.now();
        WeatherDataSource source = WeatherDataSource.builder()
                .id(request.code())
                .name(request.name().trim())
                .type(request.type())
                .connectionMethod(request.connectionMethod())
                .endpointUrl(blank(request.endpointUrl()))
                .coverageArea(blank(request.coverageArea()))
                .config(request.config())
                .status(DataConstants.SOURCE_ACTIVE)
                .lastSyncAt(null)
                .createdAt(now)
                .updatedAt(now)
                .build();
        try {
            return toResponse(sourceRepository.insert(source));
        } catch (DuplicateKeyException e) {
            throw AppException.conflict(MessageKeys.SOURCE_DUPLICATE);
        }
    }

    @Override
    public DataSourceResponse update(String code, DataSourceUpdateRequest request) {
        WeatherDataSource source = load(code);
        source.setName(request.name().trim());
        source.setType(request.type());
        source.setConnectionMethod(request.connectionMethod());
        source.setEndpointUrl(blank(request.endpointUrl()));
        source.setCoverageArea(blank(request.coverageArea()));
        source.setConfig(request.config());
        if (!sourceRepository.updateAdminFields(source, Instant.now())) {
            throw AppException.notFound(MessageKeys.SOURCE_NOT_FOUND);
        }
        return toResponse(load(code));
    }

    @Override
    public DataSourceResponse updateStatus(String code, String status) {
        load(code);
        if (!sourceRepository.updateStatus(code, status, Instant.now())) {
            throw AppException.notFound(MessageKeys.SOURCE_NOT_FOUND);
        }
        return toResponse(load(code));
    }

    @Override
    public SourceSyncResponse sync(String code, String authorization) {
        load(code);
        String service = owner(code).orElseThrow(() -> AppException.conflict(MessageKeys.SOURCE_SYNC_UNSUPPORTED));
        try {
            JobRunResult result = jobTriggerClient.run(service, code, authorization);
            return new SourceSyncResponse(result.sourceCode(), result.started(), service);
        } catch (JobTriggerException e) {
            log.warn("Đồng bộ {} qua {} lỗi: {}", code, service, e.getMessage());
            throw switch (e.getKind()) {
                case UNSUPPORTED -> AppException.conflict(MessageKeys.SOURCE_SYNC_UNSUPPORTED);
                case FORBIDDEN -> AppException.unauthorized(MessageKeys.FORBIDDEN);
                case FAILED -> AppException.serviceUnavailable(MessageKeys.SOURCE_SYNC_FAILED);
            };
        }
    }

    @Override
    public void delete(String code) {
        load(code);
        if (owner(code).isPresent() || ingestionRepository.existsBySourceCode(code)) {
            throw AppException.conflict(MessageKeys.SOURCE_IN_USE);
        }
        sourceRepository.deleteById(code);
    }

    private WeatherDataSource load(String code) {
        return sourceRepository.findById(code).orElseThrow(() -> AppException.notFound(MessageKeys.SOURCE_NOT_FOUND));
    }

    private DataSourceResponse toResponse(WeatherDataSource s) {
        LastIngestion last = ingestionRepository.findLastBySource().get(s.getId());
        return mapper.toResponse(s, owner(s.getId()).isPresent(), last);
    }

    /** serviceId sở hữu job đồng bộ của nguồn (app.jobs.owners). */
    private Optional<String> owner(String code) {
        return props.getJobs().getOwners().stream()
                .filter(o -> o.getSourceCode() != null && o.getSourceCode().equals(code))
                .map(AppProperties.JobOwner::getService)
                .findFirst();
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
