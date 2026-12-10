package com.weather.simulation.dto.response;

import java.time.Instant;
import java.util.List;

/** Các đợt thời tiết có thật mô phỏng được, mới nhất trước, và khoảng độ mạnh cho phép. */
public record EventCatalogResponse(Strength strength, List<Event> items) {

    public record Strength(double min, double max) {
    }

    public record Event(String id, String type, Instant start, Instant end, int hours) {
    }
}
