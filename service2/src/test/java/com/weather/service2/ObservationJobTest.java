package com.weather.service2;

import com.weather.service2.config.AppProperties;
import com.weather.service2.scheduler.ObservationScheduler;
import com.weather.service2.service.ObservationIngestionService;
import com.weather.service2.support.AbstractIntegrationTest;
import com.weather.service2.support.GeoSeed;
import com.weather.service2.support.ObservationWindow;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Job quan trắc theo lịch: bỏ qua khi nguồn OPEN_METEO_ARCHIVE INACTIVE (không khóa, không ghi gì); chạy thì tạo nguồn nếu
 * chưa có (ACTIVE + lastSyncAt), ghi một bản raw_weather_ingestions; nguồn lỗi -> FAILED + ERROR, nhưng INACTIVE giữ nguyên.
 */
class ObservationJobTest extends AbstractIntegrationTest {

    @Autowired
    private ObservationScheduler scheduler;

    @Autowired
    private ObservationIngestionService ingestion;

    @Autowired
    private AppProperties props;

    @BeforeEach
    void seed() {
        STUB.fail = false;
        GeoSeed.seed(mongo);
        for (String c : List.of("job_locks", "raw_weather_ingestions", "weather_data_sources", "observed_weather_history")) {
            mongo.getCollection(c).deleteMany(new Document());
        }
        // Context test tắt job theo lịch; bật tạm để gọi trực tiếp scheduler.observe().
        props.getForecast().setObservationEnabled(true);
    }

    @AfterEach
    void reset() {
        props.getForecast().setObservationEnabled(false);
        STUB.fail = false;
    }

    private void insertSource(String status, Instant lastSyncAt) {
        mongo.getCollection("weather_data_sources").insertOne(new Document("_id", "OPEN_METEO_ARCHIVE")
                .append("name", "Open-Meteo Historical (ERA5)").append("type", "EXTERNAL_API")
                .append("connectionMethod", "REST").append("status", status)
                .append("lastSyncAt", lastSyncAt == null ? null : Date.from(lastSyncAt))
                .append("createdAt", new Date()));
    }

    private Document source() {
        return mongo.getCollection("weather_data_sources").find(new Document("_id", "OPEN_METEO_ARCHIVE")).first();
    }

    @Test
    void nguon_inactive_bo_qua_luot_theo_lich_khong_khoa_khong_ghi() {
        insertSource("INACTIVE", null);
        int archiveCalls = STUB.archiveCalls.get();

        scheduler.observe();

        assertThat(STUB.archiveCalls.get()).isEqualTo(archiveCalls);
        assertThat(mongo.getCollection("job_locks").countDocuments()).isZero();
        assertThat(mongo.getCollection("raw_weather_ingestions").countDocuments()).isZero();
        assertThat(mongo.getCollection("observed_weather_history").countDocuments()).isZero();
        assertThat(source().getString("status")).isEqualTo("INACTIVE");
        assertThat(source().get("lastSyncAt")).isNull();
    }

