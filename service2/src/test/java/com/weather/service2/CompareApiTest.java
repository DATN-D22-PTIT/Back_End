package com.weather.service2;

import com.weather.service2.support.AbstractIntegrationTest;
import com.weather.service2.support.GeoSeed;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Date;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** UC2.5. */
class CompareApiTest extends AbstractIntegrationTest {

    @BeforeEach
    void seed() {
        GeoSeed.seed(mongo);
        mongo.getCollection("observed_weather_history").deleteMany(new Document());
        seedYesterday();
    }

    private void seedYesterday() {
        LocalDate yesterday = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).minusDays(1);
        for (int h = 0; h < 3; h++) {
            ZonedDateTime time = yesterday.atTime(h, 0).atZone(ZoneId.of("Asia/Ho_Chi_Minh"));
            Document metrics = new Document("temp", 24.0 + h)
                    .append("humidity", 80.0)
                    .append("precipitation", 0.5)
                    .append("windSpeed", 3.0)
                    .append("windDirection", 90.0)
                    .append("pressure", 1009.0)
                    .append("cloudCover", 50.0)
                    .append("weatherCode", 3)
                    .append("isDay", true);
            Document meta = new Document("regionCode", GeoSeed.PROVINCE)
                    .append("granularity", "HOURLY")
                    .append("sourceCode", "OPEN_METEO");
            mongo.getCollection("observed_weather_history").insertOne(new Document("observedAt", Date.from(time.toInstant()))
                    .append("meta", meta)
                    .append("metrics", metrics));
        }
    }

    @Test
    void compare_co_du_lieu_tra_available_true_va_metrics() throws Exception {
        mvc.perform(get("/api/v1/forecast/compare-yesterday").param("locationId", GeoSeed.PROVINCE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.available").value(true))
                .andExpect(jsonPath("$.data.todayBasis").value("FORECAST"))
                .andExpect(jsonPath("$.data.metrics.length()").value(7))
                .andExpect(jsonPath("$.data.metrics[0].metric").value("TEMP_AVG"))
                .andExpect(jsonPath("$.data.metrics[0].trend").isNotEmpty());
    }
}
