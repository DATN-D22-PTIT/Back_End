package com.weather.simulation.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.security.jwt.JwtUserPrincipal;
import com.weather.simulation.component.RegionLookup;
import com.weather.simulation.constant.MessageKeys;
import com.weather.simulation.constant.MetricKeys;
import com.weather.simulation.constant.SimulationStatuses;
import com.weather.simulation.dto.response.EvaluationResponse;
import com.weather.simulation.mapper.SessionMapper;
import com.weather.simulation.model.AdministrativeBoundary;
import com.weather.simulation.model.EvaluationSummary;
import com.weather.simulation.model.MetricValues;
import com.weather.simulation.model.ObservedWeatherHistory;
import com.weather.simulation.model.SimulationEvaluation;
import com.weather.simulation.model.SimulationResult;
import com.weather.simulation.model.SimulationSession;
import com.weather.simulation.repository.ObservedWeatherHistoryRepository;
import com.weather.simulation.repository.SimulationEvaluationRepository;
import com.weather.simulation.repository.SimulationResultRepository;
import com.weather.simulation.repository.SimulationSessionRepository;
import com.weather.simulation.service.EvaluationService;
import com.weather.simulation.util.SecurityUtils;
import com.weather.simulation.util.StatsUtils;
import com.weather.simulation.util.TimeUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;

@Service
@RequiredArgsConstructor
public class EvaluationServiceImpl implements EvaluationService {

    /** Nguồn baseline được coi là dự báo gốc (quan trắc thì không). */
    private static final Set<String> FORECAST_SOURCES = Set.of(SimulationStatuses.SOURCE_FORECAST,
            SimulationStatuses.SOURCE_FORECAST_ARCHIVE);

    private final SimulationSessionRepository sessionRepository;
    private final SimulationResultRepository resultRepository;
    private final SimulationEvaluationRepository evaluationRepository;
    private final ObservedWeatherHistoryRepository observedRepository;
    private final RegionLookup regions;
    private final SessionMapper mapper;

    @Override
    public EvaluationResponse evaluate(JwtUserPrincipal user, String sessionId) {
        SimulationSession session = load(user, sessionId);
        if (!SimulationStatuses.SESSION_COMPLETED.equals(session.getStatus())) {
            throw AppException.conflict(MessageKeys.SESSION_NOT_COMPLETED);
        }
        // Chỉ đánh giá các tỉnh của kịch bản (các tỉnh khác cũng có kết quả để xem ảnh hưởng lan ra ngoài vùng).
        Set<String> scenarioCodes = session.getRegionCodes() == null ? Set.of() : Set.copyOf(session.getRegionCodes());
        List<SimulationResult> results = resultRepository.findBySessionIdOrderByRegionCodeAscForecastHourAsc(session.getId())
                .stream().filter(r -> scenarioCodes.contains(r.getRegionCode())).toList();
        Instant now = Instant.now();

        // Mã vùng tra quan trắc: xã / phường dùng tỉnh cha.
        Set<String> resultCodes = new LinkedHashSet<>();
        results.forEach(r -> resultCodes.add(r.getRegionCode()));
        Map<String, AdministrativeBoundary> boundaries = regions.find(resultCodes);
        Map<String, String> observedCode = new HashMap<>();
        for (String code : resultCodes) {
            AdministrativeBoundary b = boundaries.get(code);
            boolean commune = b != null && !SimulationStatuses.LEVEL_PROVINCE.equals(b.getLevel()) && b.getParentCode() != null;
            observedCode.put(code, commune ? b.getParentCode() : code);
        }

        Instant from = session.getPeriodStart();
        Instant to = session.getPeriodEnd() == null ? now : (session.getPeriodEnd().isBefore(now) ? session.getPeriodEnd()
                : TimeUtils.plusHours(TimeUtils.hourFloor(now), 1));
        Map<String, MetricValues> actual = new HashMap<>();
        if (from != null && from.isBefore(to)) {
            for (ObservedWeatherHistory o : observedRepository.findHourly(new HashSet<>(observedCode.values()), from, to)) {
                if (o.getMeta() != null && o.getObservedAt() != null && o.getMetrics() != null) {
                    actual.putIfAbsent(key(o.getMeta().getRegionCode(), TimeUtils.hourFloor(o.getObservedAt())), o.getMetrics());
                }
            }
        }

        List<SimulationEvaluation> rows = new ArrayList<>();
        for (SimulationResult r : results) {
            if (r.getForecastHour() == null || r.getForecastHour().isAfter(now)) {
                continue;
            }
            MetricValues observed = actual.get(key(observedCode.get(r.getRegionCode()), r.getForecastHour()));
            // Đợt thời tiết có thật: kết quả kịch bản cố ý khác thực tế -> chấm bản model tự tái hiện đợt đó.
            MetricValues predicted = session.getEvent() != null ? r.getReplayMetrics() : r.getPredictedMetrics();
            if (observed == null || predicted == null) {
                continue;
            }
            // Baseline là quan trắc thì không phải "dự báo gốc" -> không tính sai số dự báo gốc cho giờ đó.
            MetricValues forecast = r.getBaselineSource() != null && FORECAST_SOURCES.contains(r.getBaselineSource())
                    ? r.getBaselineMetrics() : null;
            for (String metric : MetricKeys.ALL) {
                Double p = predicted.get(metric);
                Double a = observed.get(metric);
                if (p != null && a != null) {
                    Double b = forecast == null ? null : forecast.get(metric);
                    rows.add(SimulationEvaluation.builder()
                            .sessionId(session.getId())
                            .regionCode(r.getRegionCode())
                            .evalTime(r.getForecastHour())
                            .metricType(metric)
                            .predictedValue(p)
                            .actualValue(a)
                            .error(p - a)
                            .baselineValue(b)
                            .baselineError(b == null ? null : b - a)
                            .createdAt(now)
                            .build());
                }
            }
        }
        if (rows.isEmpty()) {
            throw AppException.conflict(MessageKeys.EVALUATION_NO_OBSERVATIONS);
        }

        evaluationRepository.deleteBySessionIdIn(List.of(session.getId()));
        evaluationRepository.insert(rows);
        long hoursTotal = results.stream().map(SimulationResult::getForecastHour).distinct().count();
        EvaluationSummary summary = summarize(rows, (int) hoursTotal, now);
        if (!sessionRepository.saveEvaluation(session.getId(), summary)) {
            throw AppException.notFound(MessageKeys.SESSION_NOT_FOUND);
        }
        return toResponse(summary);
    }

