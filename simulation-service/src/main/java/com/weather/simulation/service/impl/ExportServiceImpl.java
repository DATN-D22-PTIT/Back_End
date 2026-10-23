package com.weather.simulation.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.commons.i18n.Messages;
import com.weather.security.jwt.JwtUserPrincipal;
import com.weather.simulation.config.AppProperties;
import com.weather.simulation.constant.DataConstants;
import com.weather.simulation.constant.MessageKeys;
import com.weather.simulation.constant.MetricKeys;
import com.weather.simulation.constant.SimulationStatuses;
import com.weather.simulation.dto.request.ExportRequest;
import com.weather.simulation.dto.response.ExportJobResponse;
import com.weather.simulation.dto.response.PageResponse;
import com.weather.simulation.mapper.ExportJobMapper;
import com.weather.simulation.model.ExportJob;
import com.weather.simulation.model.SimulationSession;
import com.weather.simulation.repository.ExportJobRepository;
import com.weather.simulation.repository.SimulationSessionRepository;
import com.weather.simulation.service.ExportGenerationService;
import com.weather.simulation.service.ExportService;
import com.weather.simulation.util.PagingUtils;
import com.weather.simulation.util.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

@Slf4j
@Service
@RequiredArgsConstructor
public class ExportServiceImpl implements ExportService {

    private final AppProperties props;
    private final ExportJobRepository jobRepository;
    private final SimulationSessionRepository sessionRepository;
    private final ExportGenerationService generationService;
    private final ExportJobMapper mapper;
    private final Messages messages;

    @Override
    public ExportJobResponse create(JwtUserPrincipal user, ExportRequest request, Locale locale) {
        String dataset = request.dataset();
        List<String> metrics = metrics(request.metrics());
        List<String> regionCodes = request.regionCodes() == null ? null : List.copyOf(new LinkedHashSet<>(
                request.regionCodes().stream().filter(c -> c != null && !c.isBlank()).map(String::trim).toList()));
        Instant from = null;
        Instant to = null;
        String sessionId = null;
        if (DataConstants.DATASET_SIMULATION_RESULTS.equals(dataset)) {
            if (request.sessionId() == null || request.sessionId().isBlank()) {
                throw AppException.badRequest(MessageKeys.EXPORT_SESSION_REQUIRED);
            }
            SimulationSession session = sessionRepository.findById(request.sessionId().trim())
                    .orElseThrow(() -> AppException.notFound(MessageKeys.SESSION_NOT_FOUND));
            if (!SecurityUtils.canAccess(user, session.getRunBy())) {
                throw AppException.unauthorized(MessageKeys.FORBIDDEN);
            }
            if (!SimulationStatuses.SESSION_COMPLETED.equals(session.getStatus())) {
                throw AppException.conflict(MessageKeys.SESSION_NOT_COMPLETED);
            }
            sessionId = session.getId();
        } else {
            AppProperties.Exports cfg = props.getExports();
            to = request.to() == null ? Instant.now() : request.to();
            from = request.from() == null ? to.minus(cfg.getDefaultRange()) : request.from();
            if (!from.isBefore(to)) {
                throw AppException.badRequest(MessageKeys.RANGE_INVALID);
            }
            if (Duration.between(from, to).compareTo(Duration.ofDays(cfg.getMaxRangeDays())) > 0) {
                throw AppException.badRequest(MessageKeys.RANGE_TOO_LARGE, cfg.getMaxRangeDays());
            }
        }
        ExportJob job = ExportJob.builder()
                .requestedBy(user.userId())
                .requestedByName(user.fullName())
                .status(DataConstants.EXPORT_PENDING)
                .format(DataConstants.EXPORT_FORMAT_XLSX)
                .dataset(dataset)
                .filterCriteria(ExportJob.Filter.builder()
                        .dataset(dataset)
                        .regionCodes(regionCodes == null || regionCodes.isEmpty() ? null : regionCodes)
                        .from(from)
                        .to(to)
                        .metrics(metrics)
                        .sessionId(sessionId)
                        .build())
                .locale(locale == null ? null : locale.toLanguageTag())
                .createdAt(Instant.now())
                .build();
        job = jobRepository.insert(job);
        try {
            generationService.generate(job.getId());
        } catch (TaskRejectedException e) {
            log.warn("Hàng đợi xuất dữ liệu đầy, bỏ yêu cầu {}", job.getId());
            jobRepository.deleteById(job.getId());
            throw AppException.serviceUnavailable(MessageKeys.EXPORT_QUEUE_FULL);
        }
        return mapper.toResponse(job, null);
    }

