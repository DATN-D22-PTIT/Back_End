/* =====================================================================
   WEATHER FORECAST - DATABASE XÁC THỰC (authen-service)
   SQL Server 2019+  |  Chạy bằng SSMS hoặc:
     sqlcmd -S localhost -E -C -i 01_create_weather_auth_db.sql

   Quy ước chung:
   - Tên bảng/cột snake_case tiếng Anh.
   - Thời gian lưu DATETIMEOFFSET (UTC), ánh xạ với java.time.Instant.
   - Chuỗi có tiếng Việt dùng NVARCHAR.
   - Cấu trúc khớp với entity trong authen-service
     (com.weather.authen.entity.*), để dùng spring.jpa.hibernate.ddl-auto=validate.
   ===================================================================== */

-- Bắt buộc cho filtered index / spatial index (sqlcmd mặc định tắt QUOTED_IDENTIFIER).
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
GO

IF DB_ID(N'weather_auth_db') IS NULL
BEGIN
    CREATE DATABASE weather_auth_db COLLATE Vietnamese_100_CI_AS_SC;
END
GO

USE weather_auth_db;
GO

IF OBJECT_ID(N'dbo.users', N'U') IS NOT NULL
BEGIN
    RAISERROR(N'Các bảng đã tồn tại trong weather_auth_db. Dừng để tránh ghi đè dữ liệu.', 16, 1);
    SET NOEXEC ON;
END
GO

/* ---------------------------------------------------------------------
   users - người dùng (ERD: User)
   Đổi tên cột so với ERD: hoTen -> full_name, sdt -> phone,
   donViCongTac -> organization.
   --------------------------------------------------------------------- */
CREATE TABLE dbo.users (
    id              BIGINT IDENTITY(1,1) NOT NULL,
    full_name       NVARCHAR(150)       NOT NULL,
    email           VARCHAR(150)        NULL,
    phone           VARCHAR(20)         NULL,        -- E.164: +84xxxxxxxxx
    organization    NVARCHAR(255)       NULL,
    avatar_url      VARCHAR(1000)       NULL,
    email_verified  BIT                 NOT NULL CONSTRAINT df_users_email_verified DEFAULT (0),
    phone_verified  BIT                 NOT NULL CONSTRAINT df_users_phone_verified DEFAULT (0),
    status          VARCHAR(20)         NOT NULL CONSTRAINT df_users_status DEFAULT ('ACTIVE'),
    created_at      DATETIMEOFFSET(6)   NOT NULL CONSTRAINT df_users_created_at DEFAULT (SYSUTCDATETIME()),
    updated_at      DATETIMEOFFSET(6)   NOT NULL CONSTRAINT df_users_updated_at DEFAULT (SYSUTCDATETIME()),
    CONSTRAINT pk_users PRIMARY KEY (id),
    CONSTRAINT ck_users_status CHECK (status IN ('ACTIVE', 'LOCKED'))
    -- Không bắt buộc email hoặc SĐT: tài khoản Microsoft cá nhân có thể không trả về email.
);
GO
-- Email/SĐT không bắt buộc nhưng nếu có thì phải duy nhất.
-- Dùng filtered index vì UNIQUE thường của SQL Server chỉ cho phép 1 giá trị NULL.
CREATE UNIQUE INDEX ux_users_email ON dbo.users(email) WHERE email IS NOT NULL;
CREATE UNIQUE INDEX ux_users_phone ON dbo.users(phone) WHERE phone IS NOT NULL;
GO

/* user_credentials - mật khẩu (ERD: UserCredential, quan hệ 1-1 với users).
   Tài khoản chỉ đăng nhập SSO/OTP không có bản ghi ở bảng này. */
CREATE TABLE dbo.user_credentials (
    user_id         BIGINT              NOT NULL,
    password_hash   VARCHAR(100)        NOT NULL,    -- BCrypt
    updated_at      DATETIMEOFFSET(6)   NOT NULL CONSTRAINT df_user_credentials_updated_at DEFAULT (SYSUTCDATETIME()),
    CONSTRAINT pk_user_credentials PRIMARY KEY (user_id),
    CONSTRAINT fk_user_credentials_user FOREIGN KEY (user_id) REFERENCES dbo.users(id) ON DELETE CASCADE
);
GO

