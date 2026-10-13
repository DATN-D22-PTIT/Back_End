package com.weather.service1.support;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Phản hồi giả của các nguồn dự báo lưới / biển / lũ / bão cho {@link StubServer} (giá trị tất định, thời gian theo giờ hiện
 * tại):
 * <ul>
 *   <li>Open-Meteo hourly (16 biến của lưới): nhiệt độ 20 + lat % 10 + 0,1 × (số giờ kể từ giờ hiện tại), cảm giác + 2, ẩm 70 %,
 *       điểm sương nhiệt độ − 4, mưa 0,4 mm (xác suất 35 %), mây 40 %, gió 18 km/h hướng 90°, giật 30 km/h, khí áp 1008,5 hPa,
 *       tầm nhìn 24 km, UV 5, CAPE 1200 J/kg, mã 61, ban ngày;</li>
 *   <li>Open-Meteo Marine: sóng 0,6 m (điểm vĩ độ {@link #ROUGH_LAT}: 3,0 m từ giờ +3 tới +6, 4,5 m lúc +5), dòng chảy 3,6 km/h;</li>
 *   <li>Open-Meteo Flood: lịch sử 100..199 m³/s theo ngày trong năm; dự báo 120 m³/s, trạm vĩ độ {@link #FLOOD_LAT}: +1 ngày 195,
 *       +2 ngày 300 (tổ hợp ±20 %);</li>
 *   <li>GDACS: 4 sự kiện (bão {@link #ACTIVE_ID} đang vào Biển Đông, {@link #ENDED_ID} đã tan ở Vịnh Bắc Bộ, {@link #FAR_ID} ở
 *       Tây Thái Bình Dương ngoài hộp, {@link #OLD_ID} tan đã lâu).</li>
 * </ul>
 */
public final class HazardStub {

    /** Vĩ độ điểm ngoài khơi Huế (coast-46): sóng lớn. */
    public static final double ROUGH_LAT = 16.63;
    /** Vĩ độ trạm Hồng - Hà Nội: lưu lượng cao. */
    public static final double FLOOD_LAT = 20.875;
    public static final String ACTIVE_ID = "2000001";
    public static final String ENDED_ID = "2000002";
    public static final String FAR_ID = "2000003";
    public static final String OLD_ID = "2000004";

    private static final ZoneOffset VN = ZoneOffset.ofHours(7);
    private static final DateTimeFormatter LOCAL = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");
    private static final DateTimeFormatter GDACS_LIST = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    private static final DateTimeFormatter GDACS_TRACK = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");

    private HazardStub() {
    }

    // ------------------------------------------------------------------ Open-Meteo hourly (lưới)

    public static String hourly(Map<String, String> form, String[] lats, String[] lons) {
        int past = Integer.parseInt(form.getOrDefault("past_hours", "0"));
        int hours = past + Integer.parseInt(form.getOrDefault("forecast_hours", "24"));
        LocalDateTime start = LocalDateTime.now(VN).truncatedTo(ChronoUnit.HOURS).minusHours(past);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lats.length; i++) {
            double lat = Double.parseDouble(lats[i]);
            List<String> time = new ArrayList<>();
            List<String> temp = new ArrayList<>();
            List<String> feels = new ArrayList<>();
            List<String> dew = new ArrayList<>();
            for (int h = 0; h < hours; h++) {
                double v = r1(20 + lat % 10 + 0.1 * (h - past));
                time.add('"' + start.plusHours(h).format(LOCAL) + '"');
                temp.add(num(v));
                feels.add(num(r1(v + 2)));
                dew.add(num(r1(v - 4)));
            }
            sb.append(i > 0 ? "," : "").append("{\"latitude\":").append(lat).append(",\"longitude\":").append(lons[i])
                    .append(",\"utc_offset_seconds\":25200,\"timezone\":\"Asia/Ho_Chi_Minh\",\"hourly\":{")
                    .append("\"time\":[").append(String.join(",", time)).append("],")
                    .append(arr("temperature_2m", temp)).append(',')
                    .append(arr("apparent_temperature", feels)).append(',')
                    .append(arr("relative_humidity_2m", repeat("70", hours))).append(',')
                    .append(arr("dew_point_2m", dew)).append(',')
                    .append(arr("precipitation", repeat("0.40", hours))).append(',')
                    .append(arr("precipitation_probability", repeat("35", hours))).append(',')
                    .append(arr("cloud_cover", repeat("40", hours))).append(',')
                    .append(arr("wind_speed_10m", repeat("18.0", hours))).append(',')
                    .append(arr("wind_direction_10m", repeat("90", hours))).append(',')
                    .append(arr("wind_gusts_10m", repeat("30.0", hours))).append(',')
                    .append(arr("pressure_msl", repeat("1008.5", hours))).append(',')
                    .append(arr("visibility", repeat("24000.00", hours))).append(',')
                    .append(arr("uv_index", repeat("5.00", hours))).append(',')
                    .append(arr("cape", repeat("1200.0", hours))).append(',')
                    .append(arr("weather_code", repeat("61", hours))).append(',')
                    .append(arr("is_day", repeat("1", hours))).append("}}");
        }
        return lats.length == 1 ? sb.toString() : "[" + sb + "]";
    }

    // ------------------------------------------------------------------ Open-Meteo Marine

    public static String marine(Map<String, String> form) {
        String[] lats = form.getOrDefault("latitude", "").split(",");
        String[] lons = form.getOrDefault("longitude", "").split(",");
        int days = Integer.parseInt(form.getOrDefault("forecast_days", "7"));
        LocalDateTime start = LocalDate.now(VN).atStartOfDay();
        LocalDateTime currentHour = LocalDateTime.now(VN).truncatedTo(ChronoUnit.HOURS);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lats.length; i++) {
            double lat = Double.parseDouble(lats[i]);
            boolean rough = Math.abs(lat - ROUGH_LAT) < 1e-6;
            List<String> time = new ArrayList<>();
            List<String> wave = new ArrayList<>();
            for (int h = 0; h < days * 24; h++) {
                LocalDateTime t = start.plusHours(h);
                long offset = ChronoUnit.HOURS.between(currentHour, t);
                double w = rough && offset == 5 ? 4.5 : rough && offset >= 3 && offset <= 6 ? 3.0 : 0.6;
                time.add('"' + t.format(LOCAL) + '"');
                wave.add(num(w));
            }
            int n = days * 24;
            List<String> dates = new ArrayList<>();
            for (int d = 0; d < days; d++) {
                dates.add('"' + start.toLocalDate().plusDays(d).toString() + '"');
            }
            sb.append(i > 0 ? "," : "").append("{\"latitude\":").append(lat).append(",\"longitude\":").append(lons[i])
                    .append(",\"utc_offset_seconds\":25200,\"timezone\":\"Asia/Ho_Chi_Minh\",\"hourly\":{")
                    .append("\"time\":[").append(String.join(",", time)).append("],")
                    .append(arr("wave_height", wave)).append(',')
                    .append(arr("wave_direction", repeat("95", n))).append(',')
                    .append(arr("wave_period", repeat("5.5", n))).append(',')
                    .append(arr("wind_wave_height", repeat("0.30", n))).append(',')
                    .append(arr("swell_wave_height", repeat("0.40", n))).append(',')
                    .append(arr("swell_wave_direction", repeat("100", n))).append(',')
                    .append(arr("swell_wave_period", repeat("7.0", n))).append(',')
                    .append(arr("sea_surface_temperature", repeat("28.5", n))).append(',')
                    .append(arr("ocean_current_velocity", repeat("3.6", n))).append(',')
                    .append(arr("ocean_current_direction", repeat("200", n))).append(',')
                    .append(arr("sea_level_height_msl", repeat("0.35", n))).append("},")
                    .append("\"daily\":{\"time\":[").append(String.join(",", dates)).append("],")
                    .append(arr("wave_height_max", repeat(rough ? "4.5" : "0.8", days))).append(',')
                    .append(arr("wave_direction_dominant", repeat("95", days))).append(',')
                    .append(arr("wave_period_max", repeat("6.5", days))).append("}}");
        }
        return lats.length == 1 ? sb.toString() : "[" + sb + "]";
    }

    // ------------------------------------------------------------------ Open-Meteo Flood

    public static String flood(Map<String, String> q) {
        String[] lats = q.getOrDefault("latitude", "").split(",");
        String[] lons = q.getOrDefault("longitude", "").split(",");
        boolean history = q.containsKey("start_date");
        LocalDate from;
        LocalDate to;
        LocalDate today = LocalDate.now(VN);
        if (history) {
            from = LocalDate.parse(q.get("start_date"));
            to = LocalDate.parse(q.get("end_date"));
        } else {
            from = today.minusDays(Integer.parseInt(q.getOrDefault("past_days", "0")));
            to = today.plusDays(Integer.parseInt(q.getOrDefault("forecast_days", "7")) - 1L);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lats.length; i++) {
            double lat = Double.parseDouble(lats[i]);
            boolean high = Math.abs(lat - FLOOD_LAT) < 1e-6;
            List<String> dates = new ArrayList<>();
            List<String> discharge = new ArrayList<>();
            List<String> max = new ArrayList<>();
            List<String> min = new ArrayList<>();
            for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
                dates.add('"' + d.toString() + '"');
                double v;
                if (history) {
                    v = 100 + d.getDayOfYear() % 100;
                } else if (high && d.equals(today.plusDays(1))) {
                    v = 195;
                } else if (high && d.equals(today.plusDays(2))) {
                    v = 300;
                } else {
                    v = 120;
                }
                discharge.add(num(v));
                boolean forecast = !d.isBefore(today);
                max.add(forecast ? num(r1(v * 1.2)) : "null");
                min.add(forecast ? num(r1(v * 0.8)) : "null");
            }
            sb.append(i > 0 ? "," : "").append("{\"latitude\":").append(lat).append(",\"longitude\":").append(lons[i])
                    .append(",\"utc_offset_seconds\":25200,\"daily\":{\"time\":[").append(String.join(",", dates)).append("],")
                    .append(arr("river_discharge", discharge));
            if (!history) {
                sb.append(',').append(arr("river_discharge_max", max)).append(',').append(arr("river_discharge_min", min));
            }
            sb.append("}}");
        }
        return lats.length == 1 ? sb.toString() : "[" + sb + "]";
    }

    // ------------------------------------------------------------------ GDACS

    /** Mốc vị trí hiện tại của bão đang hoạt động: đầu giờ UTC chia hết cho 6 gần nhất trước now. */
    public static Instant activeNow() {
        Instant h = Instant.now().truncatedTo(ChronoUnit.HOURS);
        return h.minus(h.atZone(ZoneOffset.UTC).getHour() % 6, ChronoUnit.HOURS);
    }

    public static String events() {
        Instant now = activeNow();
        return "{\"type\":\"FeatureCollection\",\"features\":["
                + event(ACTIVE_ID, 3, "TESTSTORM-26", "Orange", true, now.minus(3, ChronoUnit.DAYS), now, 113.0, 16.0) + ","
                + event(ENDED_ID, 7, "OLDNARRA-26", "Green", false, now.minus(5, ChronoUnit.DAYS),
                now.minus(2, ChronoUnit.DAYS), 109.6, 20.0) + ","
                + event(FAR_ID, 2, "FARAWAY-26", "Green", true, now.minus(1, ChronoUnit.DAYS), now, 164.0, 15.3) + ","
                + event(OLD_ID, 9, "ANCIENT-26", "Green", false, now.minus(30, ChronoUnit.DAYS),
                now.minus(20, ChronoUnit.DAYS), 110.0, 18.0) + "]}";
    }

    private static String event(String id, int episode, String name, String alert, boolean current, Instant from, Instant to,
                                double lon, double lat) {
        return String.format(Locale.ROOT, "{\"type\":\"Feature\",\"geometry\":{\"type\":\"Point\",\"coordinates\":[%s,%s]},"
                        + "\"properties\":{\"eventtype\":\"TC\",\"eventid\":%s,\"episodeid\":%d,\"eventname\":\"%s\","
                        + "\"name\":\"Tropical Cyclone %s\",\"htmldescription\":\"%s Tropical Cyclone %s\",\"alertlevel\":\"%s\","
                        + "\"iscurrent\":\"%s\",\"fromdate\":\"%s\",\"todate\":\"%s\",\"severitydata\":{\"severity\":120.0,"
                        + "\"severityunit\":\"km/h\"}}}",
                lon, lat, id, episode, name, name, alert, name, alert, current, GDACS_LIST.format(from.atZone(ZoneOffset.UTC)),
                GDACS_LIST.format(to.atZone(ZoneOffset.UTC)));
    }

    /** GeoJSON của một lượt (như datareport/resources/TC/.../geojson_&lt;id&gt;_&lt;episode&gt;.geojson); id lạ -> null. */
    public static String track(String id) {
        Instant now = activeNow();
        List<String> f = new ArrayList<>();
        f.add("{\"type\":\"Feature\",\"geometry\":{\"type\":\"Point\",\"coordinates\":[113.0,16.0]},"
                + "\"properties\":{\"Class\":\"Point_Centroid\",\"polygonlabel\":\"Centroid\"}}");
        switch (id) {
            case ACTIVE_ID -> {
                // Quá khứ từ phía đông, vị trí hiện tại 16,0°N 113,0°E (gần Hoàng Sa), dự báo đi vào bờ biển Đà Nẵng - Huế.
                f.add(point(0, now.minus(18, ChronoUnit.HOURS), 15.2, 117.0, 90, true));
                f.add(point(1, now.minus(12, ChronoUnit.HOURS), 15.5, 115.6, 100, true));
                f.add(point(2, now.minus(6, ChronoUnit.HOURS), 15.8, 114.3, 110, true));
                f.add(point(3, now, 16.0, 113.0, 120, false));
                f.add(point(4, now.plus(12, ChronoUnit.HOURS), 16.2, 111.5, 130, false));
                f.add(point(5, now.plus(24, ChronoUnit.HOURS), 16.3, 110.0, 140, false));
                f.add(point(6, now.plus(36, ChronoUnit.HOURS), 16.3, 108.8, 120, false));
                f.add(point(7, now.plus(48, ChronoUnit.HOURS), 16.5, 107.3, 70, false));
                f.add("{\"type\":\"Feature\",\"geometry\":{\"type\":\"Polygon\",\"coordinates\":[[[113.0,15.6],[107.0,15.8],"
                        + "[107.0,17.2],[113.0,16.4],[113.0,15.6]]]},\"properties\":{\"Class\":\"Poly_Cones\","
                        + "\"polygonlabel\":\"Uncertainty Cones\"}}");
            }
            case ENDED_ID -> {
                Instant end = now.minus(2, ChronoUnit.DAYS);
                f.add(point(0, end.minus(12, ChronoUnit.HOURS), 19.5, 108.2, 74, true));
                f.add(point(1, end.minus(6, ChronoUnit.HOURS), 19.8, 108.9, 65, true));
                f.add(point(2, end, 20.0, 109.6, 46, false));
                f.add(point(3, end.plus(12, ChronoUnit.HOURS), 20.9, 110.3, 37, false));
            }
            case FAR_ID -> {
                f.add(point(0, now.minus(6, ChronoUnit.HOURS), 14.7, 164.5, 90, true));
                f.add(point(1, now, 15.3, 164.0, 92, false));
                f.add(point(2, now.plus(24, ChronoUnit.HOURS), 16.8, 160.8, 130, false));
            }
            default -> {
                return null;
            }
        }
        return "{\"type\":\"FeatureCollection\",\"features\":[" + String.join(",", f) + "]}";
    }

    private static String point(int index, Instant time, double lat, double lon, double wind, boolean past) {
        String label = past ? "previous position" : DateTimeFormatter.ofPattern("dd/MM HH:mm 'UTC'").format(time.atZone(ZoneOffset.UTC));
        return String.format(Locale.ROOT, "{\"type\":\"Feature\",\"geometry\":{\"type\":\"Point\",\"coordinates\":[%s,%s]},"
                        + "\"properties\":{\"Class\":\"Point_%d\",\"polygonlabel\":\"%s\",\"latitude\":\"%s\",\"longitude\":\"%s\","
                        + "\"windspeed\":\"%s\",\"windgusts\":\"%s\",\"pressure\":\"0\",\"trackdate\":\"%s\","
                        + "\"stormstatus\":\"Tropical Storm\"}}",
                lon, lat, index, label, lat, lon, wind, wind * 1.25, GDACS_TRACK.format(time.atZone(ZoneOffset.UTC)));
    }

    // ------------------------------------------------------------------ tiện ích

    private static String arr(String name, List<String> values) {
        return "\"" + name + "\":[" + String.join(",", values) + "]";
    }

    private static List<String> repeat(String value, int times) {
        return java.util.Collections.nCopies(times, value);
    }

    private static String num(double v) {
        return String.format(Locale.ROOT, "%s", v);
    }

    private static double r1(double v) {
        return Math.round(v * 10) / 10.0;
    }
}
