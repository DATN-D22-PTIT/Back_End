# authen-service – Xác thực, tài khoản, quản trị người dùng, nhật ký

Port 8084, Eureka `AUTHEN-SERVICE`, MongoDB `weather_auth_db` (`AUTH_MONGODB_URI`). Mô tả đầy đủ (đăng ký / đăng nhập / OTP /
SSO, quản trị người dùng, nhật ký, mã lỗi token): README gốc của repo (mục "authen-service: ..." và "Mã lỗi xác thực"). File này
ghi phần lịch sử hoạt động của chính người dùng (UC6.6).

## Lịch sử hoạt động của tôi (UC6.6) – `GET /api/v1/auth/me/audit-logs`

Bắt buộc access token (thiếu / sai -> 401 `error.unauthorized`, hết hạn -> 403 `auth.token.expired`). Chỉ trả nhật ký
`audit_logs` do **chính người gọi** thực hiện (`userId` = subject của token), mới nhất trước; dùng chung bộ lọc / phân trang với
`GET /api/v1/auth/admin/audit-logs` (`AuditLogRepositoryCustom.search`).

| Tham số | Ý nghĩa |
|---|---|
| `action` | Một giá trị `AuditAction` (LOGIN, LOGOUT, REGISTER, PROFILE_UPDATE, PASSWORD_CHANGE, ...); sai -> 400 `error.param.invalid` |
| `from`, `to` | ISO-8601 (`2026-10-09T08:00:00Z`, có offset hoặc giờ địa phương) hoặc ngày `2026-10-09` theo giờ Việt Nam (from = đầu ngày, to = cuối ngày); sai -> 400 `admin.date.invalid`, from sau to -> 400 `admin.date.range` |
| `page`, `size` | page từ 0; size mặc định / tối đa theo `app.admin.default-page-size` / `max-page-size` |

Kết quả: `{ items: [{ id, userId, userName, action, targetEntity, targetId, targetName, result, errorCode, before, after,
ipAddress, userAgent, createdAt }], page, size, total }`. Tham số `userId` / `q` / `result` của trang quản trị bị bỏ qua (không
xem được nhật ký của người khác).

## Test

`mvn -q -B clean test -pl authen-service` – cần MongoDB `localhost:27017` (DB tạm `wf_test_*`, tự xóa).
