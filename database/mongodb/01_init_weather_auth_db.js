/*
 * Khởi tạo database weather_auth_db (authen-service) trên MongoDB.
 *   mongosh "mongodb://localhost:27017" --file database/mongodb/01_init_weather_auth_db.js
 * Đổi tên DB (vd. để chạy thử): đặt biến môi trường WF_AUTH_DB.
 * Thời gian giữ nhật ký audit_logs: WF_AUDIT_RETENTION_DAYS (mặc định 180 ngày, khớp app.audit.retention của
 * authen-service; service khởi động sẽ chỉnh TTL theo cấu hình của nó).
 *
 * Idempotent: collection đã có thì chỉ cập nhật validator (collMod), index trùng tên + key thì bỏ qua.
 * Không xóa dữ liệu.
 */
const DB_NAME = process.env.WF_AUTH_DB || 'weather_auth_db';
const AUDIT_RETENTION_DAYS = Number(process.env.WF_AUDIT_RETENTION_DAYS || 180);
const target = db.getSiblingDB(DB_NAME);

// ---------- Kiểu dùng chung cho $jsonSchema ----------
const NUM = ['double', 'int', 'long', 'decimal'];
const STR = { bsonType: 'string' };
const STR_N = { bsonType: ['string', 'null'] };
const DATE = { bsonType: 'date' };
const DATE_N = { bsonType: ['date', 'null'] };
const BOOL = { bsonType: 'bool' };
const OBJ_N = { bsonType: ['object', 'null'] };
const enumOf = (values, nullable = false) => ({
  bsonType: nullable ? ['string', 'null'] : 'string',
  enum: nullable ? [...values, null] : values
});
// Spring Data tự đổi String @Id dạng hex 24 ký tự thành ObjectId nếu không dùng @MongoId(FieldType.STRING),
// nên _id là userId chấp nhận cả hai kiểu.
const USER_ID_KEY = { bsonType: ['string', 'objectId'] };
const schema = (required, properties) => ({ $jsonSchema: { bsonType: 'object', required, properties } });

// ---------- Helper ----------
const summary = [];

function ensureCollection(name, validator, extraOptions = {}) {
  const exists = target.getCollectionNames().includes(name);
  if (!exists) {
    target.createCollection(name, { validator, validationLevel: 'moderate', validationAction: 'error', ...extraOptions });
  } else {
    target.runCommand({ collMod: name, validator, validationLevel: 'moderate', validationAction: 'error' });
  }
  return exists ? 'updated' : 'created';
}

function ensureIndex(coll, keys, options) {
  try {
    target.getCollection(coll).createIndex(keys, options);
  } catch (e) {
    // Index cùng tên nhưng khác TTL: chỉnh TTL bằng collMod; khác key/option khác thì chỉ cảnh báo.
    if ((e.code === 85 || e.code === 86) && options.expireAfterSeconds !== undefined) {
      target.runCommand({ collMod: coll, index: { name: options.name, expireAfterSeconds: options.expireAfterSeconds } });
    } else if (e.code === 85 || e.code === 86) {
      print(`  ! ${coll}.${options.name}: index đã tồn tại với định nghĩa khác, giữ nguyên (${e.message})`);
    } else {
      throw e;
    }
  }
}

function define(name, validator, indexes = [], extraOptions = {}) {
  const state = ensureCollection(name, validator, extraOptions);
  indexes.forEach(([keys, options]) => ensureIndex(name, keys, options));
  summary.push({ name, state, indexes: target.getCollection(name).getIndexes().map(i => i.name) });
}

// ---------- users ----------
define('users', schema(['fullName', 'status', 'roles'], {
  fullName: { bsonType: 'string', minLength: 1, maxLength: 150 },
  email: { bsonType: ['string', 'null'], pattern: '^[^A-Z\\s]+@[^A-Z\\s]+$', maxLength: 255 },
  phone: { bsonType: ['string', 'null'], pattern: '^\\+[1-9][0-9]{6,14}$' },
  organization: STR_N,
  avatarUrl: STR_N,
  emailVerified: BOOL,
  phoneVerified: BOOL,
  status: enumOf(['ACTIVE', 'LOCKED']),
  roles: {
    bsonType: 'array',
    items: {
      bsonType: 'object',
      required: ['role'],
      properties: {
        role: enumOf(['USER', 'RESEARCHER', 'ADMIN']),
        assignedAt: DATE,
        assignedBy: STR_N
      }
    }
  },
  // Chỉ có khi status = LOCKED (quản trị viên khóa); mở khóa thì $unset.
  lockReason: { bsonType: ['string', 'null'], maxLength: 500 },
  lockedAt: DATE_N,
  lockedBy: STR_N,
  lastLoginAt: DATE_N,
  createdAt: DATE,
  updatedAt: DATE
}), [
  [{ email: 1 }, { name: 'ux_users_email', unique: true, partialFilterExpression: { email: { $type: 'string' } } }],
  [{ phone: 1 }, { name: 'ux_users_phone', unique: true, partialFilterExpression: { phone: { $type: 'string' } } }],
  [{ status: 1 }, { name: 'ix_users_status' }],
  // Trang quản trị: lọc theo vai trò / đếm ADMIN đang hoạt động, mặc định sắp theo ngày tạo.
  [{ 'roles.role': 1 }, { name: 'ix_users_roles' }],
  [{ createdAt: -1 }, { name: 'ix_users_created' }]
]);

