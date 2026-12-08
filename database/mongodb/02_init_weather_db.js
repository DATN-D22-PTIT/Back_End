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

// Bộ chỉ số thời tiết dùng chung (current / grid / forecast / history). Cho phép thêm trường khác; danh sách dưới đây là tài
// liệu của mọi tên trường đang dùng (đơn vị theo service ghi: service1 gió km/h, tầm nhìn km; service2 gió m/s, tầm nhìn m).
const METRIC_NUMBERS = [
  // Chung (service1 region_weather_current / weather_grid_data / weather_grid_forecast, service2 hourly_forecasts ...)
  'temp', 'feelsLike', 'humidity', 'cloudCover', 'windSpeed', 'windDirection', 'windGusts', 'precipitation',
  'precipitationProbability', 'rain', 'pressure', 'uvIndex', 'visibility', 'weatherCode', 'dewPoint', 'cape',
  // service2 theo giờ (metricsVersion 2: pressure = pressure_msl, rain = biến rain riêng)
  'wetBulb', 'showers', 'snowfall', 'surfacePressure', 'cloudCoverLow', 'cloudCoverMid', 'cloudCoverHigh', 'cloudBase',
  'windSpeed100m', 'windDirection100m', 'liftedIndex', 'convectiveInhibition', 'freezingLevelHeight',
  'boundaryLayerHeight', 'precipitableWater', 'uvIndexClearSky', 'sunshineDuration', 'shortwaveRadiation',
  'directRadiation', 'diffuseRadiation', 'et0', 'vapourPressureDeficit', 'soilTemperature', 'soilMoisture',
  'soilMoistureDeep',
  // service2 theo ngày (daily_forecasts)
  'tempMax', 'tempMin', 'tempMean', 'feelsLikeMax', 'feelsLikeMin', 'humidityAvg', 'humidityMin', 'humidityMax',
  'windSpeedAvg', 'windSpeedMax', 'windGustsMax', 'windDirectionDominant', 'uvIndexMax', 'uvIndexClearSkyMax',
  'precipitationSum', 'rainSum', 'showersSum', 'snowfallSum', 'precipitationHours', 'daylightDuration',
  'shortwaveRadiationSum', 'et0Sum', 'dewPointMean', 'pressureMean', 'pressureMin', 'cloudCoverMean', 'visibilityMin',
  'capeMax', 'confidence', 'moonPhase', 'moonIllumination'
];
const THUNDER_RISK = enumOf(['NONE', 'LOW', 'MODERATE', 'HIGH', 'VERY_HIGH'], true);
const METRICS = {
  bsonType: 'object',
  properties: Object.fromEntries(
    METRIC_NUMBERS.map(k => [k, { bsonType: NUM_N }])
      .concat([
        ['isDay', { bsonType: ['bool', 'int', 'null'] }],
        // Mức nguy cơ dông của service2 (giờ; ngày = mức cao nhất trong ngày)
        ['thunderRisk', THUNDER_RISK],
        ['moonPhaseKey', enumOf(['NEW', 'WAXING_CRESCENT', 'FIRST_QUARTER', 'WAXING_GIBBOUS', 'FULL', 'WANING_GIBBOUS',
          'LAST_QUARTER', 'WANING_CRESCENT'], true)],
        ['sunrise', DATE_N],
        ['sunset', DATE_N]
      ])
  )
};
// Phiên bản bộ chỉ số của service2 (hourly_forecasts, daily_forecasts, observed_weather_history): 2 = pressure là áp suất
// mực nước biển (pressure_msl); thiếu = phiên bản 1 (pressure là áp suất bề mặt).
const METRICS_VERSION = { bsonType: ['int', 'long', 'null'], minimum: 1 };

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

