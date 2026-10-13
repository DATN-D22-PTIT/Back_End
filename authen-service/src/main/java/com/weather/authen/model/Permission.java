package com.weather.authen.model;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * Ma trận quyền tĩnh (vai trò -> chức năng), khớp những gì FE / BE thực sự phân quyền:
 * <ul>
 *   <li>Bản đồ, dự báo: ai cũng xem được (kể cả khách); lưu vị trí cần đăng nhập.</li>
 *   <li>Địa điểm yêu thích (/api/v1/geo/favorites), thông báo: cần đăng nhập.</li>
 *   <li>Mô phỏng, Dữ liệu & AI: RESEARCHER, ADMIN (route FE RequireAccess); thêm / sửa model AI và nguồn dữ liệu:
 *       chỉ ADMIN.</li>
 *   <li>Quản trị (/api/v1/auth/admin/**), gửi thông báo hệ thống: chỉ ADMIN.</li>
 * </ul>
 * {@code key} là mã cố định FE dùng để dịch nhãn, {@code group} là nhóm hiển thị, {@code guest} = khách (chưa đăng nhập)
 * cũng dùng được. Đổi quyền thực tế thì sửa cả nơi kiểm tra (FE navigation / route, SecurityConfig, service) và bảng này.
 */
public enum Permission {
    MAP_VIEW("map.view", Group.MAP_FORECAST, true, Role.USER, Role.RESEARCHER, Role.ADMIN),
    FORECAST_LOCATION("forecast.location", Group.MAP_FORECAST, false, Role.USER, Role.RESEARCHER, Role.ADMIN),
    FAVORITE_MANAGE("favorite.manage", Group.PERSONAL, false, Role.USER, Role.RESEARCHER, Role.ADMIN),
    NOTIFICATION_RECEIVE("notification.receive", Group.PERSONAL, false, Role.USER, Role.RESEARCHER, Role.ADMIN),
    SIM_RUN("sim.run", Group.SIMULATION, false, Role.RESEARCHER, Role.ADMIN),
    SIM_COMPARE("sim.compare", Group.SIMULATION, false, Role.RESEARCHER, Role.ADMIN),
    DATA_VIEW("data.view", Group.DATA_AI, false, Role.RESEARCHER, Role.ADMIN),
    DATA_EXPORT("data.export", Group.DATA_AI, false, Role.RESEARCHER, Role.ADMIN),
    MODEL_VIEW("model.view", Group.DATA_AI, false, Role.RESEARCHER, Role.ADMIN),
    MODEL_MANAGE("model.manage", Group.DATA_AI, false, Role.ADMIN),
    USER_MANAGE("user.manage", Group.ADMIN, false, Role.ADMIN),
    AUDIT_ALL("audit.all", Group.ADMIN, false, Role.ADMIN),
    NOTIFICATION_BROADCAST("notification.broadcast", Group.ADMIN, false, Role.ADMIN);

    private final String key;
    private final String group;
    private final boolean guest;
    private final Set<Role> roles;

    Permission(String key, String group, boolean guest, Role... roles) {
        this.key = key;
        this.group = group;
        this.guest = guest;
        this.roles = Set.of(roles);
    }

    public String getKey() {
        return key;
    }

    public String getGroup() {
        return group;
    }

    public boolean isGuest() {
        return guest;
    }

    public boolean grantedTo(Role role) {
        return roles.contains(role);
    }

    /** Mã quyền của một vai trò theo thứ tự khai báo. */
    public static List<String> keysOf(Role role) {
        return Arrays.stream(values()).filter(p -> p.grantedTo(role)).map(Permission::getKey).toList();
    }

    /** Mã nhóm quyền (FE dịch nhãn theo mã). */
    private static final class Group {
        static final String MAP_FORECAST = "mapForecast";
        static final String PERSONAL = "personal";
        static final String SIMULATION = "simulation";
        static final String DATA_AI = "dataAi";
        static final String ADMIN = "admin";

        private Group() {
        }
    }
}
