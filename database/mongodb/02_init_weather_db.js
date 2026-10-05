/*
 * Khởi tạo database weather_db (dữ liệu nghiệp vụ: bản đồ, thời tiết, mô phỏng, thông báo...) trên MongoDB.
 *   mongosh "mongodb://localhost:27017" --file database/mongodb/02_init_weather_db.js
 * Đổi tên DB (vd. để chạy thử): đặt biến môi trường WF_DB.
 *
 * Idempotent: collection đã có thì chỉ cập nhật validator (collMod), index trùng tên + key thì bỏ qua.
 * Không xóa dữ liệu. userId/createdBy/runBy/requestedBy là chuỗi hex của weather_auth_db.users._id.
 */
const DB_NAME = process.env.WF_DB || 'weather_db';
const target = db.getSiblingDB(DB_NAME);

// ---------- Kiểu dùng chung cho $jsonSchema ----------
const NUM = ['double', 'int', 'long', 'decimal'];
const NUM_N = [...NUM, 'null'];
const STR = { bsonType: 'string' };
const STR_N = { bsonType: ['string', 'null'] };
const DATE = { bsonType: 'date' };
const DATE_N = { bsonType: ['date', 'null'] };
const BOOL = { bsonType: 'bool' };
const OBJ = { bsonType: 'object' };
const OBJ_N = { bsonType: ['object', 'null'] };
const STR_ARR = { bsonType: 'array', items: STR };
// Giờ địa phương "HH:mm" (00:00 - 23:59).
const HHMM = { bsonType: 'string', pattern: '^([01][0-9]|2[0-3]):[0-5][0-9]$' };
// Tham chiếu tới _id kiểu ObjectId (scenario, session, model...) có thể lưu ObjectId hoặc chuỗi hex.
const REF = { bsonType: ['objectId', 'string'] };
const REF_N = { bsonType: ['objectId', 'string', 'null'] };
const enumOf = (values, nullable = false) => ({
  bsonType: nullable ? ['string', 'null'] : 'string',
  enum: nullable ? [...values, null] : values
});
const POINT = {
  bsonType: 'object',
  required: ['type', 'coordinates'],
  properties: {
    type: { enum: ['Point'] },
    coordinates: { bsonType: 'array', minItems: 2, maxItems: 3, items: { bsonType: NUM } }
  }
};
const POINT_N = { ...POINT, bsonType: ['object', 'null'] };
const POLYGON = {
  bsonType: 'object',
  required: ['type', 'coordinates'],
  properties: { type: { enum: ['Polygon'] }, coordinates: { bsonType: 'array', minItems: 1 } }
};
const AREA = {
  bsonType: 'object',
  required: ['type', 'coordinates'],
  properties: { type: { enum: ['Polygon', 'MultiPolygon'] }, coordinates: { bsonType: 'array', minItems: 1 } }
};
const schema = (required, properties, extra = {}) =>
  ({ $jsonSchema: { bsonType: 'object', ...(required.length ? { required } : {}), properties, ...extra } });

// ---------- Helper ----------
const summary = [];

function ensureCollection(name, validator, extraOptions = {}) {
  const exists = target.getCollectionNames().includes(name);
  // Time-series không hỗ trợ validator: chỉ tạo collection, lần sau cập nhật TTL.
  if (extraOptions.timeseries) {
    if (!exists) {
      target.createCollection(name, extraOptions);
      return 'created';
    }
    if (extraOptions.expireAfterSeconds !== undefined) {
      target.runCommand({ collMod: name, expireAfterSeconds: extraOptions.expireAfterSeconds });
    }
    return 'updated';
  }
  if (!exists) {
    target.createCollection(name, { validator, validationLevel: 'moderate', validationAction: 'error', ...extraOptions });
    return 'created';
  }
  target.runCommand({ collMod: name, validator, validationLevel: 'moderate', validationAction: 'error' });
  return 'updated';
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
  summary.push({ name, state, ts: !!extraOptions.timeseries, indexes: target.getCollection(name).getIndexes().map(i => i.name) });
}

// Bộ chỉ số thời tiết dùng chung (current / grid / forecast / history). Cho phép thêm trường khác.
const METRICS = {
  bsonType: 'object',
  properties: Object.fromEntries(
    ['temp', 'feelsLike', 'humidity', 'cloudCover', 'windSpeed', 'windDirection', 'windGusts', 'precipitation',
      'rain', 'pressure', 'uvIndex', 'weatherCode'].map(k => [k, { bsonType: NUM_N }])
      .concat([['isDay', { bsonType: ['bool', 'int', 'null'] }]])
  )
};

