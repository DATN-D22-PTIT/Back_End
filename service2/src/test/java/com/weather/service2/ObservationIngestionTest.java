package com.weather.service2;

import com.weather.service2.service.ObservationIngestionService;
import com.weather.service2.support.AbstractIntegrationTest;
import com.weather.service2.support.GeoSeed;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;

/** UC2.5 - job nạp quan trắc vào observed_weather_history. */
class ObservationIngestionTest extends AbstractIntegrationTest {

    @Autowired
    private ObservationIngestionService ingestion;

    @BeforeEach
    void seed() {
        GeoSeed.seed(mongo);
        mongo.getCollection("observed_weather_history").deleteMany(new Document());
    }

    @Test
    void ingest_tao_quan_trac_va_chay_lai_khong_trung() {
        int first = ingestion.ingestRecent();
        assertThat(first).isGreaterThan(0);
        long count = mongo.getCollection("observed_weather_history").countDocuments();
        assertThat(count).isEqualTo(first);

        int second = ingestion.ingestRecent();
        assertThat(second).isZero();
        assertThat(mongo.getCollection("observed_weather_history").countDocuments()).isEqualTo(count);
    }
}
