/*
 * Dữ liệu ban đầu cho weather_db: nguồn dữ liệu, 4 lớp bản đồ, 34 tỉnh/thành (ranh giới sau 01/07/2025).
 *   mongosh "mongodb://localhost:27017" --file database/mongodb/03_seed_weather_db.js
 * Chạy sau 02_init_weather_db.js. Đổi tên DB bằng biến môi trường WF_DB.
 *
 * Idempotent: mọi bản ghi đều upsert theo _id, chạy lại không tạo trùng.
 * Ranh giới đọc từ data/provinces-34.geojson (đã sửa hình học để 2dsphere chấp nhận,
 * xem tools/repair_provinces.py).
 */
const fs = require('fs');
const path = require('path');

const DB_NAME = process.env.WF_DB || 'weather_db';
const GEOJSON_PATH = process.env.WF_PROVINCES_GEOJSON || path.join(__dirname, 'data', 'provinces-34.geojson');
const target = db.getSiblingDB(DB_NAME);
const now = new Date();

// ---------- Nguồn dữ liệu ----------
// status/config/lastSyncAt chỉ đặt khi thêm mới để không ghi đè thay đổi của quản trị viên.
const sources = [
  {
    _id: 'OPEN_METEO',
    name: 'Open-Meteo Forecast API',
    type: 'EXTERNAL_API',
    connectionMethod: 'REST',
    endpointUrl: 'https://api.open-meteo.com/v1/forecast',
    coverageArea: 'Toàn cầu',
    config: { timezone: 'Asia/Bangkok', forecastDays: 10, pastDays: 1 }
  },
  {
    _id: 'OPEN_METEO_ARCHIVE',
    name: 'Open-Meteo Historical (ERA5)',
    type: 'EXTERNAL_API',
    connectionMethod: 'REST',
    endpointUrl: 'https://archive-api.open-meteo.com/v1/archive',
    coverageArea: 'Toàn cầu',
    config: { timezone: 'Asia/Bangkok' }
  },
  {
    _id: 'RAINVIEWER',
    name: 'RainViewer Radar',
    type: 'RADAR',
    connectionMethod: 'REST',
    endpointUrl: 'https://api.rainviewer.com/public/weather-maps.json',
    coverageArea: 'Toàn cầu',
    config: { tileSize: 256, colorScheme: 2, smooth: 1, snow: 1 }
  }
];
const sourceResult = target.weather_data_sources.bulkWrite(sources.map(({ _id, config, ...fields }) => ({
  updateOne: {
    filter: { _id },
    update: {
      $set: { ...fields, updatedAt: now },
      $setOnInsert: { config, status: 'ACTIVE', lastSyncAt: null, createdAt: now }
    },
    upsert: true
  }
})));

// ---------- Lớp bản đồ (thang màu dùng chung với frontend) ----------
// active chỉ đặt khi thêm mới để lớp đã bị quản trị viên tắt không bị bật lại.
const layers = [
  {
    _id: 'temp', displayName: 'Nhiệt độ', metricField: 'temp', unit: '°C', sortOrder: 1,
    stops: [[-10, '#3b82f6'], [0, '#22d3ee'], [15, '#4ade80'], [25, '#facc15'], [32, '#f97316'], [45, '#dc2626']],
    ticks: [-10, 0, 15, 30, 45]
  },
  {
    _id: 'cloud', displayName: 'Mây', metricField: 'cloudCover', unit: '%', sortOrder: 2,
    stops: [[0, '#e0f2fe'], [40, '#a5b4c8'], [100, '#475569']],
    ticks: [0, 25, 50, 75, 100]
  },
  {
    _id: 'wind', displayName: 'Gió', metricField: 'windSpeed', unit: 'km/h', sortOrder: 3,
    stops: [[0, '#d1fae5'], [10, '#34d399'], [20, '#0ea5e9'], [30, '#6366f1'], [50, '#a21caf']],
    ticks: [0, 10, 20, 30, 50]
  },
  {
    _id: 'rain', displayName: 'Mưa', metricField: 'precipitation', unit: 'mm', sortOrder: 4,
    stops: [[0, '#eef2f7'], [1, '#bae6fd'], [5, '#38bdf8'], [15, '#2563eb'], [30, '#7c3aed'], [50, '#be185d']],
    ticks: [0, 5, 15, 30, 50]
  }
];
const layerResult = target.weather_layer_configs.bulkWrite(layers.map(({ _id, ...fields }) => ({
  updateOne: { filter: { _id }, update: { $set: { ...fields, updatedAt: now }, $setOnInsert: { active: true } }, upsert: true }
})));