// ======================= Ranh giới hành chính & vùng khí tượng =======================

// Chỉ đơn vị hiện hành (sau 01/07/2025). _id = mã chính thức: "01" (tỉnh), 5 chữ số (xã/phường).
define('administrative_boundaries', schema(['name', 'searchName', 'level', 'unitType', 'geometry'], {
  _id: { bsonType: 'string', pattern: '^[0-9]{2}([0-9]{3})?$' },
  name: { bsonType: 'string', minLength: 1 },
  searchName: { bsonType: 'string', minLength: 1 },
  level: enumOf(['PROVINCE', 'COMMUNE']),
  unitType: enumOf(['Tỉnh', 'Thành phố', 'Xã', 'Phường', 'Đặc khu']),
  parentCode: STR_N,
  geometry: AREA,
  centroid: POINT,
  bbox: { bsonType: 'array', minItems: 4, maxItems: 4, items: { bsonType: NUM } },
  areaKm2: { bsonType: NUM_N },
  population: { bsonType: NUM_N },
  headquarters: STR_N,
  mergedFrom: STR_ARR,
  effectiveFrom: DATE,
  source: STR_N
}), [
  [{ geometry: '2dsphere' }, { name: 'geo_boundaries_geometry' }],
  [{ parentCode: 1, level: 1 }, { name: 'ix_boundaries_parent' }],
  [{ searchName: 1 }, { name: 'ix_boundaries_search' }],
  [{ level: 1 }, { name: 'ix_boundaries_level' }]
]);

// Đơn vị trước sáp nhập 2025. Mã cũ bị dùng lại nên _id có tiền tố "OLD-".
define('legacy_boundaries', schema(['code', 'name', 'level'], {
  _id: { bsonType: 'string', pattern: '^OLD-' },
  code: STR,
  name: STR,
  level: enumOf(['PROVINCE', 'DISTRICT', 'COMMUNE']),
  mergedIntoCode: STR_N,
  effectiveTo: DATE_N
}), [
  [{ mergedIntoCode: 1 }, { name: 'ix_legacy_merged' }]
]);

define('meteorological_zones', schema(['name'], {
  _id: STR,
  name: STR,
  geometry: { ...AREA, bsonType: ['object', 'null'] },
  description: STR_N,
  regionCodes: STR_ARR
}), [
  [{ geometry: '2dsphere' }, { name: 'geo_zones_geometry' }],
  [{ regionCodes: 1 }, { name: 'ix_zones_regions' }]
]);

// ======================= Địa danh (tìm kiếm trên bản đồ) =======================

// service1 seed từ classpath:geo/landmarks.json, ghi đè cả bản ghi mỗi lần khởi động (index do MongoIndexInitializer
// của service1 tạo cùng tên). _id = slug (vd. "ho-hoan-kiem"), searchName không dấu.
define('landmarks', schema(['name', 'searchName', 'location'], {
  _id: { bsonType: 'string', minLength: 1 },
  name: { bsonType: 'string', minLength: 1 },
  searchName: { bsonType: 'string', minLength: 1 },
  category: STR_N,
  description: STR_N,
  location: POINT,
  provinceCode: STR_N,
  provinceName: STR_N,
  communeCode: STR_N,
  // Nguồn tọa độ (nominatim, manual...)
  coordSource: STR_N,
  // Nguồn bản ghi (vd. "service1/geo/landmarks.json")
  source: STR_N,
  updatedAt: DATE
}), [
  [{ location: '2dsphere' }, { name: 'geo_landmarks_location' }],
  [{ searchName: 1 }, { name: 'ix_landmarks_search' }]
]);

// ======================= Nguồn dữ liệu & mô hình =======================

define('weather_data_sources', schema(['name', 'type', 'connectionMethod', 'status'], {
  _id: { bsonType: 'string', pattern: '^[A-Z0-9_]+$' },
  name: STR,
  type: enumOf(['EXTERNAL_API', 'SENSOR', 'SATELLITE', 'RADAR', 'MANUAL']),
  connectionMethod: enumOf(['REST', 'FTP', 'FILE_UPLOAD', 'STREAM', 'MANUAL']),
  endpointUrl: STR_N,
  coverageArea: STR_N,
  config: OBJ_N,
  status: enumOf(['ACTIVE', 'INACTIVE', 'ERROR']),
  lastSyncAt: DATE_N,
  createdAt: DATE,
  updatedAt: DATE
}));