    @Override
    public PageResponse<ExportJobResponse> list(JwtUserPrincipal user, boolean all, Integer page, Integer size) {
        if (all && !SecurityUtils.isAdmin(user)) {
            throw AppException.unauthorized(MessageKeys.FORBIDDEN);
        }
        Pageable pageable = PagingUtils.pageable(page, size, props.getPaging(), Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<ExportJob> result = all ? jobRepository.findAll(pageable) : jobRepository.findByRequestedBy(user.userId(), pageable);
        return PagingUtils.page(result.getContent().stream().map(this::toResponse).toList(), pageable,
                result.getTotalElements());
    }

    @Override
    public ExportJobResponse get(JwtUserPrincipal user, String id) {
        return toResponse(load(user, id));
    }

    @Override
    public ExportFile download(JwtUserPrincipal user, String id) {
        ExportJob job = load(user, id);
        if (!DataConstants.EXPORT_COMPLETED.equals(job.getStatus())) {
            throw AppException.conflict(MessageKeys.EXPORT_NOT_READY);
        }
        if (job.getResultFilePath() == null) {
            throw AppException.notFound(MessageKeys.EXPORT_FILE_MISSING);
        }
        Path path = Paths.get(job.getResultFilePath());
        try {
            if (!Files.isRegularFile(path)) {
                throw AppException.notFound(MessageKeys.EXPORT_FILE_MISSING);
            }
            return new ExportFile(path, job.getFileName(), Files.size(path));
        } catch (IOException e) {
            throw AppException.notFound(MessageKeys.EXPORT_FILE_MISSING);
        }
    }

    @Override
    public int cleanup() {
        Instant now = Instant.now();
        int changed = 0;
        for (ExportJob job : jobRepository.findExpired(now)) {
            if (job.getResultFilePath() != null) {
                try {
                    Files.deleteIfExists(Paths.get(job.getResultFilePath()));
                } catch (IOException e) {
                    log.warn("Không xóa được file xuất {}: {}", job.getResultFilePath(), e.getMessage());
                    continue;
                }
            }
            if (jobRepository.markExpired(job.getId())) {
                changed++;
            }
        }
        long stale = jobRepository.failStale(now.minus(props.getExports().getStaleAfter()), MessageKeys.EXPORT_INTERRUPTED,
                null, now);
        if (changed > 0 || stale > 0) {
            log.info("Dọn xuất dữ liệu: {} file hết hạn, {} yêu cầu treo", changed, stale);
        }
        return changed + (int) stale;
    }

    private ExportJob load(JwtUserPrincipal user, String id) {
        ExportJob job = jobRepository.findById(id).orElseThrow(() -> AppException.notFound(MessageKeys.EXPORT_NOT_FOUND));
        if (!SecurityUtils.canAccess(user, job.getRequestedBy())) {
            throw AppException.unauthorized(MessageKeys.FORBIDDEN);
        }
        return job;
    }

    private ExportJobResponse toResponse(ExportJob job) {
        String error = job.getErrorCode() == null ? job.getErrorMessage()
                : messages.get(job.getErrorCode()) + (job.getErrorMessage() == null ? "" : " (" + job.getErrorMessage() + ")");
        return mapper.toResponse(job, error);
    }

    /** Chỉ số cần xuất (null / rỗng = cả sáu), theo thứ tự cố định; khóa lạ -> 400 data.export.metric.invalid. */
    private static List<String> metrics(List<String> requested) {
        if (requested == null || requested.isEmpty()) {
            return MetricKeys.ALL;
        }
        for (String m : requested) {
            if (!MetricKeys.ALL.contains(m)) {
                throw AppException.badRequest(MessageKeys.EXPORT_METRIC_INVALID, m);
            }
        }
        return MetricKeys.ALL.stream().filter(requested::contains).toList();
    }
}