// Vùng khí hậu (UC3.2): _id = mã vùng KTTV (B1..B4, N1..N3), regionCodes = mã các tỉnh thành viên (theo tỉnh lỵ, mỗi tỉnh đúng
// một vùng). simulation-service seed khi khởi động nếu collection rỗng (classpath:seed/climate-zones.json, giống
// 03_seed_weather_db.js). geometry để null (FE tô màu các tỉnh thành viên).
define('meteorological_zones', schema(['name'], {
  _id: STR,
  name: STR,
  geometry: { ...AREA, bsonType: ['object', 'null'] },
  description: STR_N,
  regionCodes: STR_ARR,
  updatedAt: DATE_N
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

// Phiên bản model AI (UC5.4, simulation-service /api/v1/data/models; ai-engine nạp mọi bản DEPLOYED, artifactPath = thư mục
// chứa model.json). Mỗi purpose tối đa một bản DEPLOYED: triển khai bản mới -> bản DEPLOYED cũ cùng purpose chuyển RETIRED.
// metrics / trainingInfo: object tự do (RMSE, MAE..., epochs, dữ liệu huấn luyện...).
define('ai_model_versions', schema(['name', 'version', 'purpose', 'status'], {
  name: STR,
  version: STR,
  purpose: enumOf(['SIMULATION']),   // chỉ dùng model AI để mô phỏng (không có dự báo bằng AI)
  status: enumOf(['DRAFT', 'TRAINING', 'TESTING', 'DEPLOYED', 'RETIRED']),
  framework: STR_N,
  metrics: OBJ_N,
  trainingInfo: OBJ_N,
  artifactPath: STR_N,
  changelog: STR_N,
  deployedAt: DATE_N,
  createdBy: STR_N,
  createdAt: DATE,
  updatedAt: DATE_N
}), [
  [{ name: 1, version: 1 }, { name: 'ux_models_name_version', unique: true }],
  [{ purpose: 1, status: 1 }, { name: 'ix_models_purpose_status' }]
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
  [{ status: 1 }, { name: 'ix_ingest_status' }],
  // Nhật ký thu thập chỉ giữ 90 ngày
  [{ collectedAt: 1 }, { name: 'ttl_ingest_collected', expireAfterSeconds: 7776000 }]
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

// Time-series, tự xóa sau 365 ngày (service1 app.retention.weather-grid-data; dữ liệu huấn luyện AI nên giữ dài). MongoDB không
// cho gắn validator vào time-series nên không có $jsonSchema.
// Ước lượng: 139 điểm lưới × 8 lượt/ngày (job 3 giờ) × 365 ngày ≈ 406 nghìn bản ghi × ~230 byte BSON ≈ 93 MB/năm (trên đĩa
// nhỏ hơn nhiều nhờ nén time-series) - dưới ngân sách ~1 GB/năm kể cả khi tăng lên mỗi giờ (~280 MB/năm).
// { observedAt: date, meta: { gridId: "<lat>,<lon>", sourceCode }, metrics: { temp, cloudCover, windSpeed, ... } }
// service1 ghi giá trị giờ hiện tại của dự báo lưới (job 3 giờ, observedAt = đầu giờ).
define('weather_grid_data', null, [
  [{ 'meta.gridId': 1, observedAt: -1 }, { name: 'ix_grid_data_point_time' }]
], {
  timeseries: { timeField: 'observedAt', metaField: 'meta', granularity: 'minutes' },
  expireAfterSeconds: 31536000
});

// Dự báo 48 giờ theo giờ của điểm lưới (pointId = "<lat>,<lon>", kind GRID) và 34 điểm tỉnh (pointId = mã tỉnh, kind
// PROVINCE): service1 job 3 giờ (16 biến: temp, feelsLike, humidity, dewPoint, precipitation, precipitationProbability,
// cloudCover, windSpeed km/h, windDirection, windGusts km/h, pressure hPa MSL, visibility km, uvIndex, cape, weatherCode,
// isDay), upsert theo (pointId, time). Tự xóa khi giờ dự báo đã qua 1 ngày.
define('weather_grid_forecast', schema(['pointId', 'kind', 'time', 'issuedAt', 'metrics'], {
  pointId: { bsonType: 'string', minLength: 1 },
  kind: enumOf(['GRID', 'PROVINCE']),
  time: DATE,
  issuedAt: DATE,
  metrics: METRICS
}), [
  [{ pointId: 1, time: 1 }, { name: 'ux_grid_forecast_point_time', unique: true }],
  [{ time: 1 }, { name: 'ttl_grid_forecast_time', expireAfterSeconds: 86400 }],
  [{ issuedAt: -1 }, { name: 'ix_grid_forecast_issued' }]
]);

// ======================= Biển, bão, lũ sông (service1) =======================

// Dự báo biển (Open-Meteo Marine) của một điểm, _id = mã điểm của app.marine.points ("coast-<mã tỉnh>" ngoài khơi tỉnh ven
// biển, "hoang-sa", "truong-sa", "tonkin-gulf"...). Job 3 giờ ghi đè cả bản ghi (7 ngày theo giờ + theo ngày); tự xóa khi
// issuedAt quá 2 ngày. Đơn vị: sóng m, chu kỳ s, hướng độ, nhiệt độ nước °C, dòng chảy m/s, mực nước m.
const MARINE_HOUR = {
  bsonType: 'object',
  required: ['time'],
  properties: Object.fromEntries([['time', DATE]].concat(
    ['waveHeight', 'waveDirection', 'wavePeriod', 'windWaveHeight', 'swellWaveHeight', 'swellWaveDirection', 'swellWavePeriod',
      'seaSurfaceTemperature', 'currentVelocity', 'currentDirection', 'seaLevel'].map(k => [k, { bsonType: NUM_N }])))
};
const DATE_TEXT = { bsonType: 'string', pattern: '^[0-9]{4}-[0-9]{2}-[0-9]{2}$' };
define('marine_forecasts', schema(['kind', 'lat', 'lon', 'issuedAt', 'hourly'], {
  _id: { bsonType: 'string', minLength: 1 },
  provinceCode: STR_N,
  kind: enumOf(['COAST', 'SEA']),
  lat: { bsonType: NUM },
  lon: { bsonType: NUM },
  gridLat: { bsonType: NUM_N },
  gridLon: { bsonType: NUM_N },
  issuedAt: DATE,
  hourly: { bsonType: 'array', items: MARINE_HOUR },
  daily: {
    bsonType: 'array',
    items: {
      bsonType: 'object',
      required: ['date'],
      properties: {
        date: DATE_TEXT,
        waveHeightMax: { bsonType: NUM_N },
        waveDirectionDominant: { bsonType: NUM_N },
        wavePeriodMax: { bsonType: NUM_N }
      }
    }
  }
}), [
  [{ provinceCode: 1 }, { name: 'ix_marine_province' }],
  [{ issuedAt: 1 }, { name: 'ttl_marine_issued', expireAfterSeconds: 172800 }]
]);

// Bão / áp thấp nhiệt đới từ GDACS (EC-JRC/UN), _id = eventid của GDACS. Job 30 phút ghi đè cả bản ghi các cơn có đường đi qua
// 95-140°E, 0-30°N, còn hoạt động hoặc tan chưa quá 7 ngày. Gió km/h (gió duy trì), khoảng cách km, thời gian UTC.
// category theo thang Việt Nam (gió duy trì lớn nhất đã đạt). Điểm đường đi có thêm distanceKm (tới đất liền VN / Hoàng Sa /
// Trường Sa), inEastSea, regionCodes (tỉnh ven biển gần) cho cảnh báo STORM. Tự xóa khi updatedAt quá 60 ngày.
const STORM_CATEGORY = enumOf(['LOW', 'TROPICAL_DEPRESSION', 'STORM', 'SEVERE_STORM', 'VERY_SEVERE_STORM', 'SUPER_TYPHOON'], true);
const TRACK_POINT = {
  bsonType: 'object',
  required: ['time', 'lat', 'lon'],
  properties: {
    time: DATE,
    lat: { bsonType: NUM },
    lon: { bsonType: NUM },
    windKmh: { bsonType: NUM_N },
    category: STORM_CATEGORY,
    forecast: BOOL,
    distanceKm: { bsonType: NUM_N },
    inEastSea: BOOL,
    regionCodes: STR_ARR
  }
};
define('tropical_cyclones', schema(['name', 'active', 'updatedAt', 'fetchedAt', 'track'], {
  _id: { bsonType: 'string', minLength: 1 },
  episodeId: { bsonType: ['int', 'long', 'null'] },
  name: { bsonType: 'string', minLength: 1 },
  alertLevel: enumOf(['GREEN', 'ORANGE', 'RED'], true),
  active: BOOL,
  category: STORM_CATEGORY,
  maxWindKmh: { bsonType: NUM_N },
  affectsVietnam: BOOL,
  nearestDistanceKm: { bsonType: NUM_N },
  startedAt: DATE_N,
  updatedAt: DATE,
  fetchedAt: DATE,
  position: { ...TRACK_POINT, bsonType: ['object', 'null'] },
  track: { bsonType: 'array', items: TRACK_POINT },
  // Nón dự báo: GeoJSON Polygon / MultiPolygon của GDACS (không index)
  cone: OBJ_N
}), [
  [{ updatedAt: 1 }, { name: 'ttl_storm_updated', expireAfterSeconds: 5184000 }]
]);

// Tin thời tiết từ báo điện tử (service1, job đọc RSS), _id = UUID theo đường dẫn bài. Chỉ tiêu đề / mô tả / ảnh do RSS cung cấp
// và đường dẫn bài gốc, không có toàn văn. TTL 7 ngày theo publishedAt (app.news.retention).
define('news_articles', schema(['source', 'title', 'link', 'publishedAt', 'fetchedAt'], {
  _id: { bsonType: 'string', minLength: 1 },
  source: { bsonType: 'string', minLength: 1 },
  title: { bsonType: 'string', minLength: 1 },
  summary: STR_N,
  link: { bsonType: 'string', pattern: '^https?://' },
  imageUrl: { bsonType: ['string', 'null'], pattern: '^https?://' },
  publishedAt: DATE,
  fetchedAt: DATE
}), [
  [{ publishedAt: 1 }, { name: 'ttl_news_published', expireAfterSeconds: 604800 }]
]);

// Trạm sông (GloFAS qua Open-Meteo Flood API), _id = mã trạm của app.flood.stations. location = ô GloFAS đã dò (lưu lượng
// trung bình lớn nhất trong ±0,15° quanh điểm gốc). thresholds = phân vị 50 / 90 / 98 lưu lượng ngày của 3 năm gần nhất (m³/s),
// tính một lần, tính lại sau 365 ngày. Mức HIGH (>= P90) / VERY_HIGH (>= P98) là mức TƯƠNG ĐỐI, không phải báo động BĐ1-BĐ3.
define('river_stations', schema(['name', 'river', 'provinceCode', 'location'], {
  _id: { bsonType: 'string', minLength: 1 },
  name: { bsonType: 'string', minLength: 1 },
  river: { bsonType: 'string', minLength: 1 },
  provinceCode: { bsonType: 'string', pattern: '^[0-9]{2}$' },
  location: POINT,
  referenceDischarge: { bsonType: NUM_N },
  thresholds: {
    bsonType: ['object', 'null'],
    properties: {
      p50: { bsonType: NUM_N },
      p90: { bsonType: NUM_N },
      p98: { bsonType: NUM_N },
      from: { ...DATE_TEXT, bsonType: ['string', 'null'] },
      to: { ...DATE_TEXT, bsonType: ['string', 'null'] },
      days: { bsonType: ['int', 'long', 'null'] },
      computedAt: DATE_N
    }
  },
  updatedAt: DATE
}), [
  [{ location: '2dsphere' }, { name: 'geo_river_station_location' }],
  [{ provinceCode: 1 }, { name: 'ix_river_station_province' }]
]);

// Lưu lượng sông theo ngày của một trạm, _id = mã trạm: job hằng ngày ghi đè cả bản ghi (7 ngày qua + 30 ngày tới). discharge
// = river_discharge của GloFAS, dischargeMax / dischargeMin = lớn nhất / nhỏ nhất của dự báo tổ hợp (m³/s). Tự xóa khi issuedAt
// quá 7 ngày.
define('river_discharge', schema(['issuedAt', 'daily'], {
  _id: { bsonType: 'string', minLength: 1 },
  provinceCode: STR_N,
  issuedAt: DATE,
  daily: {
    bsonType: 'array',
    items: {
      bsonType: 'object',
      required: ['date'],
      properties: {
        date: DATE_TEXT,
        discharge: { bsonType: NUM_N },
        dischargeMax: { bsonType: NUM_N },
        dischargeMin: { bsonType: NUM_N }
      }
    }
  }
}), [
  [{ provinceCode: 1 }, { name: 'ix_river_discharge_province' }],
  [{ issuedAt: 1 }, { name: 'ttl_river_discharge_issued', expireAfterSeconds: 604800 }]
]);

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
  metricsVersion: METRICS_VERSION,
  sourceType: enumOf(['AI_MODEL', 'EXTERNAL_API']),
  sourceCode: STR_N,
  modelVersionId: REF_N,
  createdAt: DATE
});

// Chỉ service2 ghi (dự báo Open-Meteo: sourceType EXTERNAL_API, sourceCode OPEN_METEO, không có modelVersionId). Cảnh báo của
// service1 đọc qua API service2 (GET /api/v1/forecast/hourly), service1 không ghi collection này.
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

// Lưu trữ dự báo cho huấn luyện / đánh giá AI (service2 ghi): mỗi lượt nạp Open-Meteo thành công của một TỈNH ghi một document
// (regionCode, issuedAt) trước khi lượt cũ bị xóa khỏi hourly_forecasts. series.<chỉ số>[i] = giá trị tại startTime + i giờ
// (i < leadHours ≤ app.forecast.archive.max-lead-hours, mặc định 72), thiếu -> null; đơn vị như hourly_forecasts.metrics.
// Giữ vĩnh viễn; TTL ttl_archive_created (theo createdAt) chỉ do service2 tạo khi cấu hình app.forecast.archive.retention.
const SERIES = { bsonType: 'array', items: { bsonType: NUM_N } };
define('forecast_archive', schema(
  ['regionCode', 'issuedAt', 'sourceType', 'startTime', 'stepHours', 'leadHours', 'series', 'createdAt'], {
    regionCode: { bsonType: 'string', pattern: '^[0-9]{2}$' },
    issuedAt: DATE,
    sourceType: enumOf(['AI_MODEL', 'EXTERNAL_API']),
    sourceCode: STR_N,
    startTime: DATE,
    stepHours: { bsonType: ['int', 'long'], minimum: 1 },
    leadHours: { bsonType: ['int', 'long'], minimum: 1 },
    series: {
      bsonType: 'object',
      properties: Object.fromEntries(['temp', 'humidity', 'precipitation', 'windSpeed', 'pressure', 'cloudCover', 'dewPoint',
        'windDirection', 'windGusts', 'weatherCode'].map(k => [k, SERIES]))
    },
    metricsVersion: METRICS_VERSION,
    createdAt: DATE
  }), [
  [{ regionCode: 1, issuedAt: 1 }, { name: 'ux_archive_region_issue', unique: true }],
  [{ regionCode: 1, startTime: 1 }, { name: 'ix_archive_region_start' }]
]);

// Time-series, giữ lâu dài (dùng để đánh giá mô phỏng, huấn luyện mô hình). Không có validator (như trên).
// { observedAt: date, meta: { regionCode, granularity: "HOURLY"|"DAILY", sourceCode }, metrics: {...}, metricsVersion: int }
// (metricsVersion 2 = pressure là áp suất mực nước biển; thiếu = phiên bản 1, pressure là áp suất bề mặt).
define('observed_weather_history', null, [
  [{ 'meta.regionCode': 1, 'meta.granularity': 1, observedAt: -1 }, { name: 'ix_history_region_time' }]
], {
  timeseries: { timeField: 'observedAt', metaField: 'meta', granularity: 'hours' }
});

// ======================= Mô phỏng =======================
// simulation-service (/api/v1/simulation/**) là nơi ghi duy nhất của bốn collection dưới đây; index do MongoIndexInitializer
// của simulation-service tạo cùng tên. Tham chiếu (scenarioId, sessionId, modelVersionId) lưu dạng chuỗi hex.

// Kịch bản (UC3.1, UC3.6). areaType PROVINCE (targetRegionCode) | ZONE (targetZoneCode) | CUSTOM (customAreas: polygon tự vẽ,
// affectedRegionCodes = tỉnh giao polygon theo $geoIntersects trên administrative_boundaries). regionCodes = các tỉnh kịch
// bản bao phủ. period = [start, end), hours = số giờ (start làm tròn đầu giờ). adjustedParams: khóa tham số
// (temperature, humidity, precipitation, windSpeed, pressure, cloudCover) -> giá trị (DELTA / PERCENT theo app.simulation.params).
define('simulation_scenarios', schema(['name', 'createdBy', 'status'], {
  name: { bsonType: 'string', minLength: 1 },
  description: STR_N,
  createdBy: STR,
  areaType: enumOf(['PROVINCE', 'ZONE', 'CUSTOM'], true),
  targetZoneCode: STR_N,
  targetRegionCode: STR_N,
  regionCodes: STR_ARR,
  period: {
    bsonType: ['object', 'null'],
    properties: { start: DATE, end: DATE, hours: { bsonType: ['int', 'long', 'null'], minimum: 1 } }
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

// Một lần chạy (UC3.4). Ảnh chụp kịch bản lúc chạy (scenarioName, regionCodes, periodStart / periodEnd, adjustedParams,
// areaAdjustments) và model (modelName, modelVersion) để kết quả ổn định khi kịch bản / model đổi sau đó. progress 0-100.
// FAILED: errorCode = khóa i18n, errorMessage = chi tiết kỹ thuật. evaluation = tóm tắt lần đánh giá gần nhất (UC3.5):
// { evaluatedAt, hoursEvaluated, hoursTotal, regions, metrics: [{metricType, mae, rmse, bias, n}], byRegion: [...] }.
define('simulation_sessions', schema(['scenarioId', 'runBy', 'status'], {
  scenarioId: REF,
  scenarioName: STR_N,
  runBy: STR,
  modelVersionId: REF_N,
  modelName: STR_N,
  modelVersion: STR_N,
  status: enumOf(['QUEUED', 'RUNNING', 'COMPLETED', 'FAILED', 'CANCELLED']),
  progress: { bsonType: ['int', 'long', 'null'], minimum: 0, maximum: 100 },
  forecastHours: { bsonType: ['int', 'long', 'null'], minimum: 1 },
  note: STR_N,
  regionCodes: STR_ARR,
  periodStart: DATE_N,
  periodEnd: DATE_N,
  adjustedParams: OBJ_N,
  areaAdjustments: {
    bsonType: 'array',
    items: { bsonType: 'object', properties: { name: STR_N, regionCodes: STR_ARR, params: OBJ_N } }
  },
  errorCode: STR_N,
  errorMessage: STR_N,
  evaluation: OBJ_N,
  createdAt: DATE,
  startedAt: DATE_N,
  finishedAt: DATE_N
}), [
  [{ scenarioId: 1, createdAt: -1 }, { name: 'ix_sessions_scenario' }],
  [{ runBy: 1, createdAt: -1 }, { name: 'ix_sessions_runby' }],
  [{ status: 1, createdAt: 1 }, { name: 'ix_sessions_status' }],
  [{ modelVersionId: 1 }, { name: 'ix_sessions_model' }]
]);

// Kết quả của một tỉnh tại một giờ: predictedMetrics (ai-engine) và baselineMetrics / baselineSource (FORECAST |
// FORECAST_ARCHIVE | OBSERVED | null) = baseline đã gửi engine trong lần chạy. Sáu chỉ số: temp, humidity, precipitation,
// windSpeed (m/s), pressure, cloudCover.
define('simulation_results', schema(['sessionId', 'regionCode', 'forecastHour', 'predictedMetrics'], {
  sessionId: REF,
  regionCode: STR,
  forecastHour: DATE,
  predictedMetrics: METRICS,
  baselineMetrics: { ...METRICS, bsonType: ['object', 'null'] },
  baselineSource: enumOf(['FORECAST', 'FORECAST_ARCHIVE', 'OBSERVED'], true),
  createdAt: DATE_N
}), [
  [{ sessionId: 1, forecastHour: 1, regionCode: 1 }, { name: 'ux_sim_results', unique: true }],
  [{ sessionId: 1, regionCode: 1, forecastHour: 1 }, { name: 'ix_sim_results_region' }]
]);

// Cặp dự đoán / quan trắc (observed_weather_history HOURLY) của một chỉ số; error = predictedValue − actualValue. Đánh giá
// lại thì xóa và ghi lại toàn bộ của phiên.
define('simulation_evaluations', schema(['sessionId', 'regionCode', 'evalTime', 'metricType'], {
  sessionId: REF,
  regionCode: STR,
  evalTime: DATE,
  metricType: STR,
  predictedValue: { bsonType: NUM_N },
  actualValue: { bsonType: NUM_N },
  error: { bsonType: NUM_N },
  // Dự báo gốc (baseline đã lưu khi chạy) và sai số của nó; chỉ có khi baseline của giờ đó là dự báo, không phải quan trắc.
  baselineValue: { bsonType: NUM_N },
  baselineError: { bsonType: NUM_N },
  createdAt: DATE_N
}), [
  [{ sessionId: 1, regionCode: 1, evalTime: 1, metricType: 1 }, { name: 'ux_sim_eval', unique: true }]
]);

// Yêu cầu xuất Excel (UC5.3, simulation-service /api/v1/data/exports). dataset OBSERVATIONS | INGESTIONS |
// SIMULATION_RESULTS; filterCriteria = { dataset, regionCodes, from, to, metrics, sessionId }; locale = ngôn ngữ tiêu đề cột
// (Accept-Language lúc tạo). File .xlsx ở app.exports.dir; COMPLETED quá expiresAt (app.exports.retention) -> xóa file, EXPIRED.
define('export_jobs', schema(['requestedBy', 'status', 'format'], {
  requestedBy: STR,
  requestedByName: STR_N,
  status: enumOf(['PENDING', 'RUNNING', 'COMPLETED', 'FAILED', 'EXPIRED']),
  format: enumOf(['XLSX', 'CSV']),
  dataset: enumOf(['OBSERVATIONS', 'INGESTIONS', 'SIMULATION_RESULTS'], true),
  filterCriteria: OBJ_N,
  locale: STR_N,
  resultFilePath: STR_N,
  fileName: STR_N,
  fileSize: { bsonType: NUM_N },
  rowCount: { bsonType: NUM_N },
  truncated: { bsonType: ['bool', 'null'] },
  errorCode: STR_N,
  errorMessage: STR_N,
  createdAt: DATE,
  startedAt: DATE_N,
  finishedAt: DATE_N,
  expiresAt: DATE_N
}), [
  [{ requestedBy: 1, createdAt: -1 }, { name: 'ix_export_owner' }],
  [{ status: 1, expiresAt: 1 }, { name: 'ix_export_status_expires' }]
]);

// ======================= Người dùng: tùy chọn, vị trí, tìm kiếm =======================

const SEVERITIES = ['INFO', 'WARNING', 'DANGER'];

// _id = userId. Danh sách vùng theo dõi nhúng dạng mảng mã.
// service1 (địa điểm yêu thích, PUT /api/v1/geo/favorites[/commute]) chỉ $set watchedRegionCodes (mã tỉnh), commuteWindows và
// updatedAt; số khung giờ (1-3) và start < end do service kiểm tra.
// service1 (PUT /api/v1/notifications/settings) $set notifications = phần chung của cài đặt thông báo: bật / tắt tổng, phạm vi
// FAVORITES (tỉnh yêu thích + vị trí mặc định) | DEFAULT (chỉ vị trí mặc định), mức tối thiểu của cảnh báo, giờ yên lặng;
// createdAt = lần lưu đầu (mốc nhận thông báo hệ thống), cùng lúc $set defaultRegionCode (vị trí mặc định người dùng chọn, null =
// bỏ chọn). Bật / tắt từng loại nằm ở notification_settings. Chưa lưu thì service1
// dùng mặc định app.notification.defaults (bật; SEVERE_WEATHER, TEMPERATURE_ALERT, RAIN_ALERT, SYSTEM bật, DAILY_SUMMARY tắt;
// FAVORITES; WARNING; giờ yên lặng tắt 22:00-06:00).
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
  notifications: {
    bsonType: 'object',
    properties: {
      enabled: BOOL,
      scope: enumOf(['FAVORITES', 'DEFAULT']),
      minLevel: enumOf(SEVERITIES),
      // Giờ địa phương; start > end là khung qua nửa đêm, start = end khi bật bị service từ chối.
      quietHours: {
        bsonType: 'object',
        required: ['enabled', 'start', 'end'],
        properties: { enabled: BOOL, start: HHMM, end: HHMM }
      },
      createdAt: DATE,
      updatedAt: DATE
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

// service1 (/api/v1/notifications) là nơi ghi duy nhất của ba collection dưới đây. Loại: SEVERE_WEATHER (dông, mưa lớn, gió mạnh,
// bão, lũ, biển động, băng giá, sương mù), TEMPERATURE_ALERT (nắng nóng, rét), RAIN_ALERT (mưa giờ đi làm), DAILY_SUMMARY (bản tin
// sáng), SYSTEM (quản trị viên gửi); SIMULATION giữ chỗ. Hiện chỉ có kênh IN_APP (EMAIL / SMS / PUSH giữ chỗ).
const NOTIFY_TYPES = ['SEVERE_WEATHER', 'RAIN_ALERT', 'TEMPERATURE_ALERT', 'DAILY_SUMMARY', 'SIMULATION', 'SYSTEM'];
const CHANNELS = ['IN_APP', 'EMAIL', 'SMS', 'PUSH'];

// Bật / tắt từng loại thông báo của người dùng: mỗi (userId, notificationType, channel IN_APP, regionCode null) một dòng, service1
// ghi đủ 5 loại (trừ SIMULATION) khi người dùng lưu cài đặt; phần chung nằm ở user_preferences.notifications.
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

// Một sự kiện dùng chung cho nhiều người (vd. một cảnh báo của một tỉnh trong một ngày). dedupeKey (unique) chống trùng khi job
// sinh lại: "ADVISORY:<loại cảnh báo>:<mã tỉnh>:<ngày bắt đầu yyyy-MM-dd>:<level>", "RAIN:<mã tỉnh>:<ngày>:<HH:mm-HH:mm>",
// "DAILY:<mã tỉnh>:<ngày>", "SYSTEM:<uuid>". title / content lưu bản tiếng Việt; messageKey + params để service1 dịch lại theo
// Accept-Language (khóa <messageKey>.title / .content; phần tử params là giá trị hoặc khóa lồng { key, args }); thông báo hệ thống
// không có messageKey (trả nguyên văn). audience ALL (thông báo hệ thống: user_notifications tạo lười khi người dùng lấy danh sách /
// đếm) | REGION (theo tỉnh regionCode). link = đường dẫn FE (vd. /forecast?region=01). expiresAt = hết hiệu lực + retention
// (app.notification.retention, mặc định 7 ngày; thông báo hệ thống: createdAt + expiresInHours) -> TTL.
define('notification_events', schema(['type', 'severity', 'title', 'createdAt'], {
  type: enumOf(NOTIFY_TYPES),
  severity: enumOf(SEVERITIES),
  title: { bsonType: 'string', minLength: 1 },
  content: STR_N,
  messageKey: STR_N,
  params: { bsonType: ['array', 'null'] },
  regionCode: STR_N,
  audience: enumOf(['ALL', 'REGION'], true),
  link: STR_N,
  dedupeKey: STR_N,
  // userId của quản trị viên gửi (SYSTEM); null với thông báo do hệ thống sinh.
  createdBy: STR_N,
  relatedEntity: STR_N,
  relatedId: { bsonType: ['string', 'objectId', 'null'] },
  createdAt: DATE,
  expiresAt: DATE_N
}), [
  [{ dedupeKey: 1 }, { name: 'ux_events_dedupe', unique: true, partialFilterExpression: { dedupeKey: { $type: 'string' } } }],
  [{ type: 1, audience: 1, createdAt: -1 }, { name: 'ix_events_type_time' }],
  [{ regionCode: 1, createdAt: -1 }, { name: 'ix_events_region_time' }],
  [{ expiresAt: 1 }, { name: 'ttl_events_expires', expireAfterSeconds: 0 }]
]);

// Thông báo của từng người: (userId, eventId) unique. type, eventCreatedAt, expiresAt chép từ sự kiện (lọc / sắp danh sách không cần
// join, TTL dọn cùng sự kiện). deleted = người dùng đã xóa khỏi danh sách (giữ bản ghi để job không tạo lại).
define('user_notifications', schema(['userId', 'eventId', 'isRead'], {
  userId: STR,
  eventId: REF,
  channel: enumOf(CHANNELS, true),
  type: enumOf(NOTIFY_TYPES, true),
  isRead: BOOL,
  deleted: BOOL,
  deliveredAt: DATE,
  readAt: DATE_N,
  eventCreatedAt: DATE_N,
  expiresAt: DATE_N
}), [
  [{ userId: 1, eventId: 1 }, { name: 'ux_user_notification', unique: true }],
  [{ userId: 1, isRead: 1, deliveredAt: -1 }, { name: 'ix_unread' }],
  [{ userId: 1, eventCreatedAt: -1 }, { name: 'ix_user_notifications_list' }],
  [{ expiresAt: 1 }, { name: 'ttl_user_notifications_expires', expireAfterSeconds: 0 }]
]);

// Thiết bị nhận thông báo đẩy (app mobile, Firebase Cloud Messaging): mỗi FCM registration token một bản ghi (unique; token đăng
// ký bởi người khác thì chuyển userId). App gọi đăng ký mỗi lần mở -> lastSeenAt; quá 60 ngày không mở thì TTL xóa
// (app.notification.push.device-ttl, service1 đồng bộ khi khởi động). locale: ngôn ngữ nội dung đẩy.
define('user_devices', schema(['token', 'userId', 'platform', 'lastSeenAt'], {
  token: { bsonType: 'string', minLength: 1, maxLength: 4096 },
  userId: STR,
  platform: enumOf(['ANDROID', 'IOS', 'WEB']),
  locale: STR_N,
  appVersion: STR_N,
  createdAt: DATE_N,
  lastSeenAt: DATE
}), [
  [{ token: 1 }, { name: 'ux_devices_token', unique: true }],
  [{ userId: 1, lastSeenAt: -1 }, { name: 'ix_devices_user' }],
  [{ lastSeenAt: 1 }, { name: 'ttl_devices_last_seen', expireAfterSeconds: 5184000 }]
]);

// ======================= Chatbot (M4) =======================

// Hội thoại của người dùng; các trường last* là ngữ cảnh cho câu hỏi tiếp theo. Lịch sử giữ 7 ngày (app.chat.retention của
// chatbot-service): hội thoại tính từ tin nhắn cuối, tin nhắn tính từ lúc gửi.
define('chat_conversations', schema(['userId', 'createdAt', 'updatedAt'], {
  userId: STR,
  title: STR_N,
  lastIntent: STR_N,
  lastTimeScope: enumOf(['TODAY', 'TOMORROW', 'DAY_AFTER_TOMORROW', 'MULTI_DAY'], true),
  lastRegionCode: STR_N,
  lastProvinceCode: STR_N,
  lastRegionName: STR_N,
  lastAdjustments: OBJ_N,
  lastHours: { bsonType: ['int', 'long', 'null'] },
  createdAt: DATE,
  updatedAt: DATE
}), [
  [{ userId: 1, updatedAt: -1 }, { name: 'ix_chat_conv_user_updated' }],
  [{ updatedAt: 1 }, { name: 'ttl_chat_conv_updated', expireAfterSeconds: 604800 }]
]);

define('chat_messages', schema(['conversationId', 'role', 'content', 'createdAt'], {
  conversationId: STR,
  role: enumOf(['USER', 'ASSISTANT']),
  content: STR,
  intent: STR_N,
  metadata: OBJ_N,
  // Thẻ mô phỏng chờ người dùng xác nhận
  pendingAction: {
    bsonType: ['object', 'null'],
    properties: { status: enumOf(['PENDING', 'CONFIRMED', 'CANCELLED', 'FAILED']), modifications: OBJ_N }
  },
  createdAt: DATE
}), [
  [{ conversationId: 1, createdAt: 1 }, { name: 'ix_chat_msg_conv_created' }],
  [{ createdAt: 1 }, { name: 'ttl_chat_msg_created', expireAfterSeconds: 604800 }]
]);

// ======================= Hệ thống: khóa job, nhật ký =======================

// Khóa lượt chạy job của service1 (thời tiết tỉnh, dự báo lưới, cảnh báo, biển, bão, lũ, ngưỡng lũ): _id = "<job>:<mốc bắt đầu lượt ISO-8601>", chỉ instance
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