// ---------- user_credentials: _id = userId ----------
define('user_credentials', schema(['passwordHash'], {
  _id: USER_ID_KEY,
  passwordHash: { bsonType: 'string', minLength: 20 },
  // Chống dò mật khẩu (authen-service): số lần sai liên tiếp, khóa đăng nhập bằng mật khẩu tới thời điểm này.
  failedAttempts: { bsonType: ['int', 'long', 'null'] },
  lockedUntil: DATE_N,
  updatedAt: DATE
}));

// ---------- social_accounts ----------
define('social_accounts', schema(['userId', 'provider', 'providerUserId'], {
  userId: STR,
  provider: enumOf(['GOOGLE', 'MICROSOFT']),
  providerUserId: { bsonType: 'string', minLength: 1 },
  email: STR_N,
  createdAt: DATE,
  lastLoginAt: DATE_N
}), [
  [{ provider: 1, providerUserId: 1 }, { name: 'ux_social_provider_uid', unique: true }],
  [{ userId: 1 }, { name: 'ix_social_user' }]
]);

// ---------- refresh_tokens ----------
define('refresh_tokens', schema(['userId', 'tokenHash', 'expiresAt'], {
  userId: STR,
  tokenHash: { bsonType: 'string', pattern: '^[0-9a-f]{64}$' },
  expiresAt: DATE,
  revoked: BOOL,
  createdAt: DATE
}), [
  [{ tokenHash: 1 }, { name: 'ux_refresh_token_hash', unique: true }],
  [{ userId: 1 }, { name: 'ix_refresh_user' }],
  [{ expiresAt: 1 }, { name: 'ttl_refresh_expires', expireAfterSeconds: 0 }]
]);

// ---------- otp_codes ----------
define('otp_codes', schema(['phone', 'codeHash', 'expiresAt'], {
  phone: { bsonType: 'string', pattern: '^\\+[1-9][0-9]{6,14}$' },
  codeHash: STR,
  expiresAt: DATE,
  attempts: { bsonType: NUM, minimum: 0 },
  consumed: BOOL,
  createdAt: DATE
}), [
  [{ phone: 1, createdAt: -1 }, { name: 'ix_otp_phone_created' }],
  // Giữ OTP thêm 1 giờ sau khi hết hạn để còn đếm số lần gửi/giới hạn tần suất.
  [{ expiresAt: 1 }, { name: 'ttl_otp_expires', expireAfterSeconds: 3600 }]
]);

// ---------- audit_logs: nhật ký thao tác (nhật ký duy nhất của hệ thống) ----------
// action: LOGIN, LOGOUT, REGISTER, PASSWORD_CHANGE, ROLE_CHANGE, USER_LOCK, USER_UNLOCK, USER_CREATE, PROFILE_UPDATE
// (để chuỗi tự do như 02 để thêm hành động mới không cần đổi validator). userId null = đăng nhập thất bại mà không xác
// định được tài khoản (userName = email / SĐT đã nhập). before / after: chi tiết (vd. { roles: [...] }, { method: "OTP" }).
define('audit_logs', schema(['action', 'result', 'createdAt'], {
  userId: STR_N,
  userName: STR_N,
  action: { bsonType: 'string', minLength: 1 },
  targetEntity: STR_N,
  targetId: { bsonType: ['string', 'objectId', 'null'] },
  targetName: STR_N,
  result: enumOf(['SUCCESS', 'FAILURE']),
  errorCode: STR_N,
  before: OBJ_N,
  after: OBJ_N,
  ipAddress: STR_N,
  userAgent: STR_N,
  createdAt: DATE
}), [
  [{ userId: 1, createdAt: -1 }, { name: 'ix_audit_user_time' }],
  [{ action: 1, createdAt: -1 }, { name: 'ix_audit_action_time' }],
  [{ targetEntity: 1, targetId: 1, createdAt: -1 }, { name: 'ix_audit_target' }],
  // TTL theo app.audit.retention; cũng phục vụ sắp createdAt giảm dần.
  [{ createdAt: 1 }, { name: 'ttl_audit_created', expireAfterSeconds: AUDIT_RETENTION_DAYS * 24 * 3600 }]
]);

// ---------- Tóm tắt ----------
print(`\n== ${DB_NAME} ==`);
summary.forEach(s => print(`  ${s.state.padEnd(8)} ${s.name.padEnd(20)} indexes: ${s.indexes.join(', ')}`));
print(`  => ${summary.length} collection\n`);
