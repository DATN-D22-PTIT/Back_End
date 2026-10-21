/*
 * Dữ liệu ban đầu cho weather_db: nguồn dữ liệu, 12 lớp bản đồ, 34 tỉnh/thành (ranh giới sau 01/07/2025), 7 vùng khí hậu.
 *   mongosh "mongodb://localhost:27017" --file database/mongodb/03_seed_weather_db.js
 * Chạy sau 02_init_weather_db.js. Đổi tên DB bằng biến môi trường WF_DB.
 *
 * Idempotent: mọi bản ghi đều upsert theo _id, chạy lại không tạo trùng.
 * Ranh giới đọc từ data/provinces-34.geojson (đã sửa hình học để 2dsphere chấp nhận,
 * xem tools/repair_provinces.py). 34 tỉnh chỉ $set trường thuộc tính (tên, diện tích, dân số, trụ sở...), hình học chỉ ghi khi
 * thêm mới; không đụng trường do service1 GeoSeeder ghi (fullName, region, sourceVersion, hình học đã cập nhật...).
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
    _id: 'OPEN_METEO_MARINE',
    name: 'Open-Meteo Marine Weather API',
    type: 'EXTERNAL_API',
    connectionMethod: 'REST',
    endpointUrl: 'https://marine-api.open-meteo.com/v1/marine',
    coverageArea: 'Toàn cầu',
    config: { timezone: 'Asia/Ho_Chi_Minh', forecastDays: 7 }
  },
  {
    _id: 'OPEN_METEO_FLOOD',
    name: 'Open-Meteo Flood API (GloFAS)',
    type: 'EXTERNAL_API',
    connectionMethod: 'REST',
    endpointUrl: 'https://flood-api.open-meteo.com/v1/flood',
    coverageArea: 'Toàn cầu',
    config: { pastDays: 7, forecastDays: 30, thresholdYears: 3 }
  },
  {
    _id: 'GDACS',
    name: 'GDACS Tropical Cyclones',
    type: 'EXTERNAL_API',
    connectionMethod: 'REST',
    endpointUrl: 'https://www.gdacs.org/gdacsapi/api/events/geteventlist/SEARCH',
    coverageArea: 'Toàn cầu',
    config: { eventList: 'TC', box: [95, 0, 140, 30] }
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

// ---------- Lớp bản đồ (thang màu dùng chung với frontend, trùng service1 component/DefaultLayerCatalog) ----------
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
  },
  // Độ ẩm: khô (vàng nâu) -> ẩm (xanh lam); mốc 90 % là ngưỡng nồm ẩm.
  {
    _id: 'humidity', displayName: 'Độ ẩm', metricField: 'humidity', unit: '%', sortOrder: 5,
    stops: [[0, '#fef3c7'], [30, '#fde68a'], [50, '#a7f3d0'], [70, '#5eead4'], [90, '#38bdf8'], [100, '#1d4ed8']],
    ticks: [0, 25, 50, 75, 100]
  },
  // Khí áp mực biển: thấp (áp thấp / bão) tím - lam, 1013 hPa chuẩn xám nhạt, cao (không khí lạnh) cam - đỏ.
  {
    _id: 'pressure', displayName: 'Khí áp', metricField: 'pressure', unit: 'hPa', sortOrder: 6,
    stops: [[980, '#7c3aed'], [995, '#3b82f6'], [1005, '#67e8f9'], [1013, '#e5e7eb'], [1020, '#fbbf24'], [1030, '#ef4444']],
    ticks: [980, 1000, 1013, 1030]
  },
  // Tầm nhìn: < 1 km sương mù dày (ngưỡng cảnh báo FOG), 1-4 km mù, > 10 km quang.
  {
    _id: 'visibility', displayName: 'Tầm nhìn', metricField: 'visibility', unit: 'km', sortOrder: 7,
    stops: [[0, '#4b5563'], [1, '#9ca3af'], [4, '#cbd5e1'], [10, '#bae6fd'], [20, '#e0f2fe']],
    ticks: [0, 4, 10, 20]
  },
  // UV: thang màu WHO (0-2 thấp, 3-5 trung bình, 6-7 cao, 8-10 rất cao, 11+ cực cao).
  {
    _id: 'uv', displayName: 'Chỉ số UV', metricField: 'uvIndex', unit: 'UV', sortOrder: 8,
    stops: [[0, '#4ade80'], [3, '#facc15'], [6, '#f97316'], [8, '#ef4444'], [11, '#a855f7']],
    ticks: [0, 3, 6, 8, 11]
  },
  // Điểm sương: < 10 °C khô, 16-18 dễ chịu, > 21 oi bức, > 24 rất ngột ngạt.
  {
    _id: 'dewPoint', displayName: 'Điểm sương', metricField: 'dewPoint', unit: '°C', sortOrder: 9,
    stops: [[-5, '#93c5fd'], [10, '#a7f3d0'], [18, '#facc15'], [22, '#fb923c'], [25, '#ef4444'], [28, '#9f1239']],
    ticks: [0, 10, 18, 24, 28]
  },
  // Gió giật theo cấp Beaufort: 39 km/h (cấp 6), 62 (cấp 8), 89 (cấp 10), 118 (cấp 12).
  {
    _id: 'gusts', displayName: 'Gió giật', metricField: 'windGusts', unit: 'km/h', sortOrder: 10,
    stops: [[0, '#d1fae5'], [20, '#34d399'], [39, '#0ea5e9'], [62, '#6366f1'], [89, '#a21caf'], [118, '#be123c']],
    ticks: [0, 20, 39, 62, 89, 118]
  },
  // Nguy cơ dông theo CAPE: 300 / 1000 / 2500 / 3500 J/kg = mức thunderRisk LOW / MODERATE / HIGH / VERY_HIGH.
  {
    _id: 'thunder', displayName: 'Nguy cơ dông', metricField: 'cape', unit: 'J/kg', sortOrder: 11,
    stops: [[0, '#f1f5f9'], [300, '#fde68a'], [1000, '#fb923c'], [2500, '#ef4444'], [3500, '#a21caf']],
    ticks: [0, 1000, 2500, 3500]
  },
  // Cảm giác nhiệt: như nhiệt độ, kéo dài phía nóng (chỉ số nhiệt > 41 °C nguy hiểm).
  {
    _id: 'feelsLike', displayName: 'Cảm giác nhiệt', metricField: 'feelsLike', unit: '°C', sortOrder: 12,
    stops: [[-10, '#3b82f6'], [0, '#22d3ee'], [15, '#4ade80'], [25, '#facc15'], [32, '#f97316'], [41, '#dc2626'], [50, '#7f1d1d']],
    ticks: [-10, 0, 15, 30, 41, 50]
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
// updateOne (không replaceOne): bản ghi đã có (vd. service1 GeoSeeder đã ghi fullName, region, sourceVersion, hình học chuẩn) chỉ
// được $set các trường thuộc tính dưới đây; hình học / cấp / cha chỉ đặt khi bản ghi chưa có ($setOnInsert).
const provinceOps = fc.features.map(({ properties: p, geometry }) => {
  const merged = (p.sap_nhap || '').trim();
  const hq = (p.tru_so || '').trim();
  return {
    updateOne: {
      filter: { _id: p.ma_tinh },
      update: {
        $set: {
          name: p.ten_tinh,
          searchName: toSearchName(p.ten_tinh),
          unitType: p.loai,
          areaKm2: p.dien_tich_km2 ?? null,
          population: p.dan_so ?? null,
          headquarters: !hq || hq === 'Đang cập nhật' ? null : hq,
          mergedFrom: !merged || merged.toLowerCase() === 'không sáp nhập'
            ? [] : merged.split(',').map(s => s.trim()).filter(Boolean),
          effectiveFrom,
          source: 'weather_forecast_frontend/public/geo/vn-34-provinces.geojson'
        },
        $setOnInsert: {
          level: 'PROVINCE',
          parentCode: null,
          geometry,
          centroid: { type: 'Point', coordinates: [p.lon, p.lat] },
          bbox: computeBbox(geometry)
        }
      },
      upsert: true
    }
  };
});
if (provinceOps.length !== 34) {
  throw new Error(`File ${GEOJSON_PATH} có ${provinceOps.length} tỉnh, cần đúng 34`);
}
const provinceResult = target.administrative_boundaries.bulkWrite(provinceOps, { ordered: false });

// ---------- 7 vùng khí hậu (meteorological_zones, UC3.2) ----------
// Phân vùng khí hậu của KTTV: B1-B4 (miền Bắc), N1-N3 (miền Nam). Tỉnh thuộc vùng theo tỉnh lỵ; mỗi tỉnh trong 34 tỉnh đúng một
// vùng. Mã tỉnh tra theo tên trong data/provinces-34.geojson. simulation-service cũng seed cùng nội dung khi khởi động nếu
// collection rỗng (simulation-service/src/main/resources/seed/climate-zones.json) - sửa ở đây thì sửa cả file đó.
// geometry để null (FE tô màu các tỉnh thành viên).
const zones = [
  { _id: 'B1', name: 'Tây Bắc', label: 'Tây Bắc Bộ', provinces: ['Lai Châu', 'Điện Biên', 'Sơn La', 'Lào Cai'] },
  {
    _id: 'B2', name: 'Đông Bắc', label: 'Đông Bắc Bộ',
    provinces: ['Tuyên Quang', 'Cao Bằng', 'Lạng Sơn', 'Thái Nguyên', 'Phú Thọ', 'Bắc Ninh', 'Quảng Ninh']
  },
  { _id: 'B3', name: 'Đồng bằng Bắc Bộ', label: 'Đồng bằng Bắc Bộ', provinces: ['Hà Nội', 'Hải Phòng', 'Hưng Yên', 'Ninh Bình'] },
  {
    _id: 'B4', name: 'Bắc Trung Bộ', label: 'Bắc Trung Bộ',
    provinces: ['Thanh Hóa', 'Nghệ An', 'Hà Tĩnh', 'Quảng Trị', 'Huế']
  },
  { _id: 'N1', name: 'Nam Trung Bộ', label: 'Nam Trung Bộ', provinces: ['Đà Nẵng', 'Quảng Ngãi', 'Gia Lai', 'Khánh Hòa'] },
  { _id: 'N2', name: 'Tây Nguyên', label: 'Tây Nguyên', provinces: ['Đắk Lắk', 'Lâm Đồng'] },
  {
    _id: 'N3', name: 'Nam Bộ', label: 'Nam Bộ',
    provinces: ['TP. Hồ Chí Minh', 'Đồng Nai', 'Tây Ninh', 'Cần Thơ', 'Vĩnh Long', 'Đồng Tháp', 'Cà Mau', 'An Giang']
  }
];
const codeByName = Object.fromEntries(fc.features.map(({ properties: p }) => [p.ten_tinh, p.ma_tinh]));
const zoneOfProvince = {};
const zoneOps = zones.map(z => {
  const regionCodes = z.provinces.map(n => {
    const code = codeByName[n];
    if (!code) {
      throw new Error(`Vùng ${z._id}: không tìm thấy tỉnh "${n}" trong ${GEOJSON_PATH}`);
    }
    if (zoneOfProvince[code]) {
      throw new Error(`Tỉnh ${n} (${code}) thuộc cả vùng ${zoneOfProvince[code]} và ${z._id}`);
    }
    zoneOfProvince[code] = z._id;
    return code;
  }).sort();
  return {
    updateOne: {
      filter: { _id: z._id },
      update: {
        $set: {
          name: z.name,
          description: `Vùng khí hậu ${z.label} (${z._id}): ${z.provinces.join(', ')}`,
          regionCodes,
          updatedAt: now
        },
        $setOnInsert: { geometry: null }
      },
      upsert: true
    }
  };
});
if (Object.keys(zoneOfProvince).length !== 34) {
  throw new Error(`Vùng khí hậu phủ ${Object.keys(zoneOfProvince).length} tỉnh, cần đúng 34`);
}
const zoneResult = target.meteorological_zones.bulkWrite(zoneOps, { ordered: false });

// ---------- Tóm tắt ----------
const fmt = r => `upserted ${r.upsertedCount}, matched ${r.matchedCount}, modified ${r.modifiedCount}`;
print(`\n== seed ${DB_NAME} ==`);
print(`  weather_data_sources      ${fmt(sourceResult)}  (tổng ${target.weather_data_sources.countDocuments()})`);
print(`  weather_layer_configs     ${fmt(layerResult)}  (tổng ${target.weather_layer_configs.countDocuments()})`);
print(`  administrative_boundaries ${fmt(provinceResult)}  (tổng tỉnh ${target.administrative_boundaries.countDocuments({ level: 'PROVINCE' })})`);
print(`  meteorological_zones      ${fmt(zoneResult)}  (tổng ${target.meteorological_zones.countDocuments()})\n`);