define('ai_model_versions', schema(['name', 'version', 'purpose', 'status'], {
  name: STR,
  version: STR,
  purpose: enumOf(['FORECAST', 'SIMULATION', 'NOWCAST']),
  status: enumOf(['DRAFT', 'TRAINING', 'TESTING', 'DEPLOYED', 'RETIRED']),
  metrics: OBJ_N,
  artifactPath: STR_N,
  changelog: STR_N,
  deployedAt: DATE_N,
  createdBy: STR_N,
  createdAt: DATE
}), [
  [{ name: 1, version: 1 }, { name: 'ux_models_name_version', unique: true }]
]);

define('raw_weather_ingestions', schema(['sourceCode', 'dataType', 'collectedAt', 'status'], {
  sourceCode: STR,
  dataType: enumOf(['TABLE', 'TEXT', 'JSON', 'IMAGE', 'FILE']),
  collectedAt: DATE,
  regionCode: STR_N,
  status: enumOf(['PENDING', 'PROCESSING', 'PROCESSED', 'FAILED']),
  dataPath: STR_N,
  errorMessage: STR_N,
  processedAt: DATE_N,
  createdAt: DATE
}), [
  [{ sourceCode: 1, collectedAt: -1 }, { name: 'ix_ingest_source_time' }],
  [{ regionCode: 1, collectedAt: -1 }, { name: 'ix_ingest_region_time' }],
  [{ status: 1 }, { name: 'ix_ingest_status' }]
]);

// ======================= Lớp bản đồ & thời tiết hiện tại =======================

define('weather_layer_configs', schema(['displayName', 'metricField', 'stops', 'active'], {
  _id: STR,
  displayName: STR,
  metricField: STR,
  unit: STR_N,
  // [[giá trị, "#rrggbb"], ...]
  stops: {
    bsonType: 'array',
    minItems: 2,
    items: {
      bsonType: 'array',
      minItems: 2,
      maxItems: 2,
      items: [{ bsonType: NUM }, { bsonType: 'string', pattern: '^#[0-9a-fA-F]{6}$' }]
    }
  },
  ticks: { bsonType: 'array', items: { bsonType: NUM } },
  sortOrder: { bsonType: NUM },
  active: BOOL,
  updatedAt: DATE
}));

// Bản mới nhất của mỗi tỉnh/xã. _id = regionCode. Lịch sử nằm ở observed_weather_history.
define('region_weather_current', schema(['observedAt', 'metrics'], {
  _id: STR,
  observedAt: DATE,
  metrics: METRICS,
  sourceCode: STR_N,
  updatedAt: DATE
}));

// ======================= Lưới điểm & chuỗi thời gian =======================

// _id = "<lat>,<lon>" để upsert điểm lưới không bị trùng.
define('grid_points', schema(['location'], {
  _id: { bsonType: 'string', pattern: '^-?[0-9.]+,-?[0-9.]+$' },
  location: POINT,
  regionCode: STR_N
}), [
  [{ location: '2dsphere' }, { name: 'geo_grid_location' }],
  [{ regionCode: 1 }, { name: 'ix_grid_region' }]
]);

// Time-series, tự xóa sau 30 ngày. MongoDB không cho gắn validator vào time-series nên không có $jsonSchema.
// { observedAt: date, meta: { gridId: "<lat>,<lon>", sourceCode }, metrics: { temp, cloudCover, windSpeed, ... } }
define('weather_grid_data', null, [
  [{ 'meta.gridId': 1, observedAt: -1 }, { name: 'ix_grid_data_point_time' }]
], {
  timeseries: { timeField: 'observedAt', metaField: 'meta', granularity: 'minutes' },
  expireAfterSeconds: 2592000
});

// ======================= Dự báo & lịch sử quan trắc =======================

