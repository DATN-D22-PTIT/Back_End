package com.weather.simulation.dto.response;

/** Đợt thời tiết và độ mạnh khối khí của một kịch bản / phiên (null = kịch bản tự đặt thông số). */
public record EventForcingResponse(String eventId, String type, Double strength) {
}