    @Override
    public EvaluationResponse get(JwtUserPrincipal user, String sessionId) {
        SimulationSession session = load(user, sessionId);
        if (session.getEvaluation() == null) {
            throw AppException.notFound(MessageKeys.EVALUATION_NOT_FOUND);
        }
        return toResponse(session.getEvaluation());
    }

    private EvaluationResponse toResponse(EvaluationSummary summary) {
        List<String> codes = summary.getByRegion() == null ? List.of()
                : summary.getByRegion().stream().map(EvaluationSummary.RegionStat::getRegionCode).toList();
        return mapper.toEvaluation(summary, regions.names(codes));
    }

    private static EvaluationSummary summarize(List<SimulationEvaluation> rows, int hoursTotal, Instant now) {
        Set<Instant> hours = new HashSet<>();
        Map<String, List<SimulationEvaluation>> byRegion = new TreeMap<>();
        for (SimulationEvaluation e : rows) {
            hours.add(e.getEvalTime());
            byRegion.computeIfAbsent(e.getRegionCode(), k -> new ArrayList<>()).add(e);
        }
        List<EvaluationSummary.RegionStat> regionStats = byRegion.entrySet().stream()
                .map(en -> EvaluationSummary.RegionStat.builder()
                        .regionCode(en.getKey())
                        .metrics(stats(en.getValue()))
                        .build())
                .toList();
        return EvaluationSummary.builder()
                .evaluatedAt(now)
                .hoursEvaluated(hours.size())
                .hoursTotal(hoursTotal)
                .regions(byRegion.size())
                .metrics(stats(rows))
                .byRegion(regionStats)
                .build();
    }

    /**
     * MAE / RMSE / bias theo từng chỉ số (bỏ chỉ số không có cặp nào) của mô phỏng (mọi cặp) và của dự báo gốc (các cặp có
     * baselineError).
     */
    private static List<EvaluationSummary.MetricStat> stats(List<SimulationEvaluation> rows) {
        List<EvaluationSummary.MetricStat> out = new ArrayList<>();
        for (String metric : MetricKeys.ALL) {
            Predicate<SimulationEvaluation> sameMetric = e -> metric.equals(e.getMetricType());
            List<Double> errors = rows.stream().filter(sameMetric).map(SimulationEvaluation::getError).toList();
            if (!errors.isEmpty()) {
                List<Double> baselineErrors = rows.stream().filter(sameMetric).map(SimulationEvaluation::getBaselineError)
                        .filter(Objects::nonNull).toList();
                boolean hasBaseline = !baselineErrors.isEmpty();
                out.add(EvaluationSummary.MetricStat.builder()
                        .metricType(metric)
                        .mae(StatsUtils.mae(errors))
                        .rmse(StatsUtils.rmse(errors))
                        .bias(StatsUtils.bias(errors))
                        .n(errors.size())
                        .baselineMae(hasBaseline ? StatsUtils.mae(baselineErrors) : null)
                        .baselineRmse(hasBaseline ? StatsUtils.rmse(baselineErrors) : null)
                        .baselineBias(hasBaseline ? StatsUtils.bias(baselineErrors) : null)
                        .baselineN(baselineErrors.size())
                        .build());
            }
        }
        return out;
    }

    private SimulationSession load(JwtUserPrincipal user, String id) {
        SimulationSession s = sessionRepository.findById(id)
                .orElseThrow(() -> AppException.notFound(MessageKeys.SESSION_NOT_FOUND));
        if (!SecurityUtils.canAccess(user, s.getRunBy())) {
            throw AppException.unauthorized(MessageKeys.FORBIDDEN);
        }
        return s;
    }

    private static String key(String regionCode, Instant time) {
        return regionCode + '|' + time;
    }
}