// sourceType = AI_MODEL phải có modelVersionId; EXTERNAL_API phải có sourceCode (khác null).
const FORECAST_SOURCE_RULE = {
  anyOf: [
    { properties: { sourceType: { enum: ['AI_MODEL'] }, modelVersionId: REF }, required: ['modelVersionId'] },
    { properties: { sourceType: { enum: ['EXTERNAL_API'] }, sourceCode: STR }, required: ['sourceCode'] }
  ]
};
const forecastProps = timeField => ({
  regionCode: STR,
  [timeField]: timeField === 'forecastDate' ? { bsonType: 'string', pattern: '^[0-9]{4}-[0-9]{2}-[0-9]{2}$' } : DATE,
  issuedAt: DATE,
  metrics: METRICS,
  sourceType: enumOf(['AI_MODEL', 'EXTERNAL_API']),
  sourceCode: STR_N,
  modelVersionId: REF_N,
  createdAt: DATE
});

// service1 ghi dự báo Open-Meteo theo giờ của 34 tỉnh mỗi giờ (sourceType EXTERNAL_API, sourceCode OPEN_METEO, không có
// modelVersionId; issuedAt = mốc bắt đầu lượt job; từ 00:00 hôm nay tới 48 giờ tới), mỗi tỉnh chỉ giữ 2 lượt phát hành mới nhất
// (app.advisory.keep-issuances). metrics thêm dewPoint (°C), precipitationProbability (%), visibility (m) ngoài các trường METRICS.
define('hourly_forecasts',
  schema(['regionCode', 'forecastTime', 'issuedAt', 'metrics', 'sourceType'], forecastProps('forecastTime'), FORECAST_SOURCE_RULE), [
    [{ regionCode: 1, forecastTime: 1, issuedAt: 1, sourceType: 1, sourceCode: 1, modelVersionId: 1 },
      { name: 'ux_hourly_forecast', unique: true }],
    [{ regionCode: 1, forecastTime: 1, issuedAt: -1 }, { name: 'ix_hourly_latest' }]
  ]);

define('daily_forecasts',
  schema(['regionCode', 'forecastDate', 'issuedAt', 'metrics', 'sourceType'], forecastProps('forecastDate'), FORECAST_SOURCE_RULE), [
    [{ regionCode: 1, forecastDate: 1, issuedAt: 1, sourceType: 1, sourceCode: 1, modelVersionId: 1 },
      { name: 'ux_daily_forecast', unique: true }],
    [{ regionCode: 1, forecastDate: 1, issuedAt: -1 }, { name: 'ix_daily_latest' }]
  ]);

// Time-series, giữ lâu dài (dùng để đánh giá mô phỏng, huấn luyện mô hình). Không có validator (như trên).
// { observedAt: date, meta: { regionCode, granularity: "HOURLY"|"DAILY", sourceCode }, metrics: {...} }
define('observed_weather_history', null, [
  [{ 'meta.regionCode': 1, 'meta.granularity': 1, observedAt: -1 }, { name: 'ix_history_region_time' }]
], {
  timeseries: { timeField: 'observedAt', metaField: 'meta', granularity: 'hours' }
});

// ======================= Mô phỏng =======================

define('simulation_scenarios', schema(['name', 'createdBy', 'status'], {
  name: { bsonType: 'string', minLength: 1 },
  description: STR_N,
  createdBy: STR,
  targetZoneCode: STR_N,
  targetRegionCode: STR_N,
  period: {
    bsonType: ['object', 'null'],
    properties: { start: DATE, end: DATE }
  },
  adjustedParams: OBJ_N,
  baseline: OBJ_N,
  // Vùng người dùng tự vẽ, nhúng trong kịch bản (luôn đọc/ghi cùng kịch bản).
  customAreas: {
    bsonType: 'array',
    items: {
      bsonType: 'object',
      required: ['polygon'],
      properties: {
        name: STR_N,
        polygon: POLYGON,
        affectedRegionCodes: STR_ARR,
        adjustedParams: OBJ_N
      }
    }
  },
  status: enumOf(['DRAFT', 'READY', 'ARCHIVED']),
  createdAt: DATE,
  updatedAt: DATE
}), [
  [{ createdBy: 1, createdAt: -1 }, { name: 'ix_scenarios_owner' }],
  [{ 'customAreas.polygon': '2dsphere' }, { name: 'geo_scenarios_areas' }]
]);

