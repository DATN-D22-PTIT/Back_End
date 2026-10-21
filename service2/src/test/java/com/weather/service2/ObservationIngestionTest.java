package com.weather.service2;

import com.weather.service2.client.OpenMeteoForecastClient;
import com.weather.service2.service.ObservationIngestionService;
import com.weather.service2.support.AbstractIntegrationTest;
import com.weather.service2.support.GeoSeed;
import com.weather.service2.support.ObservationWindow;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** UC2.5 - job nạp quan trắc vào observed_weather_history (ghi đè các giờ đã lưu, không tạo bản trùng). */
class ObservationIngestionTest extends AbstractIntegrationTest {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired
    private ObservationIngestionService ingestion;

    @BeforeEach
    void seed() {
        GeoSeed.seed(mongo);
        mongo.getCollection("observed_weather_history").deleteMany(new Document());
    }

    @Test
    void ingest_tao_quan_trac_va_chay_lai_ghi_de_khong_trung() {
        int first = ingestion.ingestRecent();
        // Mặc định nạp lại 2 ngày trước + hôm nay = 72 giờ cho tỉnh duy nhất của GeoSeed (00:00-07:00 giờ VN: Archive chỉ
        // nhận tới ngày UTC nên 48 giờ).
        assertThat(first).isEqualTo(ObservationWindow.backfillHours());
        long count = mongo.getCollection("observed_weather_history").countDocuments();
        assertThat(count).isEqualTo(first);
        assertThat(List.of(STUB.lastArchiveQuery.get("hourly").split(",")))
                .containsExactlyElementsOf(OpenMeteoForecastClient.ARCHIVE_VARIABLES);

        int second = ingestion.ingestRecent();
        assertThat(second).isEqualTo(first);
        assertThat(mongo.getCollection("observed_weather_history").countDocuments()).isEqualTo(count);
    }

    @Test
    void ban_ghi_phien_ban_cu_ap_suat_mat_dat_bi_ghi_de_bang_ap_suat_muc_bien() {
        Instant hour = LocalDate.now(VN).minusDays(1).atTime(5, 0).atZone(VN).toInstant();
        mongo.getCollection("observed_weather_history").insertOne(new Document("observedAt", Date.from(hour))
                .append("meta", new Document("regionCode", GeoSeed.PROVINCE).append("granularity", "HOURLY")
                        .append("sourceCode", "OPEN_METEO"))
                .append("metrics", new Document("temp", 24.0).append("pressure", 850.0)));

        ingestion.ingestRecent();

        List<Document> atHour = mongo.getCollection("observed_weather_history")
                .find(new Document("meta.regionCode", GeoSeed.PROVINCE).append("observedAt", Date.from(hour)))
                .into(new java.util.ArrayList<>());
        assertThat(atHour).hasSize(1);
        Document doc = atHour.get(0);
        Document metrics = doc.get("metrics", Document.class);
        assertThat(doc.getInteger("metricsVersion")).isEqualTo(2);
        assertThat(metrics.getDouble("pressure")).isEqualTo(1011.0);
        assertThat(metrics.getDouble("surfacePressure")).isEqualTo(1008.0);
        assertThat(metrics.getDouble("dewPoint")).isEqualTo(20.0);
        assertThat(metrics.getDouble("cloudBase")).isNotNull();
        assertThat(mongo.getCollection("observed_weather_history").countDocuments()).isEqualTo(ObservationWindow.backfillHours());
    }
}
