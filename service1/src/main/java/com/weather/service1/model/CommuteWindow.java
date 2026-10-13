package com.weather.service1.model;

/**
 * Khung giờ đi làm / tan làm theo giờ địa phương, "HH:mm" (start < end). Là phần tử của user_preferences.commuteWindows,
 * đồng thời là khung giờ mặc định (app.advisory.commute.windows) và khung giờ truyền qua tham số commute.
 */
public record CommuteWindow(String start, String end) {
}