define('simulation_sessions', schema(['scenarioId', 'runBy', 'status'], {
  scenarioId: REF,
  runBy: STR,
  modelVersionId: REF_N,
  status: enumOf(['QUEUED', 'RUNNING', 'COMPLETED', 'FAILED', 'CANCELLED']),
  forecastHours: { bsonType: ['int', 'long', 'null'], minimum: 1 },
  note: STR_N,
  errorMessage: STR_N,
  createdAt: DATE,
  startedAt: DATE_N,
  finishedAt: DATE_N
}), [
  [{ scenarioId: 1, createdAt: -1 }, { name: 'ix_sessions_scenario' }],
  [{ runBy: 1, createdAt: -1 }, { name: 'ix_sessions_runby' }]
]);

define('simulation_results', schema(['sessionId', 'regionCode', 'forecastHour', 'predictedMetrics'], {
  sessionId: REF,
  regionCode: STR,
  forecastHour: DATE,
  predictedMetrics: METRICS
}), [
  [{ sessionId: 1, forecastHour: 1, regionCode: 1 }, { name: 'ux_sim_results', unique: true }]
]);

define('simulation_evaluations', schema(['sessionId', 'regionCode', 'evalTime', 'metricType'], {
  sessionId: REF,
  regionCode: STR,
  evalTime: DATE,
  metricType: STR,
  predictedValue: { bsonType: NUM_N },
  actualValue: { bsonType: NUM_N },
  error: { bsonType: NUM_N }
}), [
  [{ sessionId: 1, regionCode: 1, evalTime: 1, metricType: 1 }, { name: 'ux_sim_eval', unique: true }]
]);

define('export_jobs', schema(['requestedBy', 'status', 'format'], {
  requestedBy: STR,
  status: enumOf(['PENDING', 'RUNNING', 'COMPLETED', 'FAILED', 'EXPIRED']),
  format: enumOf(['XLSX', 'CSV']),
  filterCriteria: OBJ_N,
  resultFilePath: STR_N,
  errorMessage: STR_N,
  createdAt: DATE,
  finishedAt: DATE_N
}), [
  [{ requestedBy: 1, createdAt: -1 }, { name: 'ix_export_owner' }]
]);

// ======================= Người dùng: tùy chọn, vị trí, tìm kiếm =======================

// _id = userId. Danh sách vùng theo dõi nhúng dạng mảng mã.
// service1 (địa điểm yêu thích, PUT /api/v1/geo/favorites[/commute]) chỉ $set watchedRegionCodes (mã tỉnh), commuteWindows và
// updatedAt; số khung giờ (1-3) và start < end do service kiểm tra.
define('user_preferences', schema([], {
  _id: { bsonType: ['string', 'objectId'] },
  defaultRegionCode: STR_N,
  tempUnit: enumOf(['C', 'F']),
  windUnit: enumOf(['kmh', 'ms']),
  language: enumOf(['vi', 'en']),
  themeMode: enumOf(['auto', 'light', 'dark']),
  watchedRegionCodes: STR_ARR,
  // Khung giờ đi làm / tan làm (giờ địa phương), vd. [{ start: "07:00", end: "09:00" }, { start: "17:00", end: "19:00" }].
  commuteWindows: {
    bsonType: 'array',
    items: {
      bsonType: 'object',
      required: ['start', 'end'],
      properties: { start: HHMM, end: HHMM }
    }
  },
  updatedAt: DATE
}));

// Khách (chưa đăng nhập) dùng sessionId, userId = null. Tự xóa sau 30 ngày không cập nhật.
define('user_location_contexts', schema(['location', 'source', 'updatedAt'], {
  userId: STR_N,
  sessionId: STR_N,
  regionCode: STR_N,
  communeCode: STR_N,
  displayName: STR_N,
  location: POINT,
  accuracyMeters: { bsonType: NUM_N },
  source: enumOf(['GPS', 'MANUAL', 'IP']),
  createdAt: DATE,
  updatedAt: DATE
}, {
  // Phải có userId hoặc sessionId khác null.
  anyOf: [
    { properties: { userId: STR }, required: ['userId'] },
    { properties: { sessionId: STR }, required: ['sessionId'] }
  ]
}), [
  [{ location: '2dsphere' }, { name: 'geo_location_ctx' }],
  [{ userId: 1, updatedAt: -1 }, { name: 'ix_location_user' }],
  [{ sessionId: 1 }, { name: 'ix_location_session', sparse: true }],
  [{ updatedAt: 1 }, { name: 'ttl_location_ctx', expireAfterSeconds: 2592000 }]
]);

