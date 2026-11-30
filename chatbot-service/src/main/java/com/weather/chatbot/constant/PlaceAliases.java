package com.weather.chatbot.constant;

import java.util.Map;

/** Cách gọi thông dụng (không dấu, chữ thường) -> mã tỉnh. Tên tỉnh hiện hành và tỉnh cũ lấy từ database. */
public final class PlaceAliases {

    public record Alias(String name, String provinceCode) {
    }

    public static final Map<String, Alias> ALIASES = Map.ofEntries(
            alias("hanoi", "Hà Nội", "01"), alias("hn", "Hà Nội", "01"),
            alias("tp hcm", "TP. Hồ Chí Minh", "79"), alias("tphcm", "TP. Hồ Chí Minh", "79"),
            alias("hcm", "TP. Hồ Chí Minh", "79"), alias("ho chi minh", "TP. Hồ Chí Minh", "79"),
            alias("sai gon", "Sài Gòn", "79"), alias("saigon", "Sài Gòn", "79"),
            alias("vung tau", "Vũng Tàu", "79"), alias("da lat", "Đà Lạt", "68"), alias("nha trang", "Nha Trang", "56"),
            alias("sa pa", "Sa Pa", "15"), alias("sapa", "Sa Pa", "15"), alias("phu quoc", "Phú Quốc", "91"),
            alias("hoi an", "Hội An", "48"), alias("quy nhon", "Quy Nhơn", "52"), alias("pleiku", "Pleiku", "52"),
            alias("buon ma thuot", "Buôn Ma Thuột", "66"), alias("phan thiet", "Phan Thiết", "68"),
            alias("ha long", "Hạ Long", "22"), alias("thua thien hue", "Huế", "46"), alias("danang", "Đà Nẵng", "48"));

    private static Map.Entry<String, Alias> alias(String key, String name, String code) {
        return Map.entry(key, new Alias(name, code));
    }

    private PlaceAliases() {
    }
}
