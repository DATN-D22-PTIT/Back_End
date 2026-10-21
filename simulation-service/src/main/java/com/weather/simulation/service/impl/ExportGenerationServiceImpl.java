package com.weather.simulation.service.impl;

import com.weather.simulation.component.RegionLookup;
import com.weather.simulation.component.XlsxExportWriter;
import com.weather.simulation.config.AppProperties;
import com.weather.simulation.config.AsyncConfig;
import com.weather.simulation.constant.DataConstants;
import com.weather.simulation.constant.MessageKeys;
import com.weather.simulation.constant.SimulationStatuses;
import com.weather.simulation.model.ExportJob;
import com.weather.simulation.model.MetricValues;
import com.weather.simulation.model.ObservedWeatherHistory;
import com.weather.simulation.model.RawWeatherIngestion;
import com.weather.simulation.model.SimulationResult;
import com.weather.simulation.repository.ExportJobRepository;
import com.weather.simulation.repository.ObservedWeatherHistoryRepository;
import com.weather.simulation.repository.RawWeatherIngestionRepository;
import com.weather.simulation.repository.SimulationResultRepository;
import com.weather.simulation.repository.WeatherDataSourceRepository;
import com.weather.simulation.repository.support.IngestionFilter;
import com.weather.simulation.service.ExportGenerationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;

@Slf4j
@Service
@RequiredArgsConstructor
public class ExportGenerationServiceImpl implements ExportGenerationService {

    /** Độ dài tối đa của chi tiết lỗi lưu trong job. */
    private static final int MAX_ERROR_LENGTH = 500;
    /** Ngôn ngữ tiêu đề khi job không ghi locale. */
    private static final String DEFAULT_LOCALE = "vi";

    private final AppProperties props;
    private final ExportJobRepository jobRepository;
    private final ObservedWeatherHistoryRepository observedRepository;
    private final RawWeatherIngestionRepository ingestionRepository;
    private final SimulationResultRepository resultRepository;
    private final WeatherDataSourceRepository sourceRepository;
    private final RegionLookup regions;
    private final XlsxExportWriter writer;
    private final MessageSource messageSource;

    /** Ngữ cảnh ghi một file: ngôn ngữ, múi giờ, giới hạn dòng, tra tên vùng có cache. */
    private record Ctx(Locale locale, ZoneId zone, long maxRows, int window, Function<String, String> regionName) {
    }

    @Override
    @Async(AsyncConfig.EXPORT_EXECUTOR)
    public void generate(String jobId) {
        ExportJob job = jobRepository.findById(jobId).orElse(null);
        if (job == null || !jobRepository.markRunning(jobId, Instant.now())) {
            return;
        }
        AppProperties.Exports cfg = props.getExports();
        Path file = Paths.get(cfg.getDir()).toAbsolutePath().resolve(jobId + DataConstants.EXPORT_FILE_EXTENSION);
        ZoneId zone = ZoneId.of(cfg.getTimezone());
        Ctx ctx = new Ctx(Locale.forLanguageTag(job.getLocale() == null ? DEFAULT_LOCALE : job.getLocale()), zone,
                cfg.getMaxRows(), cfg.getRowWindowSize(), regionNames());
        try {
            XlsxExportWriter.Result result = switch (job.getDataset()) {
                case DataConstants.DATASET_OBSERVATIONS -> writeObservations(job, file, ctx);
                case DataConstants.DATASET_INGESTIONS -> writeIngestions(job, file, ctx);
                case DataConstants.DATASET_SIMULATION_RESULTS -> writeResults(job, file, ctx);
                default -> throw new IllegalArgumentException("Dataset không hỗ trợ: " + job.getDataset());
            };
            Instant done = Instant.now();
            boolean saved = jobRepository.markCompleted(jobId, file.toString(), fileName(job, zone), Files.size(file),
                    result.rows(), result.truncated(), done, done.plus(cfg.getRetention()));
            if (!saved) {
                Files.deleteIfExists(file);
            }
            log.info("Xuất {} ({}): {} dòng{}", jobId, job.getDataset(), result.rows(), result.truncated() ? " (cắt)" : "");
        } catch (IOException | RuntimeException e) {
            log.warn("Xuất {} lỗi: {}", jobId, e.toString());
            deleteQuietly(file);
            String detail = e.toString();
            jobRepository.markFailed(jobId, MessageKeys.EXPORT_FAILED,
                    detail.length() > MAX_ERROR_LENGTH ? detail.substring(0, MAX_ERROR_LENGTH) : detail, Instant.now());
        }
    }

    private XlsxExportWriter.Result writeObservations(ExportJob job, Path file, Ctx ctx) throws IOException {
        ExportJob.Filter f = job.getFilterCriteria();
        List<String> metrics = f.getMetrics();
        List<String> headers = new ArrayList<>(List.of(text(ctx, "export.column.time", ctx.zone().getId()),
                text(ctx, "export.column.regionCode"), text(ctx, "export.column.regionName"),
                text(ctx, "export.column.granularity"), text(ctx, "export.column.sourceCode")));
        metrics.forEach(m -> headers.add(text(ctx, "export.metric." + m)));
        try (Stream<ObservedWeatherHistory> rows = observedRepository.stream(f.getRegionCodes(),
                SimulationStatuses.GRANULARITY_HOURLY, f.getFrom(), f.getTo(), (int) Math.min(Integer.MAX_VALUE, ctx.maxRows() + 1))) {
            return writer.write(file, text(ctx, "export.sheet." + job.getDataset()), headers, rows.map(o -> {
                ObservedWeatherHistory.Meta meta = o.getMeta();
                String code = meta == null ? null : meta.getRegionCode();
                List<Object> row = new ArrayList<>();
                row.add(o.getObservedAt());
                row.add(code);
                row.add(code == null ? null : ctx.regionName().apply(code));
                row.add(meta == null ? null : meta.getGranularity());
                row.add(meta == null ? null : meta.getSourceCode());
                MetricValues m = o.getMetrics() == null ? MetricValues.EMPTY : o.getMetrics();
                metrics.forEach(k -> row.add(m.get(k)));
                return row.toArray();
            }).iterator(), ctx.zone(), ctx.maxRows(), ctx.window());
        }
    }