// Tự xóa sau 180 ngày.
define('user_search_histories', schema(['userId', 'query', 'searchedAt'], {
  userId: STR,
  query: { bsonType: 'string', minLength: 1 },
  regionCode: STR_N,
  placeName: STR_N,
  location: POINT_N,
  searchedAt: DATE
}), [
  [{ userId: 1, searchedAt: -1 }, { name: 'ix_search_user' }],
  [{ searchedAt: 1 }, { name: 'ttl_search', expireAfterSeconds: 15552000 }]
]);

// ======================= Thông báo =======================

const NOTIFY_TYPES = ['SEVERE_WEATHER', 'RAIN_ALERT', 'TEMPERATURE_ALERT', 'DAILY_SUMMARY', 'SIMULATION', 'SYSTEM'];
const CHANNELS = ['IN_APP', 'EMAIL', 'SMS', 'PUSH'];

define('notification_settings', schema(['userId', 'notificationType', 'channel', 'enabled'], {
  userId: STR,
  notificationType: enumOf(NOTIFY_TYPES),
  channel: enumOf(CHANNELS),
  enabled: BOOL,
  regionCode: STR_N,
  threshold: OBJ_N,
  updatedAt: DATE
}), [
  [{ userId: 1, notificationType: 1, channel: 1, regionCode: 1 }, { name: 'ux_notify_setting', unique: true }]
]);

define('notification_events', schema(['type', 'severity', 'title', 'createdAt'], {
  type: enumOf(NOTIFY_TYPES),
  severity: enumOf(['INFO', 'WARNING', 'DANGER']),
  title: { bsonType: 'string', minLength: 1 },
  content: STR_N,
  regionCode: STR_N,
  relatedEntity: STR_N,
  relatedId: { bsonType: ['string', 'objectId', 'null'] },
  createdAt: DATE,
  expiresAt: DATE_N
}), [
  [{ regionCode: 1, createdAt: -1 }, { name: 'ix_events_region_time' }],
  [{ expiresAt: 1 }, { name: 'ttl_events_expires', expireAfterSeconds: 0 }]
]);

define('user_notifications', schema(['userId', 'eventId', 'isRead'], {
  userId: STR,
  eventId: REF,
  channel: enumOf(CHANNELS, true),
  isRead: BOOL,
  deliveredAt: DATE,
  readAt: DATE_N
}), [
  [{ userId: 1, eventId: 1 }, { name: 'ux_user_notification', unique: true }],
  [{ userId: 1, isRead: 1, deliveredAt: -1 }, { name: 'ix_unread' }]
]);

// ======================= Hệ thống: khóa job, nhật ký =======================

// Khóa lượt chạy job của service1 (job thời tiết tỉnh / lưới): _id = "<job>:<mốc bắt đầu lượt ISO-8601>", chỉ instance
// chèn được bản ghi đầu tiên mới chạy lượt đó. Tự xóa sau 2 ngày theo createdAt (TTL cùng tên với MongoIndexInitializer).
define('job_locks', schema(['job', 'slotStart', 'createdAt'], {
  _id: { bsonType: 'string', minLength: 1 },
  job: STR,
  slotStart: DATE,
  // Instance đã giành lượt (pid@host)
  owner: STR_N,
  createdAt: DATE
}), [
  [{ createdAt: 1 }, { name: 'ttl_job_locks', expireAfterSeconds: 172800 }]
]);

define('audit_logs', schema(['action', 'result', 'createdAt'], {
  userId: STR_N,
  userName: STR_N,
  action: { bsonType: 'string', minLength: 1 },
  targetEntity: STR_N,
  targetId: { bsonType: ['string', 'objectId', 'null'] },
  result: enumOf(['SUCCESS', 'FAILURE']),
  before: OBJ_N,
  after: OBJ_N,
  ipAddress: STR_N,
  userAgent: STR_N,
  createdAt: DATE
}), [
  [{ userId: 1, createdAt: -1 }, { name: 'ix_audit_user_time' }],
  [{ targetEntity: 1, targetId: 1, createdAt: -1 }, { name: 'ix_audit_target' }],
  [{ createdAt: -1 }, { name: 'ix_audit_time' }]
]);

// ---------- Tóm tắt ----------
print(`\n== ${DB_NAME} ==`);
summary.forEach(s => print(`  ${s.state.padEnd(8)} ${s.name.padEnd(26)}${s.ts ? ' [time-series]' : ''} indexes: ${s.indexes.join(', ')}`));
print(`  => ${summary.length} collection\n`);