// ---------- 34 tỉnh/thành ----------
/** Tên không dấu, chữ thường, đ -> d: "Đà Nẵng" -> "da nang". */
function toSearchName(name) {
  return name.normalize('NFD').replace(/[̀-ͯ]/g, '')
    .replace(/đ/g, 'd').replace(/Đ/g, 'D')
    .toLowerCase().replace(/\s+/g, ' ').trim();
}

/** [minLon, minLat, maxLon, maxLat] của Polygon/MultiPolygon. */
function computeBbox(geometry) {
  const polygons = geometry.type === 'Polygon' ? [geometry.coordinates] : geometry.coordinates;
  const box = [Infinity, Infinity, -Infinity, -Infinity];
  polygons.forEach(rings => rings.forEach(ring => ring.forEach(([lon, lat]) => {
    if (lon < box[0]) box[0] = lon;
    if (lat < box[1]) box[1] = lat;
    if (lon > box[2]) box[2] = lon;
    if (lat > box[3]) box[3] = lat;
  })));
  return box;
}

const fc = JSON.parse(fs.readFileSync(GEOJSON_PATH, 'utf8'));
const effectiveFrom = new Date('2025-07-01T00:00:00Z');
const provinceOps = fc.features.map(({ properties: p, geometry }) => {
  const merged = (p.sap_nhap || '').trim();
  const hq = (p.tru_so || '').trim();
  return {
    replaceOne: {
      filter: { _id: p.ma_tinh },
      replacement: {
        name: p.ten_tinh,
        searchName: toSearchName(p.ten_tinh),
        level: 'PROVINCE',
        unitType: p.loai,
        parentCode: null,
        geometry,
        centroid: { type: 'Point', coordinates: [p.lon, p.lat] },
        bbox: computeBbox(geometry),
        areaKm2: p.dien_tich_km2 ?? null,
        population: p.dan_so ?? null,
        headquarters: !hq || hq === 'Đang cập nhật' ? null : hq,
        mergedFrom: !merged || merged.toLowerCase() === 'không sáp nhập'
          ? [] : merged.split(',').map(s => s.trim()).filter(Boolean),
        effectiveFrom,
        source: 'weather_forecast_frontend/public/geo/vn-34-provinces.geojson'
      },
      upsert: true
    }
  };
});
if (provinceOps.length !== 34) {
  throw new Error(`File ${GEOJSON_PATH} có ${provinceOps.length} tỉnh, cần đúng 34`);
}
const provinceResult = target.administrative_boundaries.bulkWrite(provinceOps, { ordered: false });

// ---------- Tóm tắt ----------
const fmt = r => `upserted ${r.upsertedCount}, matched ${r.matchedCount}, modified ${r.modifiedCount}`;
print(`\n== seed ${DB_NAME} ==`);
print(`  weather_data_sources      ${fmt(sourceResult)}  (tổng ${target.weather_data_sources.countDocuments()})`);
print(`  weather_layer_configs     ${fmt(layerResult)}  (tổng ${target.weather_layer_configs.countDocuments()})`);
print(`  administrative_boundaries ${fmt(provinceResult)}  (tổng tỉnh ${target.administrative_boundaries.countDocuments({ level: 'PROVINCE' })})\n`);