    private XlsxExportWriter.Result writeIngestions(ExportJob job, Path file, Ctx ctx) throws IOException {
        ExportJob.Filter f = job.getFilterCriteria();
        Map<String, String> sourceNames = new HashMap<>();
        sourceRepository.findAll().forEach(s -> sourceNames.put(s.getId(), s.getName()));
        List<String> headers = List.of(text(ctx, "export.column.collectedAt", ctx.zone().getId()),
                text(ctx, "export.column.sourceCode"), text(ctx, "export.column.sourceName"),
                text(ctx, "export.column.dataType"), text(ctx, "export.column.regionCode"),
                text(ctx, "export.column.regionName"), text(ctx, "export.column.status"),
                text(ctx, "export.column.processedAt", ctx.zone().getId()), text(ctx, "export.column.errorMessage"),
                text(ctx, "export.column.dataPath"));
        IngestionFilter filter = new IngestionFilter(f.getFrom(), f.getTo(), f.getRegionCodes(), null, null, null);
        try (Stream<RawWeatherIngestion> rows = ingestionRepository.stream(filter,
                (int) Math.min(Integer.MAX_VALUE, ctx.maxRows() + 1))) {
            return writer.write(file, text(ctx, "export.sheet." + job.getDataset()), headers, rows.map(i -> new Object[]{
                    i.getCollectedAt(), i.getSourceCode(), sourceNames.get(i.getSourceCode()), i.getDataType(),
                    i.getRegionCode(), i.getRegionCode() == null ? null : ctx.regionName().apply(i.getRegionCode()),
                    i.getStatus(), i.getProcessedAt(), i.getErrorMessage(), i.getDataPath()
            }).iterator(), ctx.zone(), ctx.maxRows(), ctx.window());
        }
    }

    private XlsxExportWriter.Result writeResults(ExportJob job, Path file, Ctx ctx) throws IOException {
        ExportJob.Filter f = job.getFilterCriteria();
        List<String> metrics = f.getMetrics();
        List<String> headers = new ArrayList<>(List.of(text(ctx, "export.column.time", ctx.zone().getId()),
                text(ctx, "export.column.regionCode"), text(ctx, "export.column.regionName"),
                text(ctx, "export.column.baselineSource")));
        for (String m : metrics) {
            String label = text(ctx, "export.metric." + m);
            headers.add(text(ctx, "export.column.baseline", label));
            headers.add(text(ctx, "export.column.predicted", label));
        }
        try (Stream<SimulationResult> rows = resultRepository.stream(f.getSessionId(), f.getRegionCodes(),
                (int) Math.min(Integer.MAX_VALUE, ctx.maxRows() + 1))) {
            return writer.write(file, text(ctx, "export.sheet." + job.getDataset()), headers, rows.map(r -> {
                List<Object> row = new ArrayList<>();
                row.add(r.getForecastHour());
                row.add(r.getRegionCode());
                row.add(ctx.regionName().apply(r.getRegionCode()));
                row.add(r.getBaselineSource());
                MetricValues base = r.getBaselineMetrics() == null ? MetricValues.EMPTY : r.getBaselineMetrics();
                MetricValues pred = r.getPredictedMetrics() == null ? MetricValues.EMPTY : r.getPredictedMetrics();
                for (String m : metrics) {
                    row.add(base.get(m));
                    row.add(pred.get(m));
                }
                return row.toArray();
            }).iterator(), ctx.zone(), ctx.maxRows(), ctx.window());
        }
    }

    /** Tra tên vùng có cache trong phạm vi một file (tỉnh đọc sẵn, xã đọc khi gặp). */
    private Function<String, String> regionNames() {
        Map<String, String> cache = new HashMap<>();
        regions.provinces().forEach((code, b) -> cache.put(code, b.getName()));
        return code -> cache.computeIfAbsent(code, c -> regions.names(List.of(c)).get(c));
    }

    private String text(Ctx ctx, String key, Object... args) {
        return messageSource.getMessage(key, args, key, ctx.locale());
    }

    /** weathertwin-&lt;dataset&gt;-&lt;yyyyMMdd-HHmm&gt;.xlsx theo thời điểm tạo yêu cầu (giờ địa phương). */
    private static String fileName(ExportJob job, ZoneId zone) {
        Instant created = job.getCreatedAt() == null ? Instant.now() : job.getCreatedAt();
        return DataConstants.EXPORT_FILE_PREFIX + job.getDataset().toLowerCase(Locale.ROOT).replace('_', '-') + "-"
                + DateTimeFormatter.ofPattern(DataConstants.EXPORT_FILE_TIME_PATTERN).withZone(zone).format(created)
                + DataConstants.EXPORT_FILE_EXTENSION;
    }

    private static void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // File tạm không xóa được: dọn ở lần cleanup sau không áp dụng (job FAILED), chỉ bỏ qua.
        }
    }
}