/* user_roles - vai trò (ERD: UserRole). Thêm FK cho assigned_by. */
CREATE TABLE dbo.user_roles (
    id              BIGINT IDENTITY(1,1) NOT NULL,
    user_id         BIGINT              NOT NULL,
    role            VARCHAR(30)         NOT NULL,
    assigned_at     DATETIMEOFFSET(6)   NOT NULL CONSTRAINT df_user_roles_assigned_at DEFAULT (SYSUTCDATETIME()),
    assigned_by     BIGINT              NULL,        -- NULL = hệ thống tự gán (đăng ký mới)
    CONSTRAINT pk_user_roles PRIMARY KEY (id),
    CONSTRAINT uk_user_role UNIQUE (user_id, role),
    CONSTRAINT ck_user_roles_role CHECK (role IN ('USER', 'RESEARCHER', 'ADMIN')),
    CONSTRAINT fk_user_roles_user FOREIGN KEY (user_id) REFERENCES dbo.users(id) ON DELETE CASCADE,
    CONSTRAINT fk_user_roles_assigned_by FOREIGN KEY (assigned_by) REFERENCES dbo.users(id)
);
GO

/* social_accounts - liên kết Google / Microsoft (bổ sung, không có trong ERD cũ). */
CREATE TABLE dbo.social_accounts (
    id                  BIGINT IDENTITY(1,1) NOT NULL,
    user_id             BIGINT              NOT NULL,
    provider            VARCHAR(20)         NOT NULL,
    provider_user_id    VARCHAR(255)        NOT NULL,
    email               VARCHAR(150)        NULL,
    created_at          DATETIMEOFFSET(6)   NOT NULL CONSTRAINT df_social_accounts_created_at DEFAULT (SYSUTCDATETIME()),
    last_login_at       DATETIMEOFFSET(6)   NULL,
    CONSTRAINT pk_social_accounts PRIMARY KEY (id),
    CONSTRAINT uk_social_provider_uid UNIQUE (provider, provider_user_id),
    CONSTRAINT ck_social_accounts_provider CHECK (provider IN ('GOOGLE', 'MICROSOFT')),
    CONSTRAINT fk_social_accounts_user FOREIGN KEY (user_id) REFERENCES dbo.users(id) ON DELETE CASCADE
);
CREATE INDEX ix_social_accounts_user ON dbo.social_accounts(user_id);
GO

/* refresh_tokens - phiên đăng nhập (bổ sung). Chỉ lưu SHA-256 của token. */
CREATE TABLE dbo.refresh_tokens (
    id              BIGINT IDENTITY(1,1) NOT NULL,
    user_id         BIGINT              NOT NULL,
    token_hash      VARCHAR(64)         NOT NULL,
    expires_at      DATETIMEOFFSET(6)   NOT NULL,
    revoked         BIT                 NOT NULL CONSTRAINT df_refresh_tokens_revoked DEFAULT (0),
    created_at      DATETIMEOFFSET(6)   NOT NULL CONSTRAINT df_refresh_tokens_created_at DEFAULT (SYSUTCDATETIME()),
    CONSTRAINT pk_refresh_tokens PRIMARY KEY (id),
    CONSTRAINT uk_refresh_tokens_hash UNIQUE (token_hash),
    CONSTRAINT fk_refresh_tokens_user FOREIGN KEY (user_id) REFERENCES dbo.users(id) ON DELETE CASCADE
);
CREATE INDEX ix_refresh_tokens_user ON dbo.refresh_tokens(user_id) WHERE revoked = 0;
CREATE INDEX ix_refresh_tokens_expires ON dbo.refresh_tokens(expires_at);
GO

/* otp_codes - mã OTP đăng nhập bằng SĐT (bổ sung). Chỉ lưu BCrypt hash của mã. */
CREATE TABLE dbo.otp_codes (
    id              BIGINT IDENTITY(1,1) NOT NULL,
    phone           VARCHAR(20)         NOT NULL,
    code_hash       VARCHAR(100)        NOT NULL,
    expires_at      DATETIMEOFFSET(6)   NOT NULL,
    attempts        INT                 NOT NULL CONSTRAINT df_otp_codes_attempts DEFAULT (0),
    consumed        BIT                 NOT NULL CONSTRAINT df_otp_codes_consumed DEFAULT (0),
    created_at      DATETIMEOFFSET(6)   NOT NULL CONSTRAINT df_otp_codes_created_at DEFAULT (SYSUTCDATETIME()),
    CONSTRAINT pk_otp_codes PRIMARY KEY (id),
    CONSTRAINT ck_otp_codes_attempts CHECK (attempts >= 0)
);
CREATE INDEX ix_otp_phone ON dbo.otp_codes(phone, created_at DESC);
GO

SET NOEXEC OFF;
GO
PRINT N'Đã tạo xong weather_auth_db.';
GO
