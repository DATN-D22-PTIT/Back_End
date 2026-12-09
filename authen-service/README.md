# authen-service – Xác thực, tài khoản, quản trị người dùng, nhật ký

Port 8084, Eureka `AUTHEN-SERVICE`, MongoDB `weather_auth_db` (`AUTH_MONGODB_URI`). Mô tả đầy đủ (đăng ký / đăng nhập / OTP /
SSO, quản trị người dùng, nhật ký, mã lỗi token): README gốc của repo (mục "authen-service: ..." và "Mã lỗi xác thực"). File này
ghi phần lịch sử hoạt động của chính người dùng (UC6.6) và đăng nhập Google từ app mobile.

## Chống dò mật khẩu và OTP (9/12)

- `POST /api/v1/auth/login`: sai mật khẩu **5 lần liên tiếp** (`app.login.max-failed-attempts`) thì khóa đăng nhập bằng mật khẩu
  **15 phút** (`app.login.lock-seconds`): lần sai thứ 5 và mọi lần đăng nhập (kể cả đúng mật khẩu) trong thời gian khóa trả
  **429** `auth.login.tooManyAttempts` ("thử lại sau {n} phút"), như giới hạn OTP. Đăng nhập đúng thì bộ đếm về 0. Bộ đếm /
  thời điểm khóa lưu ở `user_credentials.failedAttempts` / `lockedUntil`. Đăng nhập SSO / OTP không bị ảnh hưởng.
- `POST /api/v1/auth/otp/send`: chỉ trả `devOtp` khi `SMS_PROVIDER=console` **và** `SMS_EXPOSE_OTP=true` (mặc định tắt từ 9/12;
  `.run/` của IntelliJ và test bật sẵn). Production phải dùng `SMS_PROVIDER=twilio`.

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

## Đăng nhập Google từ app mobile – `POST /api/v1/auth/oauth2/google/token`

Web dùng luồng chuyển hướng (`/oauth2/authorization/google`); app mobile dùng Google Sign-In native trên thiết bị rồi gửi
**Google ID token** lên endpoint này. Public (không cần access token).

| | |
|---|---|
| Request | `{ "idToken": "<Google ID token>" }` (thiếu / rỗng -> 400 `error.validation`, `errors.idToken` = thông báo `auth.google.idTokenRequired`) |
| Thành công | 200 `auth.login.success`, `data` giống `POST /login`: `{ accessToken, refreshToken, tokenType, expiresIn, user }` |
| Token hết hạn | **403** `auth.google.idTokenExpired`: chữ ký, `iss`, `aud` đều đúng nhưng quá `exp` (lệch đồng hồ cho phép `app.google-id-token.clock-skew`, 60s); app lấy ID token mới từ Google rồi gọi lại. Ghi nhật ký `LOGIN` thất bại |
| Token sai | 401 `auth.google.idTokenInvalid`: sai định dạng / chữ ký, `iss` không phải Google, `aud` không thuộc client ID được phép (kể cả khi đồng thời hết hạn). Ghi nhật ký `LOGIN` thất bại |
| Tài khoản bị khóa | 401 `auth.account.locked` |
| Chưa cấu hình | 503 `auth.google.notConfigured` (chưa có client ID nào) |
| Không tải được khóa của Google | 503 `auth.google.unavailable` |

Xử lý (`GoogleTokenLoginServiceImpl`):
1. `client/GoogleIdTokenClient` kiểm tra chữ ký theo JWK Set của Google (`app.google-id-token.jwk-set-uri`, NimbusJwtDecoder tự
   cache), `iss` (`https://accounts.google.com` / `accounts.google.com`), `aud`, `exp` / `iat`, `sub`.
2. `security/OAuth2ProfileExtractor` chuẩn hóa claim (`sub`, `email`, `email_verified`, `name`, `picture`) như luồng web.
3. `SocialLoginService.login`: liên kết theo (GOOGLE, `sub`) nếu đã có; email đã xác thực trùng tài khoản có sẵn -> liên kết vào
   tài khoản đó; chưa có -> tạo tài khoản `USER`; ghi nhật ký `LOGIN` (+ `REGISTER` khi tạo mới). Cùng một Gmail đăng nhập trên
   web và mobile vào **cùng một tài khoản** (cùng `sub`).

Cấu hình `app.google-id-token.*` (`config/AppProperties.GoogleIdToken`, cả hai bản `application.yml`):

| Khóa | Mặc định | Ý nghĩa |
|---|---|---|
| `allowed-audiences` | `${GOOGLE_ALLOWED_AUDIENCES:}` | Client ID được chấp nhận làm `aud`, phân cách bằng dấu phẩy. Trống -> dùng client Web (`GOOGLE_CLIENT_ID`) |
| `jwk-set-uri` | `https://www.googleapis.com/oauth2/v3/certs` | Khóa công khai của Google |
| `issuers` | `https://accounts.google.com`, `accounts.google.com` | `iss` hợp lệ |
| `clock-skew` | `60s` | Lệch đồng hồ cho phép |
| `connect-timeout` / `read-timeout` | `3s` / `5s` | Tải JWK Set |

`aud` của ID token: Android (Credential Manager / Google Sign-In với `serverClientId` = **client Web**) -> client Web; iOS
(GoogleSignIn) -> client **iOS**. Vì vậy chỉ dùng Android thì để trống `GOOGLE_ALLOWED_AUDIENCES` (đã có client Web); có app iOS thì
đặt `GOOGLE_ALLOWED_AUDIENCES=<client Web>,<client iOS>`.

## Test

`mvn -q -B clean test -pl authen-service` – cần MongoDB `localhost:27017` (DB tạm `wf_test_*`, tự xóa).
Đăng nhập Google từ mobile: `GoogleTokenLoginIntegrationTest` ký ID token RSA thật và phục vụ JWK Set bằng HTTP stub cục bộ
(hợp lệ Web / iOS, đăng nhập lại cùng tài khoản, liên kết theo email, hết hạn -> 403, sai aud / iss / chữ ký / định dạng -> 401,
thiếu token, tài khoản bị khóa, nhật ký); `GoogleTokenLoginNotConfiguredTest`, `GoogleTokenLoginUnavailableTest`: hai trường hợp 503.
