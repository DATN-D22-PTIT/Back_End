package com.weather.service1.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service1.config.AppProperties;
import com.weather.service1.support.HazardStub;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Phân tích event list và GeoJSON đường đi của GDACS (định dạng thật, xem fixture {@link HazardStub}). */
class GdacsClientTest {

    private final GdacsClient client = new GdacsClient(RestClient.create(), new ObjectMapper(), new AppProperties());

    @Test
    void parsesEventList() {
        List<GdacsClient.Event> events = client.parseEvents(HazardStub.events());
        assertThat(events).hasSize(4);
        GdacsClient.Event active = events.get(0);
        assertThat(active.eventId()).isEqualTo(HazardStub.ACTIVE_ID);
        assertThat(active.episodeId()).isEqualTo(3);
        assertThat(active.name()).isEqualTo("TESTSTORM-26");
        assertThat(active.alertLevel()).isEqualTo("Orange");
        assertThat(active.current()).isTrue();
        assertThat(active.to()).isEqualTo(HazardStub.activeNow());
        assertThat(active.lat()).isEqualTo(16.0);
        assertThat(active.lon()).isEqualTo(113.0);
        assertThat(events.get(1).current()).isFalse();
        // Không có sự kiện (HTTP 204, thân rỗng).
        assertThat(client.parseEvents(null)).isEmpty();
        assertThat(client.parseEvents("")).isEmpty();
    }

    @Test
    void parsesTrackPastCurrentForecastAndCone() {
        GdacsClient.Track track = client.parseTrack(HazardStub.track(HazardStub.ACTIVE_ID));
        assertThat(track.points()).hasSize(8);
        Instant now = HazardStub.activeNow();
        assertThat(track.points().get(0).past()).isTrue();
        assertThat(track.points().get(0).windKmh()).isEqualTo(90.0);
        GdacsClient.Point current = track.current().orElseThrow();
        assertThat(current.time()).isEqualTo(now);
        assertThat(current.lat()).isEqualTo(16.0);
        assertThat(current.lon()).isEqualTo(113.0);
        assertThat(current.past()).isFalse();
        assertThat(track.points()).isSortedAccordingTo((a, b) -> a.time().compareTo(b.time()));
        assertThat(track.cone()).containsEntry("type", "Polygon");
        // Không có nón (bão đã tan).
        assertThat(client.parseTrack(HazardStub.track(HazardStub.ENDED_ID)).cone()).isNull();
    }
}