    @Test
    void chua_co_nguon_chay_theo_lich_tao_nguon_active_va_ghi_nhat_ky() {
        scheduler.observe();

        assertThat(mongo.getCollection("job_locks").countDocuments(new Document("job", "forecast-observation")))
                .isEqualTo(1);
        Document src = source();
        assertThat(src.getString("status")).isEqualTo("ACTIVE");
        assertThat(src.getString("name")).isEqualTo("Open-Meteo Historical (ERA5)");
        assertThat(src.getString("type")).isEqualTo("EXTERNAL_API");
        assertThat(src.getString("connectionMethod")).isEqualTo("REST");
        assertThat(src.getString("endpointUrl")).isEqualTo(STUB.baseUrl() + "/om/v1/archive");
        assertThat(src.getString("coverageArea")).isEqualTo("Toàn cầu");
        assertThat(src.getDate("lastSyncAt")).isNotNull();
        assertThat(src.getDate("createdAt")).isNotNull();
        assertThat(src.getDate("updatedAt")).isNotNull();

        List<Document> rows = mongo.getCollection("raw_weather_ingestions").find().into(new java.util.ArrayList<>());
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getString("sourceCode")).isEqualTo("OPEN_METEO_ARCHIVE");
        assertThat(rows.get(0).getString("status")).isEqualTo("PROCESSED");
        assertThat(mongo.getCollection("observed_weather_history")
                .countDocuments(new Document("meta.sourceCode", "OPEN_METEO_ARCHIVE"))).isEqualTo(ObservationWindow.backfillHours());
    }

    @Test
    void nguon_loi_ghi_failed_va_error_nhung_khong_doi_inactive() {
        insertSource("ACTIVE", null);
        STUB.fail = true;
        assertThat(ingestion.ingestRecent()).isZero();

        Document row = mongo.getCollection("raw_weather_ingestions").find().first();
        assertThat(row.getString("status")).isEqualTo("FAILED");
        assertThat(row.getString("errorMessage")).startsWith(GeoSeed.PROVINCE + ": ").hasSizeLessThanOrEqualTo(500);
        assertThat(source().getString("status")).isEqualTo("ERROR");
        assertThat(source().get("lastSyncAt")).isNull();

        // Quản trị viên tắt nguồn: lượt lỗi sau đó không ghi đè INACTIVE.
        mongo.getCollection("weather_data_sources").updateOne(new Document("_id", "OPEN_METEO_ARCHIVE"),
                new Document("$set", new Document("status", "INACTIVE")));
        ingestion.ingestRecent();
        assertThat(source().getString("status")).isEqualTo("INACTIVE");
        assertThat(mongo.getCollection("raw_weather_ingestions").countDocuments(new Document("status", "FAILED")))
                .isEqualTo(2);

        // Nguồn khôi phục, lượt thành công vẫn giữ INACTIVE nhưng cập nhật lastSyncAt.
        STUB.fail = false;
        ingestion.ingestRecent();
        assertThat(source().getString("status")).isEqualTo("INACTIVE");
        assertThat(source().getDate("lastSyncAt")).isNotNull();
    }

    @Test
    void dut_quang_nap_bu_tu_ngay_quan_trac_cuoi_toi_da_catch_up_days() {
        ZoneId zone = ZoneId.of("Asia/Ho_Chi_Minh");
        LocalDate today = LocalDate.now(zone);
        // Hệ thống tắt 10 ngày: quan trắc cuối lúc 03:00 của 10 ngày trước -> nạp lại từ đầu ngày đó tới hết hôm nay.
        insertObservation(today.minusDays(10).atTime(3, 0).atZone(zone).toInstant());

        ingestion.ingestRecent();

        assertThat(countFor(GeoSeed.PROVINCE)).isEqualTo(ObservationWindow.hoursFrom(today.minusDays(10)));
        String from = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH'Z'").withZone(ZoneOffset.UTC)
                .format(today.minusDays(10).atStartOfDay(zone).toInstant());
        assertThat(mongo.getCollection("raw_weather_ingestions").find().first().getString("dataPath")).contains(from);

        // Đứt quãng 60 ngày: chỉ nạp bù tối đa observation-catch-up-days ngày (bản ghi cũ 60 ngày trước vẫn giữ).
        mongo.getCollection("observed_weather_history").deleteMany(new Document());
        insertObservation(today.minusDays(60).atTime(3, 0).atZone(zone).toInstant());
        ingestion.ingestRecent();
        int days = props.getForecast().getObservationCatchUpDays();
        assertThat(countFor(GeoSeed.PROVINCE)).isEqualTo(ObservationWindow.hoursFrom(today.minusDays(days)) + 1L);
    }

    private void insertObservation(Instant at) {
        mongo.getCollection("observed_weather_history").insertOne(new Document("observedAt", Date.from(at))
                .append("meta", new Document("regionCode", GeoSeed.PROVINCE).append("granularity", "HOURLY")
                        .append("sourceCode", "OPEN_METEO_ARCHIVE"))
                .append("metrics", new Document("temp", 24.0)).append("metricsVersion", 2));
    }

    private long countFor(String regionCode) {
        return mongo.getCollection("observed_weather_history").countDocuments(new Document("meta.regionCode", regionCode));
    }

    @Test
    void ban_ghi_cu_gan_open_meteo_van_doc_duoc_va_bi_ghi_de() {
        // Bản ghi cũ (trước khi đổi mã nguồn) mang OPEN_METEO: đối chiếu vẫn đọc, lượt nạp ghi đè đúng giờ đó.
        Instant hour = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).minusDays(1).atTime(3, 0)
                .atZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();
        mongo.getCollection("observed_weather_history").insertOne(new Document("observedAt", Date.from(hour))
                .append("meta", new Document("regionCode", GeoSeed.PROVINCE).append("granularity", "HOURLY")
                        .append("sourceCode", "OPEN_METEO"))
                .append("metrics", new Document("temp", 24.0)).append("metricsVersion", 2));

        ingestion.ingestRecent();

        List<Document> atHour = mongo.getCollection("observed_weather_history")
                .find(new Document("meta.regionCode", GeoSeed.PROVINCE).append("observedAt", Date.from(hour)))
                .into(new java.util.ArrayList<>());
        assertThat(atHour).hasSize(1);
        assertThat(atHour.get(0).get("meta", Document.class).getString("sourceCode")).isEqualTo("OPEN_METEO_ARCHIVE");
    }
}
