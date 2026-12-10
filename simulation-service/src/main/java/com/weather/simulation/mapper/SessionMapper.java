package com.weather.simulation.mapper;

import com.weather.simulation.dto.response.MetricsResponse;
import com.weather.simulation.dto.response.EvaluationResponse;
import com.weather.simulation.dto.response.RegionResultResponse;
import com.weather.simulation.dto.response.RegionSeriesResponse;
import com.weather.simulation.dto.response.SessionResponse;
import com.weather.simulation.model.EvaluationSummary;
import com.weather.simulation.model.SimulationResult;
import com.weather.simulation.model.SimulationSession;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/** Phiên / kết quả / đánh giá mô phỏng -> DTO. */
@Component
@RequiredArgsConstructor
public class SessionMapper {

    private final MetricsMapper metricsMapper;

    /**
     * @param scenarioName tên kịch bản hiện tại (null = dùng tên đã chép lúc chạy)
     * @param errorMessage thông báo lỗi đã dịch (null nếu không lỗi)
     */
    public SessionResponse toResponse(SimulationSession s, String scenarioName, String errorMessage) {
        return new SessionResponse(s.getId(), s.getScenarioId(), scenarioName != null ? scenarioName : s.getScenarioName(),
                s.getModelVersionId(), s.getModelName(), s.getModelVersion(), s.getStatus(), s.getProgress(),
                s.getForecastHours(), s.getNote(), s.getCreatedAt(), s.getStartedAt(), s.getFinishedAt(), s.getErrorCode(),
                errorMessage, s.getEvaluation() != null, s.getRunBy(), s.getPeriodStart(), s.getPeriodEnd(),
                s.getRegionCodes() == null ? List.of() : s.getRegionCodes(),
                s.getAdjustedParams() == null ? Map.of() : s.getAdjustedParams(), ScenarioMapper.mode(s.getMode()),
                ScenarioMapper.event(s.getEvent()));
    }

    public RegionResultResponse toRegionResult(SimulationResult r, String regionName) {
        return new RegionResultResponse(r.getRegionCode(), regionName, metricsMapper.toResponse(r.getBaselineMetrics()),
                metricsMapper.toResponse(r.getPredictedMetrics()), r.getBaselineSource(), replay(r));
    }

    private MetricsResponse replay(SimulationResult r) {
        return r.getReplayMetrics() == null ? null : metricsMapper.toResponse(r.getReplayMetrics());
    }

    public RegionSeriesResponse toRegionSeries(String regionCode, String regionName, List<SimulationResult> results) {
        List<RegionSeriesResponse.Hour> hours = results.stream()
                .map(r -> new RegionSeriesResponse.Hour(r.getForecastHour(),
                        metricsMapper.toResponse(r.getBaselineMetrics()), metricsMapper.toResponse(r.getPredictedMetrics()),
                        r.getBaselineSource(), replay(r)))
                .toList();
        return new RegionSeriesResponse(regionCode, regionName, hours);
    }

    public EvaluationResponse toEvaluation(EvaluationSummary s, Map<String, String> regionNames) {
        EvaluationResponse.Coverage coverage = new EvaluationResponse.Coverage(nz(s.getHoursEvaluated()),
                nz(s.getHoursTotal()), nz(s.getRegions()));
        List<EvaluationResponse.RegionEvaluation> byRegion = s.getByRegion() == null ? List.of() : s.getByRegion().stream()
                .map(r -> new EvaluationResponse.RegionEvaluation(r.getRegionCode(), regionNames.get(r.getRegionCode()),
                        toStats(r.getMetrics())))
                .toList();
        return new EvaluationResponse(s.getEvaluatedAt(), coverage, toStats(s.getMetrics()), byRegion);
    }

    private static List<EvaluationResponse.MetricStat> toStats(List<EvaluationSummary.MetricStat> stats) {
        return stats == null ? List.of() : stats.stream()
                .map(m -> new EvaluationResponse.MetricStat(m.getMetricType(), m.getMae(), m.getRmse(), m.getBias(),
                        nz(m.getN()), m.getBaselineMae(), m.getBaselineRmse(), m.getBaselineBias(), nz(m.getBaselineN())))
                .toList();
    }

    private static int nz(Integer v) {
        return v == null ? 0 : v;
    }
}
