/**
 * AMap (高德地图 JS API 2.0) Planning controller for LifePilot Web.
 * Loads AMap JS API 2.0 lazily with securityJsCode, resolves & caches task locations,
 * draws numbered markers & multi-mode road routes (walking / riding / transit / driving).
 */

const SCOPE_STORAGE_KEY = 'lifepilot.map.cityScope';
const ANCHOR_STORAGE_KEY = 'lifepilot.map.campusAnchor';
const MODE_STORAGE_KEY = 'lifepilot.map.travelMode';
const USER_LOC_STORAGE_KEY = 'lifepilot.map.userLocation';

const MODE_META = {
  walking: { label: '步行', icon: 'walk', color: '#ff5fa8' },
  riding: { label: '骑行', icon: 'bike', color: '#0f766e' },
  transit: { label: '公交', icon: 'bus', color: '#5c52d6' },
  driving: { label: '驾车', icon: 'car', color: '#c2410c' }
};

let sdkPromise = null;
let loadedKey = null;

const AMAP_PLUGINS = [
  'AMap.AutoComplete',
  'AMap.PlaceSearch',
  'AMap.Geocoder',
  'AMap.Geolocation',
  'AMap.CitySearch',
  'AMap.Weather',
  'AMap.RangingTool',
  'AMap.Walking',
  'AMap.Riding',
  'AMap.Transfer',
  'AMap.Driving',
  'AMap.Scale',
  'AMap.ToolBar'
];

const AMAP_ALL_POI_TYPES = '050000|060000|070000|080000|090000|100000|110000|120000|130000|140000|150000|160000|170000|180000|190000|200000';

const MAP_SVG_PATHS = {
  search: '<circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/>',
  pin: '<path d="M12 21s6-5.2 6-10a6 6 0 1 0-12 0c0 4.8 6 10 6 10Z"/><circle cx="12" cy="11" r="2.2"/>',
  crosshair: '<circle cx="12" cy="12" r="5.5"/><path d="M12 2.5v3.5M12 18v3.5M2.5 12H6M18 12h3.5"/>',
  satellite: '<rect x="3" y="4" width="18" height="16" rx="2.5"/><path d="M3 14l5-4 4 3 4-4 5 5"/>',
  traffic: '<rect x="8" y="3" width="8" height="18" rx="3"/><circle cx="12" cy="8" r="1.3"/><circle cx="12" cy="12" r="1.3"/><circle cx="12" cy="16" r="1.3"/>',
  cube: '<path d="M12 3 4 7.5v9L12 21l8-4.5v-9L12 3Z"/><path d="M12 12 4 7.5M12 12l8-4.5M12 12v9"/>',
  ruler: '<path d="M4 16 16 4l4 4L8 20l-4-4Z"/><path d="m11 9 2 2M8 12l2 2M14 6l2 2"/>',
  sun: '<circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"/>',
  cloud: '<path d="M7 18h10a4 4 0 0 0 .8-7.9A5.5 5.5 0 0 0 7.2 9 3.5 3.5 0 0 0 7 18Z"/>',
  rain: '<path d="M7 15h10a3.5 3.5 0 0 0 .6-6.9A5 5 0 0 0 7.6 7 3.2 3.2 0 0 0 7 15Z"/><path d="M9 18l-1 3M13 18l-1 3M17 18l-1 3"/>',
  snow: '<path d="M12 3v18M4.2 7.5l15.6 9M19.8 7.5l-15.6 9"/>',
  close: '<path d="M6 6l12 12M18 6 6 18"/>',
  food: '<path d="M6 3v7a2.5 2.5 0 0 0 5 0V3M8.5 3v18M17 3v18M17 3c2 1.2 2.5 3.5 2.5 6H17"/>',
  parcel: '<path d="M12 3 4 7.2v9.6L12 21l8-4.2V7.2L12 3Z"/><path d="M4 7.2 12 11.5l8-4.3M12 11.5V21M8 5.1l8 4.2"/>',
  cart: '<path d="M4 5h2.2l1.6 9.5a1.5 1.5 0 0 0 1.5 1.2h7.4a1.5 1.5 0 0 0 1.4-1.1L20 8H7"/><circle cx="10" cy="19.5" r="1.3"/><circle cx="17" cy="19.5" r="1.3"/>',
  coffee: '<path d="M5 8h11v6a5 5 0 0 1-5 5H10a5 5 0 0 1-5-5V8Z"/><path d="M16 9.5h2a2.5 2.5 0 0 1 0 5h-2M8 4v1.5M12 4v1.5"/>',
  screen: '<rect x="3" y="4.5" width="18" height="12" rx="2.2"/><path d="M8.5 20h7M12 16.5V20"/>',
  book: '<path d="M4 5.5A2.5 2.5 0 0 1 6.5 3H12v17H6.5A2.5 2.5 0 0 0 4 22V5.5Z"/><path d="M20 5.5A2.5 2.5 0 0 0 17.5 3H12v17h5.5A2.5 2.5 0 0 1 20 22V5.5Z"/>',
  med: '<rect x="4" y="4" width="16" height="16" rx="4"/><path d="M12 8v8M8 12h8"/>',
  bus: '<rect x="5" y="4" width="14" height="13" rx="3"/><path d="M5 11h14M8 17v2.5M16 17v2.5"/><circle cx="8.5" cy="14" r="1"/><circle cx="15.5" cy="14" r="1"/>',
  walk: '<circle cx="13" cy="5" r="1.8"/><path d="M9.5 19.5 11.5 14l-2-2.2 2.5-3.3 2.5 2 2.8.8M11.5 14l3.5 2 1 3.5"/>',
  bike: '<circle cx="6.5" cy="16.5" r="3.2"/><circle cx="17.5" cy="16.5" r="3.2"/><path d="M6.5 16.5 10.5 9.5h4l3 7M10.5 9.5 8.5 6.5H7M14.5 9.5l-2.5 7"/>',
  car: '<path d="M4.5 13 6.5 7.5A2 2 0 0 1 8.4 6h7.2a2 2 0 0 1 1.9 1.5L19.5 13v5h-2v-1.5h-11V18h-2v-5Z"/><circle cx="7.8" cy="14" r="1.1"/><circle cx="16.2" cy="14" r="1.1"/>',
  route: '<circle cx="6.5" cy="6.5" r="2.5"/><circle cx="17.5" cy="17.5" r="2.5"/><path d="M9 6.5h4.5a3 3 0 0 1 0 6h-3a3 3 0 0 0 0 6H15"/>',
  expand: '<path d="M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5"/>',
  task: '<rect x="4" y="4" width="16" height="16" rx="3.5"/><path d="m8.5 12 2.5 2.5 4.8-5"/>',
  map: '<path d="M3.5 6.5 9 4l6 2.5L20.5 4v13.5L15 20l-6-2.5L3.5 20V6.5Z"/><path d="M9 4v13.5M15 6.5V20"/>'
};

function mapSvg(name, size = 15) {
  return `<svg width="${size}" height="${size}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${MAP_SVG_PATHS[name] || MAP_SVG_PATHS.pin}</svg>`;
}

function mapBadge(name, tone = 'lavender', size = 14) {
  return `<span class="map-sakuga-ico tone-${tone}" aria-hidden="true">${mapSvg(name, size)}</span>`;
}

const NEARBY_CATEGORIES = [
  { label: '美食', query: '美食', icon: 'food', tone: 'peach' },
  { label: '快递', query: '菜鸟驿站', icon: 'parcel', tone: 'yellow' },
  { label: '超市', query: '超市', icon: 'cart', tone: 'mint' },
  { label: '咖啡', query: '咖啡 奶茶', icon: 'coffee', tone: 'pink' },
  { label: '网咖', query: '电竞 网咖', icon: 'screen', tone: 'lavender' },
  { label: '图书馆', query: '图书馆', icon: 'book', tone: 'sky' },
  { label: '药店', query: '药店 医院', icon: 'med', tone: 'pink' },
  { label: '公交地铁', query: '公交站 地铁站', icon: 'bus', tone: 'sky' }
];

let lastCspViolation = '';
window.addEventListener('securitypolicyviolation', event => {
  lastCspViolation = `${event.violatedDirective} -> ${event.blockedURI}`;
});

function loadAMapSdk(key, securityJsCode) {
  if (window.AMap && loadedKey === key) return Promise.resolve(window.AMap);
  if (sdkPromise && loadedKey === key) return sdkPromise;
  loadedKey = key;
  lastCspViolation = '';
  if (securityJsCode) {
    window._AMapSecurityConfig = { securityJsCode };
  }
  sdkPromise = new Promise((resolve, reject) => {
    let settled = false;
    const finish = (ok, val) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      if (ok) resolve(val);
      else {
        sdkPromise = null;
        reject(val);
      }
    };
    const timer = setTimeout(() => {
      if (window.AMap) {
        finish(true, window.AMap);
        return;
      }
      finish(false, new Error('地图加载超时了，检查下网络再重试。'));
    }, 15000);

    const loadPluginsSafe = () => {
      if (!window.AMap) {
        finish(false, new Error('地图没初始化成功，确认下 Key 是不是选的 Web 端 (JS API)。'));
        return;
      }
      if (typeof window.AMap.plugin !== 'function') {
        finish(true, window.AMap);
        return;
      }
      // Non-fatal 5s guard: even if one plugin stalls, still render the map!
      const pluginGuard = setTimeout(() => finish(true, window.AMap), 5000);
      try {
        window.AMap.plugin(AMAP_PLUGINS, () => {
          clearTimeout(pluginGuard);
          finish(true, window.AMap);
        });
      } catch {
        clearTimeout(pluginGuard);
        finish(true, window.AMap);
      }
    };

    const appendScript = attempt => {
      const script = document.createElement('script');
      script.src = `https://webapi.amap.com/maps?v=2.0&key=${encodeURIComponent(key)}`;
      script.async = true;
      script.onload = loadPluginsSafe;
      script.onerror = () => {
        script.remove();
        if (attempt < 1 && !lastCspViolation) {
          setTimeout(() => appendScript(attempt + 1), 800);
          return;
        }
        const hint = lastCspViolation
          ? `页面策略拦住了地图脚本（${lastCspViolation}），按 Ctrl+F5 强刷一下。`
          : '地图脚本没加载出来，可以点下方重试，或用 Chrome / Edge 打开 http://127.0.0.1:8000/?page=map。';
        finish(false, new Error(hint));
      };
      document.head.appendChild(script);
    };

    appendScript(0);
  });
  return sdkPromise;
}

function formatTimeRange(stop) {
  const fmt = val => new Date(val).toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit', hour12: false });
  if (stop.start_at && stop.end_at) return `${fmt(stop.start_at)} – ${fmt(stop.end_at)}`;
  if (stop.deadline) return `${fmt(stop.deadline)} 截止`;
  return '待排程';
}

function formatDistance(meters) {
  if (!Number.isFinite(meters) || meters <= 0) return '0 米';
  if (meters < 1000) return `${Math.round(meters)} 米`;
  return `${(meters / 1000).toFixed(1)} 公里`;
}

function formatDuration(seconds) {
  if (!Number.isFinite(seconds) || seconds <= 0) return '约 1 分钟';
  const mins = Math.max(1, Math.round(seconds / 60));
  if (mins < 60) return `约 ${mins} 分钟`;
  const h = Math.floor(mins / 60);
  const m = mins % 60;
  return m ? `约 ${h} 小时 ${m} 分钟` : `约 ${h} 小时`;
}

function extractLngLat(loc) {
  if (!loc) return null;
  if (typeof loc === 'string') {
    const parts = loc.split(',').map(Number);
    if (parts.length === 2 && Number.isFinite(parts[0]) && Number.isFinite(parts[1])) {
      return { lng: parts[0], lat: parts[1] };
    }
    return null;
  }
  const lng = typeof loc.getLng === 'function' ? Number(loc.getLng()) : Number(loc.lng);
  const lat = typeof loc.getLat === 'function' ? Number(loc.getLat()) : Number(loc.lat);
  if (Number.isFinite(lng) && Number.isFinite(lat)) return { lng, lat };
  return null;
}

function haversineMeters(lng1, lat1, lng2, lat2) {
  const rad = d => (d * Math.PI) / 180;
  const dLat = rad(lat2 - lat1);
  const dLng = rad(lng2 - lng1);
  const a = Math.sin(dLat / 2) ** 2
    + Math.cos(rad(lat1)) * Math.cos(rad(lat2)) * Math.sin(dLng / 2) ** 2;
  return Math.round(2 * 6371000 * Math.asin(Math.min(1, Math.sqrt(a))));
}

// Accurate WGS-84 -> GCJ-02 conversion to eliminate the ~500m China map offset on raw browser GPS
function wgs84ToGcj02(lng, lat) {
  if (lng < 72.004 || lng > 137.8347 || lat < 0.8293 || lat > 55.8271) {
    return { lng, lat };
  }
  const a = 6378245.0;
  const ee = 0.00669342162296594323;
  const x = lng - 105.0;
  const y = lat - 35.0;
  let dLat = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x))
    + (20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0
    + (20.0 * Math.sin(y * Math.PI) + 40.0 * Math.sin(y / 3.0 * Math.PI)) * 2.0 / 3.0
    + (160.0 * Math.sin(y / 12.0 * Math.PI) + 320.0 * Math.sin(y * Math.PI / 30.0)) * 2.0 / 3.0;
  let dLng = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x))
    + (20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0
    + (20.0 * Math.sin(x * Math.PI) + 40.0 * Math.sin(x / 3.0 * Math.PI)) * 2.0 / 3.0
    + (150.0 * Math.sin(x / 12.0 * Math.PI) + 300.0 * Math.sin(x / 30.0 * Math.PI)) * 2.0 / 3.0;
  const radLat = (lat / 180.0) * Math.PI;
  let magic = Math.sin(radLat);
  magic = 1 - ee * magic * magic;
  const sqrtMagic = Math.sqrt(magic);
  dLat = (dLat * 180.0) / (((a * (1 - ee)) / (magic * sqrtMagic)) * Math.PI);
  dLng = (dLng * 180.0) / ((a / sqrtMagic) * Math.cos(radLat) * Math.PI);
  return { lng: lng + dLng, lat: lat + dLat };
}

function markerHtml(index, selected) {
  return `<div class="amap-num-pin${selected ? ' is-selected' : ''}"><span>${index}</span></div>`;
}

function readCampusAnchor() {
  try {
    const raw = localStorage.getItem(ANCHOR_STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw);
    if (parsed && Number.isFinite(parsed.lng) && Number.isFinite(parsed.lat)) return parsed;
  } catch {}
  return null;
}

function readUserLocation() {
  try {
    const raw = localStorage.getItem(USER_LOC_STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw);
    if (parsed && Number.isFinite(parsed.lng) && Number.isFinite(parsed.lat)) return parsed;
  } catch {}
  return null;
}

export function createMapPlanner({ api, state, esc, icon, disabled, heading, shiftDay, dayKey, openTask, updateTask, loadPlans, render, setNotice }) {
  const mapState = {
    config: null,
    dayData: null,
    mode: localStorage.getItem(MODE_STORAGE_KEY) || 'walking',
    cityScope: localStorage.getItem(SCOPE_STORAGE_KEY) || '',
    campusAnchor: readCampusAnchor(),
    userLocation: readUserLocation(), // { lng, lat, label, source: 'auto' | 'manual', accuracy? }
    searchSort: 'smart', // 'smart' (高德综合排序) | 'distance' (距离优先)
    satelliteOn: false,
    trafficOn: false,
    view3D: false,
    rulerOn: false,
    activeNearbyCat: '',
    navPreview: null, // { dest, mode, distance, duration, steps, uri }
    weatherInfo: null, // { city, weather, temperature, windpower, impact? }
    locating: false,
    autoLocateAttempted: false,
    pickOriginMode: false,
    includeBacklog: false,
    checkedTaskIds: null, // Set<string> | null (null means all activeStops checked)
    optimizedOrder: null, // string[] | null
    optimizedResult: null, // response from /map/optimize-route
    optimizing: false,
    applyingPlan: false,
    resolved: new Map(), // task_id -> { lng, lat, address, query } | { error: string }
    legs: [], // [{ fromId, toId, distance, duration, sameZone, fallback, mode }]
    selectedTaskId: null,
    loading: false,
    statusText: '准备加载地图…',
    errorText: ''
  };

  let mapInstance = null;
  let mapContainerEl = null;
  let infoWindow = null;
  let markerMap = new Map();
  let userLocationMarker = null;
  let userAccuracyCircle = null;
  let searchPinMarker = null;
  let nearbyMarkers = [];
  let navPolyline = null;
  let satelliteLayer = null;
  let roadNetLayer = null;
  let trafficLayer = null;
  let rangingTool = null;
  let routeOverlays = [];
  let renderSeq = 0;

  function saveUserLocation(loc) {
    mapState.userLocation = loc || null;
    if (loc) localStorage.setItem(USER_LOC_STORAGE_KEY, JSON.stringify(loc));
    else localStorage.removeItem(USER_LOC_STORAGE_KEY);
  }

  function rawActiveStops() {
    if (!mapState.dayData) return [];
    const base = mapState.dayData.stops || [];
    const extras = mapState.dayData.other_located_tasks || [];
    if (base.length) {
      if (mapState.selectedTaskId && !base.some(s => s.task_id === mapState.selectedTaskId)) {
        const hit = extras.find(s => s.task_id === mapState.selectedTaskId);
        if (hit) return [...base, hit];
      }
      return mapState.includeBacklog ? [...base, ...extras] : base;
    }
    return extras;
  }

  function activeStops() {
    const raw = rawActiveStops();
    if (!mapState.optimizedOrder || !mapState.optimizedOrder.length) return raw;
    const rank = new Map(mapState.optimizedOrder.map((id, i) => [id, i]));
    return [...raw].sort((a, b) => {
      const ra = rank.has(a.task_id) ? rank.get(a.task_id) : 9999;
      const rb = rank.has(b.task_id) ? rank.get(b.task_id) : 9999;
      return ra - rb;
    });
  }

  function isStopChecked(taskId) {
    if (!mapState.checkedTaskIds) return true;
    return mapState.checkedTaskIds.has(taskId);
  }

  function ensureCheckedSet() {
    if (!mapState.checkedTaskIds) {
      mapState.checkedTaskIds = new Set(rawActiveStops().map(s => s.task_id));
    }
    return mapState.checkedTaskIds;
  }

  async function ensureConfig() {
    if (mapState.config) return mapState.config;
    mapState.config = await api('/map/config');
    if (!mapState.cityScope && mapState.config.default_city) {
      mapState.cityScope = mapState.config.default_city;
    }
    return mapState.config;
  }

  async function loadDay(day, { focusTaskId = null } = {}) {
    const prevDay = state.mapDay;
    state.mapDay = day || state.mapDay || dayKey(new Date());
    if (focusTaskId !== null) mapState.selectedTaskId = focusTaskId;
    mapState.loading = true;
    mapState.errorText = '';
    mapState.legs = [];
    if (prevDay && prevDay !== state.mapDay) {
      mapState.checkedTaskIds = null;
      mapState.optimizedOrder = null;
      mapState.optimizedResult = null;
    }
    try {
      await ensureConfig();
      const tz = Intl.DateTimeFormat().resolvedOptions().timeZone || 'Asia/Shanghai';
      const params = new URLSearchParams({
        day: state.mapDay,
        tz,
        city_prefix: mapState.cityScope || ''
      });
      mapState.dayData = await api(`/map/day-stops?${params}`);
      const list = activeStops();
      if (mapState.selectedTaskId && !list.some(s => s.task_id === mapState.selectedTaskId)) {
        mapState.selectedTaskId = list[0]?.task_id || null;
      } else if (!mapState.selectedTaskId && list.length) {
        mapState.selectedTaskId = list[0].task_id;
      }
    } catch (err) {
      mapState.errorText = err.message || '加载地图日程失败';
    } finally {
      mapState.loading = false;
    }
  }

  function renderUserLocationMarker(AMap) {
    if (!mapInstance || !AMap) return null;
    if (userLocationMarker) {
      try { mapInstance.remove(userLocationMarker); } catch {}
      userLocationMarker = null;
    }
    if (userAccuracyCircle) {
      try { mapInstance.remove(userAccuracyCircle); } catch {}
      userAccuracyCircle = null;
    }
    const loc = mapState.userLocation;
    if (!loc || !Number.isFinite(loc.lng) || !Number.isFinite(loc.lat)) return null;

    if (Number.isFinite(loc.accuracy) && loc.accuracy > 5 && loc.accuracy <= 2000 && AMap.Circle) {
      userAccuracyCircle = new AMap.Circle({
        center: [loc.lng, loc.lat],
        radius: loc.accuracy,
        fillColor: '#2563eb',
        fillOpacity: 0.1,
        strokeColor: '#2563eb',
        strokeOpacity: 0.35,
        strokeWeight: 1,
        zIndex: 90
      });
      mapInstance.add(userAccuracyCircle);
    }

    userLocationMarker = new AMap.Marker({
      position: [loc.lng, loc.lat],
      content: `<div class="amap-user-dot" title="${esc(loc.label || '当前位置')}（可按住拖动微调）"><span class="amap-user-pulse"></span><span class="amap-user-core"></span></div>`,
      offset: new AMap.Pixel(-12, -12),
      draggable: true,
      cursor: 'move',
      zIndex: 140
    });
    userLocationMarker.on('dragend', async ev => {
      const pt = extractLngLat(ev?.lnglat || userLocationMarker.getPosition());
      if (!pt) return;
      const rev = await reverseGeocodeCity(AMap, pt.lng, pt.lat);
      saveUserLocation({
        lng: pt.lng,
        lat: pt.lat,
        city: rev?.city || loc.city || '',
        district: rev?.district || '',
        label: rev?.formatted ? `已校准（${rev.formatted.slice(0, 22)}）` : `已精准校准（${pt.lng.toFixed(5)}, ${pt.lat.toFixed(5)}）`,
        accuracy: 1,
        source: 'manual'
      });
      if (setNotice) setNotice('已拖动蓝点精准校准当前位置（误差 < 1 米）！');
      mountAndPlot();
    });
    userLocationMarker.on('click', () => {
      const accTxt = Number.isFinite(loc.accuracy)
        ? (loc.accuracy <= 10 ? `精度 ±${Math.round(loc.accuracy)} 米（高精度）` : `当前定位误差约 ±${Math.round(loc.accuracy)} 米（可直接拖动蓝点精准微调）`)
        : '可直接拖动蓝点精准微调';
      if (!infoWindow) infoWindow = new AMap.InfoWindow({ offset: new AMap.Pixel(0, -18) });
      infoWindow.setContent(`<div style="min-width:200px;line-height:1.5;font-family:system-ui,sans-serif;color:#101216;padding:4px 2px;">
        <div style="font-weight:700;font-size:13px;color:#1d4ed8;">${esc(loc.label || '当前位置')}</div>
        <div style="font-size:11.5px;color:${Number.isFinite(loc.accuracy) && loc.accuracy <= 10 ? '#0f766e' : '#b45309'};">${esc(accTxt)}</div>
        <div style="font-size:11px;color:#737e8f;">${loc.lng.toFixed(6)}, ${loc.lat.toFixed(6)}</div>
      </div>`);
      infoWindow.open(mapInstance, [loc.lng, loc.lat]);
    });
    mapInstance.add(userLocationMarker);
    return userLocationMarker;
  }

  function reverseGeocodeCity(AMap, lng, lat) {
    return new Promise(resolve => {
      if (!AMap || !AMap.Geocoder) return resolve(null);
      const timer = setTimeout(() => resolve(null), 4000);
      try {
        const geocoder = new AMap.Geocoder();
        geocoder.getAddress([lng, lat], (status, result) => {
          clearTimeout(timer);
          const comp = result?.regeocode?.addressComponent;
          if (status === 'complete' && comp) {
            const city = (Array.isArray(comp.city) ? comp.city[0] : comp.city) || comp.province || '';
            const district = comp.district || '';
            const formatted = result?.regeocode?.formattedAddress || '';
            resolve({ city, district, formatted });
          } else {
            resolve(null);
          }
        });
      } catch {
        clearTimeout(timer);
        resolve(null);
      }
    });
  }

  async function locateMe({ silent = false, panTo = true } = {}) {
    if (mapState.locating) return mapState.userLocation;
    mapState.locating = true;
    mapState.autoLocateAttempted = true;
    if (!silent) {
      mapState.statusText = '正在获取当前位置…';
      updateSidebarDom();
    }
    try {
      const cfg = await ensureConfig();
      const AMap = cfg?.configured ? await loadAMapSdk(cfg.key, cfg.security_js_code).catch(() => null) : null;

      const tryAMapGeo = () => new Promise(resolve => {
        if (!AMap || !AMap.Geolocation) return resolve(null);
        const timer = setTimeout(() => resolve(null), 6500);
        try {
          const geo = new AMap.Geolocation({
            enableHighAccuracy: true,
            timeout: 6000,
            needAddress: true,
            convert: true
          });
          geo.getCurrentPosition((status, result) => {
            clearTimeout(timer);
            if (status === 'complete' && result?.position) {
              const comp = result.addressComponent || {};
              const city = (Array.isArray(comp.city) ? comp.city[0] : comp.city) || comp.province || '';
              resolve({
                lng: result.position.lng,
                lat: result.position.lat,
                city,
                district: comp.district || '',
                label: result.formattedAddress ? `当前位置（${result.formattedAddress.slice(0, 24)}）` : '当前位置',
                accuracy: result.accuracy || null,
                source: 'auto'
              });
            } else {
              resolve(null);
            }
          });
        } catch {
          clearTimeout(timer);
          resolve(null);
        }
      });

      const tryBrowserGeo = () => new Promise(resolve => {
        if (!navigator.geolocation) return resolve(null);
        let best = null;
        let watchId = null;
        const finish = () => {
          if (watchId !== null) {
            try { navigator.geolocation.clearWatch(watchId); } catch {}
            watchId = null;
          }
          clearTimeout(timer);
          if (!best) return resolve(null);
          const gcj = wgs84ToGcj02(best.coords.longitude, best.coords.latitude);
          resolve({
            lng: gcj.lng,
            lat: gcj.lat,
            city: '',
            district: '',
            label: `当前位置（GPS ±${Math.round(best.coords.accuracy || 0)}m）`,
            accuracy: best.coords.accuracy || null,
            source: 'auto'
          });
        };
        const timer = setTimeout(finish, 4500);
        try {
          watchId = navigator.geolocation.watchPosition(
            pos => {
              if (!best || (pos.coords.accuracy || 99999) < (best.coords.accuracy || 99999)) {
                best = pos;
              }
              if (pos.coords.accuracy && pos.coords.accuracy <= 10) {
                finish();
              }
            },
            () => { if (!best) finish(); },
            { enableHighAccuracy: true, timeout: 6000, maximumAge: 0 }
          );
        } catch {
          finish();
        }
      });

      const [amapHit, gpsHit] = await Promise.all([tryAMapGeo(), tryBrowserGeo()]);
      // Pick whichever reading has higher accuracy (smaller radius in meters)
      let hit = null;
      if (amapHit && gpsHit) {
        hit = (gpsHit.accuracy || 99999) < (amapHit.accuracy || 99999) ? gpsHit : amapHit;
      } else {
        hit = gpsHit || amapHit;
      }
      if (hit) {
        if (!hit.city && AMap) {
          const rev = await reverseGeocodeCity(AMap, hit.lng, hit.lat);
          if (rev) {
            hit.city = rev.city || '';
            hit.district = rev.district || '';
            if (rev.formatted && hit.label.startsWith('当前位置（GPS')) {
              hit.label = `当前位置（${rev.formatted.slice(0, 20)}）`;
            }
          }
        }
        saveUserLocation(hit);
        if (AMap && mapInstance) {
          renderUserLocationMarker(AMap);
          if (panTo) mapInstance.setZoomAndCenter(17, [hit.lng, hit.lat]);
        }
        if (!silent && setNotice) {
          const acc = Math.round(hit.accuracy || 0);
          setNotice(acc && acc > 15
            ? `已定位（偏差约 ±${acc}m，不准的话可以直接拖蓝点微调）`
            : `已定位到：${hit.label}`);
        }
        return hit;
      }
      if (!silent && setNotice) {
        setNotice('未获取定位，可点图设起点或搜索地点。');
      }
      return null;
    } finally {
      mapState.locating = false;
      updateSidebarDom();
    }
  }

  function togglePickOrigin() {
    mapState.pickOriginMode = !mapState.pickOriginMode;
    if (mapState.pickOriginMode && setNotice) {
      setNotice('点击地图任意位置设为起点。');
    }
    const btn = document.querySelector('[data-action="map-pick-origin"]');
    if (btn) {
      btn.classList.toggle('is-active', mapState.pickOriginMode);
      btn.textContent = mapState.pickOriginMode ? '取消点选' : '点图设起点';
    }
    const stage = document.querySelector('#amap-stage');
    if (stage) stage.classList.toggle('is-picking-origin', mapState.pickOriginMode);
  }

  function toggleStopCheck(taskId, checked) {
    const set = ensureCheckedSet();
    if (checked) set.add(taskId);
    else set.delete(taskId);
    mapState.optimizedResult = null;
    mountAndPlot();
  }

  function selectAllStops(includeBacklog = false) {
    if (includeBacklog) mapState.includeBacklog = true;
    const all = rawActiveStops();
    mapState.checkedTaskIds = new Set(all.map(s => s.task_id));
    mapState.optimizedResult = null;
    if (render) render();
  }

  function resetOptimizedOrder() {
    mapState.optimizedOrder = null;
    mapState.optimizedResult = null;
    mountAndPlot();
  }

  async function optimizeRoute() {
    const checkedStops = activeStops().filter(s => isStopChecked(s.task_id));
    const ready = checkedStops
      .map(s => ({ stop: s, coord: mapState.resolved.get(s.task_id) }))
      .filter(item => item.coord && !item.coord.error);
    if (ready.length < 2) {
      if (setNotice) setNotice('至少勾选 2 个已定位的任务才能排路线。');
      return;
    }
    mapState.optimizing = true;
    mapState.statusText = `正在给 ${ready.length} 个任务排最顺路的走法…`;
    updateSidebarDom();
    try {
      const tz = Intl.DateTimeFormat().resolvedOptions().timeZone || 'Asia/Shanghai';
      const payload = {
        origin: mapState.userLocation
          ? { lng: mapState.userLocation.lng, lat: mapState.userLocation.lat, label: mapState.userLocation.label || '当前位置' }
          : null,
        mode: mapState.mode,
        timezone: tz,
        stops: ready.map(({ stop, coord }) => ({
          task_id: stop.task_id,
          title: stop.title,
          location: stop.location || null,
          lng: coord.lng,
          lat: coord.lat,
          duration_minutes: stop.duration_minutes || 30,
          deadline: stop.deadline || null,
          priority: stop.priority || 'normal',
          venue_hours: stop.venue_hours || null
        }))
      };
      const res = await api('/map/optimize-route', 'POST', payload);
      mapState.optimizedOrder = res.ordered_task_ids || null;
      mapState.optimizedResult = res;
      if (setNotice) setNotice(res.summary || '路线排好了。');
      await mountAndPlot();
    } catch (err) {
      if (setNotice) setNotice(err.message || '多任务路线优化失败');
    } finally {
      mapState.optimizing = false;
      updateSidebarDom();
    }
  }

  async function applyRoutePlan() {
    const opt = mapState.optimizedResult;
    if (!opt || !opt.stops?.length) return;
    mapState.applyingPlan = true;
    updateSidebarDom();
    try {
      const tz = Intl.DateTimeFormat().resolvedOptions().timeZone || 'Asia/Shanghai';
      const res = await api('/map/apply-route-plan', 'POST', {
        day: state.mapDay || dayKey(new Date()),
        timezone: tz,
        mode: mapState.mode,
        summary: opt.summary,
        items: opt.stops.map(s => ({
          task_id: s.task_id,
          title: s.title,
          location: s.location || null,
          start_at: s.eta_start,
          end_at: s.eta_end
        }))
      });
      if (loadPlans) await loadPlans();
      await loadDay(state.mapDay);
      if (setNotice) setNotice(`已把这 ${res.count} 个任务的顺路顺序同步到今日计划。`);
      if (render) render();
    } catch (err) {
      if (setNotice) setNotice(err.message || '同步到今日计划失败');
    } finally {
      mapState.applyingPlan = false;
      updateSidebarDom();
    }
  }

  function saveCampusAnchor(anchor) {
    mapState.campusAnchor = anchor || null;
    if (anchor) localStorage.setItem(ANCHOR_STORAGE_KEY, JSON.stringify(anchor));
    else localStorage.removeItem(ANCHOR_STORAGE_KEY);
  }

  function resolveAnchorForScope(AMap, scope) {
    if (!scope) return Promise.resolve(null);
    if (mapState.campusAnchor && mapState.campusAnchor.name === scope && mapState.campusAnchor.city) {
      return Promise.resolve(mapState.campusAnchor);
    }
    return new Promise(resolve => {
      const timer = setTimeout(() => resolve(null), 5000);
      try {
        const ps = new AMap.PlaceSearch({ city: '全国', pageSize: 1 });
        ps.search(scope, async (status, result) => {
          clearTimeout(timer);
          const poi = result?.poiList?.pois?.[0];
          const pt = extractLngLat(poi?.location);
          if (status === 'complete' && pt) {
            let city = (poi.cityname || '').trim();
            if (!city) {
              const rev = await reverseGeocodeCity(AMap, pt.lng, pt.lat);
              city = rev?.city || poi.adname || '';
            }
            const anchor = {
              name: scope,
              lng: pt.lng,
              lat: pt.lat,
              city
            };
            saveCampusAnchor(anchor);
            resolve(anchor);
          } else {
            resolve(null);
          }
        });
      } catch {
        clearTimeout(timer);
        resolve(null);
      }
    });
  }

  function isValidCityParam(val) {
    const s = (val || '').trim();
    if (!s || s === '全国') return false;
    return /(市|自治州|地区|盟|区|县)$/.test(s) || /^\d{6}$/.test(s);
  }

  function getEffectiveCenter() {
    const userLoc = mapState.userLocation;
    const anchor = mapState.campusAnchor;
    // 1. User's explicit manual origin pin/search always wins
    if (userLoc && userLoc.source === 'manual') return { center: userLoc, isUser: true, label: userLoc.label || '当前起点' };
    // 2. Explicit campus/city scope beats flaky PC IP geolocation
    if (anchor) return { center: anchor, isUser: false, label: anchor.name };
    // 3. Live map viewport center (just like real Gaode Map: pan map -> search that area)
    if (mapInstance && typeof mapInstance.getCenter === 'function') {
      const mc = extractLngLat(mapInstance.getCenter());
      if (mc && !(Math.abs(mc.lng - 116.397428) < 0.01 && Math.abs(mc.lat - 39.90923) < 0.01 && userLoc)) {
        return { center: { lng: mc.lng, lat: mc.lat, city: userLoc?.city || '' }, isUser: false, label: '当前地图视野' };
      }
    }
    if (userLoc) return { center: userLoc, isUser: true, label: userLoc.label || '当前位置' };
    return { center: null, isUser: false, label: '' };
  }

  function detectCityWithAMap(AMap) {
    return new Promise(resolve => {
      if (!AMap || !AMap.CitySearch) return resolve('');
      const timer = setTimeout(() => resolve(''), 3000);
      try {
        const cs = new AMap.CitySearch();
        cs.getLocalCity((status, result) => {
          clearTimeout(timer);
          if (status === 'complete' && result?.city) {
            resolve(Array.isArray(result.city) ? (result.city[0] || '') : String(result.city));
          } else {
            resolve('');
          }
        });
      } catch {
        clearTimeout(timer);
        resolve('');
      }
    });
  }

  function searchPoisWithAMap(AMap, keyword, { isScope = false, pageSize = 16 } = {}) {
    const rawText = (keyword || '').trim();
    if (!rawText) return Promise.resolve([]);
    const hasAscii = /[a-zA-Z]/.test(rawText);
    const upperText = hasAscii ? rawText.toUpperCase() : rawText;
    const lowerText = hasAscii ? rawText.toLowerCase() : rawText;
    // Canonical query pair: ensures "im"/"IM", "upc"/"UPC", "kfc"/"KFC" always run identical queries
    const primaryText = upperText;
    const secondaryText = lowerText !== upperText ? lowerText : null;

    const scope = (mapState.cityScope || '').trim();
    const cleanScope = scope.replace(/[（(][^）)]*[）)]/g, '').trim();
    const { center: nearbyCenter, isUser: usingUserLoc } = isScope
      ? { center: null, isUser: false }
      : getEffectiveCenter();

    const rawCity = (usingUserLoc ? mapState.userLocation?.city : mapState.campusAnchor?.city)
      || mapState.campusAnchor?.city
      || mapState.userLocation?.city
      || mapState.config?.default_city
      || (isValidCityParam(scope) ? scope : '');
    const activeCity = isValidCityParam(rawCity) ? rawCity : '全国';
    const cityShort = activeCity !== '全国' ? activeCity.replace(/(市|区|县)$/, '') : '';

    const cleanCategory = rawType => {
      if (!rawType || typeof rawType !== 'string') return '';
      const parts = rawType.split(';').map(s => s.trim()).filter(Boolean);
      return parts[parts.length - 1] || '';
    };

    const buildFullAddress = (pname, cityname, adname, addr, name) => {
      const region = [cityname || pname, adname].filter(Boolean).join('');
      const detail = typeof addr === 'string' ? addr.trim() : '';
      if (region && detail && !detail.includes(region)) return `${region} · ${detail}`;
      if (detail) return detail;
      if (region) return region;
      return name || '';
    };

    const mapPois = (pois, sourceTag, ringBonus = 0) => (pois || [])
      .map((p, idx) => {
        const pt = extractLngLat(p?.location);
        if (!p || !pt) return null;
        const name = (p.name || rawText).trim();
        const address = buildFullAddress(p.pname, p.cityname, p.adname, p.address, name);
        return {
          name,
          address,
          category: cleanCategory(p.type),
          city: p.cityname || p.adname || p.pname || '',
          lng: pt.lng,
          lat: pt.lat,
          _amapRank: idx,
          _source: sourceTag,
          _ringBonus: ringBonus
        };
      })
      .filter(Boolean);

    const runPlaceSearch = (q, city, citylimit = false, size = 18) => new Promise(resolve => {
      const timer = setTimeout(() => resolve([]), 5000);
      try {
        const ps = new AMap.PlaceSearch({
          type: AMAP_ALL_POI_TYPES,
          city: city || '全国',
          citylimit: Boolean(citylimit && city && city !== '全国'),
          pageSize: size
        });
        ps.search(q, (status, result) => {
          clearTimeout(timer);
          resolve(status === 'complete' ? mapPois(result?.poiList?.pois, 'place', 0) : []);
        });
      } catch {
        clearTimeout(timer);
        resolve([]);
      }
    });

    const runNearby = (q, center, radius = 2000, size = 20, ringBonus = 18) => new Promise(resolve => {
      const timer = setTimeout(() => resolve([]), 5000);
      try {
        const ps = new AMap.PlaceSearch({
          type: AMAP_ALL_POI_TYPES,
          pageSize: size
        });
        const pt = AMap.LngLat ? new AMap.LngLat(center[0], center[1]) : center;
        ps.searchNearBy(q, pt, radius, (status, result) => {
          clearTimeout(timer);
          resolve(status === 'complete' ? mapPois(result?.poiList?.pois, 'nearby', ringBonus) : []);
        });
      } catch {
        clearTimeout(timer);
        resolve([]);
      }
    });

    const runAutoComplete = (q, city, citylimit = false) => new Promise(resolve => {
      if (!AMap.AutoComplete) return resolve([]);
      const timer = setTimeout(() => resolve([]), 4500);
      try {
        const ac = new AMap.AutoComplete({
          city: city || '全国',
          citylimit: Boolean(citylimit && city && city !== '全国'),
          datatype: 'all'
        });
        ac.search(q, (status, result) => {
          clearTimeout(timer);
          if (status !== 'complete') return resolve([]);
          const tips = (result?.tips || [])
            .filter(t => t && t.name)
            .slice(0, 15)
            .map((t, idx) => {
              const pt = extractLngLat(t.location);
              const addr = [t.district, typeof t.address === 'string' ? t.address : ''].filter(Boolean).join(' · ');
              return {
                name: String(t.name || q).trim(),
                address: addr || String(t.name || ''),
                category: '',
                city: t.district || '',
                lng: pt ? pt.lng : null,
                lat: pt ? pt.lat : null,
                _amapRank: idx,
                _source: 'tip',
                _ringBonus: 0
              };
            });
          resolve(tips);
        });
      } catch {
        clearTimeout(timer);
        resolve([]);
      }
    });

    const dedupeAndLimit = list => {
      const out = [];
      for (const item of list) {
        const hasCoord = Number.isFinite(item.lng) && Number.isFinite(item.lat);
        const dupIdx = out.findIndex(existing => {
          if (existing.name.toLowerCase() !== item.name.toLowerCase()) return false;
          const exHas = Number.isFinite(existing.lng) && Number.isFinite(existing.lat);
          if (hasCoord && exHas) {
            return haversineMeters(existing.lng, existing.lat, item.lng, item.lat) < 80;
          }
          return existing.address === item.address || !hasCoord || !exHas;
        });
        if (dupIdx >= 0) {
          const ex = out[dupIdx];
          const exScore = (Number.isFinite(ex.lng) ? 10 : 0) + (ex.category ? 3 : 0) + (ex.address?.length || 0) * 0.05;
          const curScore = (hasCoord ? 10 : 0) + (item.category ? 3 : 0) + (item.address?.length || 0) * 0.05;
          if (curScore > exScore) {
            out[dupIdx] = { ...item, _hybridScore: Math.max(ex._hybridScore || 0, item._hybridScore || 0) };
          }
          continue;
        }
        out.push(item);
      }
      return out.slice(0, pageSize);
    };

    if (isScope) {
      return Promise.all([runPlaceSearch(primaryText, '全国', false, 15), runAutoComplete(primaryText, '全国', false)])
        .then(([a, b]) => dedupeAndLimit([...a, ...b].filter(x => Number.isFinite(x.lng) && Number.isFinite(x.lat))));
    }

    // Full Gaode-grade Concentric Location-Biased Strategy:
    // Ring 1 (1.5km walking) + Ring 2 (5km campus/district) + Ring 3 (20km metro) + City AutoComplete/PlaceSearch
    const tasks = [];
    const combinedQuery = cleanScope && !primaryText.includes(cleanScope) ? `${cleanScope} ${primaryText}` : primaryText;
    if (nearbyCenter) {
      const centerPt = [Number(nearbyCenter.lng), Number(nearbyCenter.lat)];
      // Ring 1: 1.5km immediate neighborhood (catches local shops, cafes, campus buildings first!)
      tasks.push(runNearby(primaryText, centerPt, 1500, 20, 24));
      // Ring 2: 5km surrounding district (e.g. Heyueli / Tangdaowan around UPC)
      tasks.push(runNearby(primaryText, centerPt, 5000, 20, 16));
      // Ring 3: 20km wider metro fallback
      tasks.push(runNearby(primaryText, centerPt, 20000, 15, 6));
      if (secondaryText) {
        tasks.push(runNearby(secondaryText, centerPt, 5000, 15, 16));
      }
      // City-locked AutoComplete + PlaceSearch for fine-grained tips & named landmarks
      tasks.push(runAutoComplete(primaryText, activeCity, activeCity !== '全国'));
      if (activeCity !== '全国') {
        tasks.push(runPlaceSearch(primaryText, activeCity, true, 15));
      }
      if (combinedQuery !== primaryText) {
        tasks.push(runPlaceSearch(combinedQuery, activeCity, activeCity !== '全国', 10));
      }
    } else {
      tasks.push(runAutoComplete(combinedQuery, activeCity, activeCity !== '全国'));
      tasks.push(runPlaceSearch(combinedQuery, activeCity, activeCity !== '全国', 15));
      if (secondaryText) {
        tasks.push(runAutoComplete(secondaryText, activeCity, activeCity !== '全国'));
      }
    }

    const qLower = rawText.toLowerCase();
    const mentionsOtherCity = /(北京|上海|广州|深圳|杭州|南京|武汉|成都|重庆|西安|天津|苏州|长沙|郑州|沈阳|哈尔滨|省)/.test(rawText);

    return Promise.all(tasks).then(groups => {
      const merged = groups.flat();
      const cLng = nearbyCenter ? Number(nearbyCenter.lng) : NaN;
      const cLat = nearbyCenter ? Number(nearbyCenter.lat) : NaN;

      merged.forEach(item => {
        if (Number.isFinite(item.lng) && Number.isFinite(item.lat) && Number.isFinite(cLng) && Number.isFinite(cLat)) {
          item.distanceM = haversineMeters(cLng, cLat, item.lng, item.lat);
          item.nearUser = usingUserLoc;
        } else {
          item.distanceM = 1e9;
          item.nearUser = false;
        }

        // True Gaode App Hybrid Ranking:
        // Match quality + Logarithmic Distance Decay (nearby match ALWAYS beats 25km-away match!)
        const nLower = (item.name || '').toLowerCase();
        let score = 0;
        if (nLower === qLower) score += 100;
        else if (nLower.startsWith(qLower)) score += 45;
        else if (nLower.includes(qLower)) score += 28;
        else score -= 15;

        // Modest AMap rank & nearby-ring signal (tie-breaker, never overpowers distance!)
        score += (item._ringBonus || 0);
        score += Math.max(0, 12 - (item._amapRank || 0)) * 1.1;

        const addrBlob = `${item.city || ''} ${item.address || ''} ${item.name || ''}`;
        const inSameCity = Boolean(cityShort && addrBlob.includes(cityShort));

        if (nearbyCenter && Number.isFinite(item.distanceM) && item.distanceM < 1e9) {
          // Logarithmic distance decay:
          // 200m -> -10, 1km -> -29, 3km -> -47, 10km -> -69, 30km -> -90, 500km -> -145
          score -= 45 * Math.log10(1 + item.distanceM / 300);
          if (!mentionsOtherCity && item.distanceM > 80000) score -= 80;
        } else if (nearbyCenter && !inSameCity) {
          score -= 75;
        }

        item._hybridScore = score;
      });

      const localPool = nearbyCenter && !mentionsOtherCity
        ? merged.filter(it => it.distanceM <= 50000 || (cityShort && `${it.city || ''} ${it.address || ''}`.includes(cityShort)))
        : merged;
      const pool = localPool.length >= 3 ? localPool : merged;

      const sorted = mapState.searchSort === 'distance' && nearbyCenter
        ? pool.sort((a, b) => (a.distanceM ?? 1e9) - (b.distanceM ?? 1e9) || (b._hybridScore - a._hybridScore))
        : pool.sort((a, b) => (b._hybridScore - a._hybridScore) || ((a.distanceM ?? 1e9) - (b.distanceM ?? 1e9)));

      return dedupeAndLimit(sorted);
    });
  }

  async function geocodeWithAMap(AMap, locationText) {
    const scope = (mapState.cityScope || '').trim();
    if (scope && (!mapState.campusAnchor || mapState.campusAnchor.name !== scope)) {
      await resolveAnchorForScope(AMap, scope);
    }
    const query = scope && !locationText.includes(scope) ? `${scope} ${locationText}` : locationText;
    const pois = await searchPoisWithAMap(AMap, locationText, { isScope: false, pageSize: 1 });
    if (pois.length) {
      return {
        query,
        lng: pois[0].lng,
        lat: pois[0].lat,
        address: pois[0].address ? `${pois[0].name}（${pois[0].address}）` : pois[0].name
      };
    }
    return new Promise(resolve => {
      const timer = setTimeout(() => resolve(null), 5000);
      try {
        const geocoder = new AMap.Geocoder({ city: mapState.campusAnchor?.city || scope || '全国' });
        geocoder.getLocation(query, (status, result) => {
          clearTimeout(timer);
          const geo = result?.geocodes?.[0];
          if (status === 'complete' && geo?.location) {
            resolve({
              query,
              lng: geo.location.lng,
              lat: geo.location.lat,
              address: geo.formattedAddress || query
            });
          } else {
            resolve(null);
          }
        });
      } catch {
        clearTimeout(timer);
        resolve(null);
      }
    });
  }

  function planLegWithAMap(AMap, p1, p2, mode) {
    return new Promise(resolve => {
      const origin = [p1.lng, p1.lat];
      const dest = [p2.lng, p2.lat];
      const straight = AMap.GeometryUtil ? AMap.GeometryUtil.distance(origin, dest) : 0;
      if (straight < 30) {
        resolve({ distance: 0, duration: 0, path: [origin, dest], sameZone: true, fallback: false });
        return;
      }
      let settled = false;
      const done = val => {
        if (settled) return;
        settled = true;
        resolve(val);
      };
      const fallbackEstimate = () => {
        const speedMps = { walking: 1.25, riding: 3.8, transit: 5.5, driving: 9.0 }[mode] || 1.25;
        done({
          distance: straight,
          duration: Math.round(straight / speedMps),
          path: [origin, dest],
          sameZone: false,
          fallback: true
        });
      };
      const timer = setTimeout(fallbackEstimate, 7500);

      try {
        if (mode === 'riding' && AMap.Riding) {
          const riding = new AMap.Riding({ hideMarkers: true });
          riding.search(origin, dest, (status, result) => {
            clearTimeout(timer);
            const route = result?.routes?.[0];
            if (status !== 'complete' || !route) return fallbackEstimate();
            const rides = route.rides || [];
            const path = rides.flatMap(seg => seg.path || []);
            const steps = rides.map(seg => ({
              instruction: seg.instruction || '沿当前道路骑行',
              distance: Number(seg.distance) || 0,
              time: Number(seg.time) || 0
            }));
            done({
              distance: Number(route.distance) || straight,
              duration: Number(route.time) || Math.round(straight / 3.8),
              path: path.length >= 2 ? path : [origin, dest],
              steps,
              sameZone: false,
              fallback: path.length < 2
            });
          });
        } else if (mode === 'transit' && AMap.Transfer) {
          const { center } = getEffectiveCenter();
          const scope = (center?.city || mapState.campusAnchor?.city || mapState.config?.default_city || '青岛市').trim();
          const transfer = new AMap.Transfer({ city: scope, hideMarkers: true });
          transfer.search(origin, dest, (status, result) => {
            clearTimeout(timer);
            const plan = result?.plans?.[0];
            if (status !== 'complete' || !plan) return fallbackEstimate();
            const segs = plan.segments || [];
            const path = segs.flatMap(seg => seg.transit?.path || seg.walking?.path || []);
            const steps = segs.map(seg => ({
              instruction: seg.instruction || seg.transit?.lines?.[0]?.name || '步行换乘',
              distance: Number(seg.distance) || 0,
              time: Number(seg.time) || 0
            }));
            done({
              distance: Number(plan.distance) || straight,
              duration: Number(plan.time) || Math.round(straight / 5.5),
              path: path.length >= 2 ? path : [origin, dest],
              steps,
              sameZone: false,
              fallback: path.length < 2
            });
          });
        } else if (mode === 'driving' && AMap.Driving) {
          const driving = new AMap.Driving({ hideMarkers: true });
          driving.search(origin, dest, (status, result) => {
            clearTimeout(timer);
            const route = result?.routes?.[0];
            if (status !== 'complete' || !route) return fallbackEstimate();
            const rawSteps = route.steps || [];
            const path = rawSteps.flatMap(step => step.path || []);
            const steps = rawSteps.map(step => ({
              instruction: step.instruction || '沿道路行驶',
              distance: Number(step.distance) || 0,
              time: Number(step.time) || 0
            }));
            done({
              distance: Number(route.distance) || straight,
              duration: Number(route.time) || Math.round(straight / 9.0),
              path: path.length >= 2 ? path : [origin, dest],
              steps,
              sameZone: false,
              fallback: path.length < 2
            });
          });
        } else if (AMap.Walking) {
          const walking = new AMap.Walking({ hideMarkers: true });
          walking.search(origin, dest, (status, result) => {
            clearTimeout(timer);
            const route = result?.routes?.[0];
            if (status !== 'complete' || !route) return fallbackEstimate();
            const rawSteps = route.steps || [];
            const path = rawSteps.flatMap(step => step.path || []);
            const steps = rawSteps.map(step => ({
              instruction: step.instruction || '沿道路步行',
              distance: Number(step.distance) || 0,
              time: Number(step.time) || 0
            }));
            done({
              distance: Number(route.distance) || straight,
              duration: Number(route.time) || Math.round(straight / 1.25),
              path: path.length >= 2 ? path : [origin, dest],
              steps,
              sameZone: false,
              fallback: path.length < 2
            });
          });
        } else {
          clearTimeout(timer);
          fallbackEstimate();
        }
      } catch {
        clearTimeout(timer);
        fallbackEstimate();
      }
    });
  }

  function buildAmapNavUri(origin, dest, mode) {
    const modeMap = { walking: 'walk', riding: 'ride', transit: 'bus', driving: 'car' };
    const m = modeMap[mode] || 'walk';
    const toPart = `${dest.lng},${dest.lat},${encodeURIComponent(dest.name || '目的地')}`;
    const fromPart = origin && Number.isFinite(origin.lng) && Number.isFinite(origin.lat)
      ? `&from=${origin.lng},${origin.lat},${encodeURIComponent(origin.label || origin.name || '我的位置')}`
      : '';
    return `https://uri.amap.com/navigation?to=${toPart}${fromPart}&mode=${m}&policy=1&src=lifepilot&callnative=1`;
  }

  function renderWeatherPill() {
    const host = document.querySelector('#map-weather-pill');
    if (!host) return;
    const w = mapState.weatherInfo;
    if (!w) {
      host.hidden = true;
      host.innerHTML = '';
      return;
    }
    host.hidden = false;
    const imp = w.impact;
    const isAdverse = Boolean(imp?.is_adverse);
    const weatherIcon = /雨/.test(w.weather)
      ? mapBadge('rain', 'sky', 13)
      : /雪/.test(w.weather)
        ? mapBadge('snow', 'lavender', 13)
        : /阴|云/.test(w.weather)
          ? mapBadge('cloud', 'mint', 13)
          : mapBadge('sun', 'yellow', 13);
    host.className = `map-weather-pill ${isAdverse ? 'is-adverse' : ''}`;
    host.innerHTML = `<span class="map-weather-inline">${weatherIcon} ${esc(w.city)} ${esc(w.weather)} ${w.temperature ? `${esc(w.temperature)}°C` : ''}</span>${isAdverse && imp?.affected_count ? `<button type="button" class="map-weather-act" data-weather-replan="1">${imp.affected_count}项室外受影响 · 重排</button>` : ''}`;
  }

  async function refreshWeather(AMap) {
    if (!AMap || !AMap.Weather) return;
    const { center } = getEffectiveCenter();
    const city = (center?.city || mapState.campusAnchor?.city || mapState.userLocation?.city || mapState.config?.default_city || '').trim();
    if (!isValidCityParam(city)) return;
    if (mapState.weatherInfo && mapState.weatherInfo.city === city) {
      renderWeatherPill();
      return;
    }
    try {
      const weather = new AMap.Weather();
      weather.getLive(city, async (err, data) => {
        if (err || !data?.weather) return;
        const info = {
          city: String(data.city || city),
          weather: String(data.weather),
          temperature: data.temperature != null ? String(data.temperature) : null,
          windpower: data.windPower != null ? String(data.windPower) : null,
          impact: null
        };
        try {
          info.impact = await api('/copilot/weather-check', 'POST', {
            city: info.city,
            weather: info.weather,
            temperature: info.temperature,
            windpower: info.windpower,
            tz_name: Intl.DateTimeFormat().resolvedOptions().timeZone || 'Asia/Shanghai'
          });
        } catch {}
        mapState.weatherInfo = info;
        renderWeatherPill();
      });
    } catch {}
  }

  function applyMapLayers() {
    if (!mapInstance || !window.AMap) return;
    const AMap = window.AMap;
    if (mapState.satelliteOn) {
      if (!satelliteLayer && AMap.TileLayer?.Satellite) satelliteLayer = new AMap.TileLayer.Satellite();
      if (!roadNetLayer && AMap.TileLayer?.RoadNet) roadNetLayer = new AMap.TileLayer.RoadNet();
      if (satelliteLayer) mapInstance.add(satelliteLayer);
      if (roadNetLayer) mapInstance.add(roadNetLayer);
    } else {
      if (satelliteLayer) { try { mapInstance.remove(satelliteLayer); } catch {} }
      if (roadNetLayer) { try { mapInstance.remove(roadNetLayer); } catch {} }
    }
    if (mapState.trafficOn) {
      if (!trafficLayer && AMap.TileLayer?.Traffic) trafficLayer = new AMap.TileLayer.Traffic({ autoRefresh: true, interval: 180 });
      if (trafficLayer) mapInstance.add(trafficLayer);
    } else {
      if (trafficLayer) { try { mapInstance.remove(trafficLayer); } catch {} }
    }
    if (typeof mapInstance.setPitch === 'function') {
      mapInstance.setPitch(mapState.view3D ? 50 : 0);
    }
    document.querySelectorAll('[data-amap-tool]').forEach(btn => {
      const t = btn.dataset.amapTool;
      if (t === 'satellite') btn.classList.toggle('is-active', mapState.satelliteOn);
      else if (t === 'traffic') btn.classList.toggle('is-active', mapState.trafficOn);
      else if (t === '3d') btn.classList.toggle('is-active', mapState.view3D);
      else if (t === 'ruler') btn.classList.toggle('is-active', mapState.rulerOn);
    });
  }

  function toggleRuler() {
    if (!mapInstance || !window.AMap) return;
    const AMap = window.AMap;
    if (!AMap.RangingTool) {
      if (setNotice) setNotice('测距工具正在加载，请稍后再试');
      return;
    }
    if (!rangingTool) {
      rangingTool = new AMap.RangingTool(mapInstance);
      rangingTool.on('end', () => {
        mapState.rulerOn = false;
        applyMapLayers();
      });
    }
    mapState.rulerOn = !mapState.rulerOn;
    if (mapState.rulerOn) {
      rangingTool.turnOn();
      if (setNotice) setNotice('测距已开：在地图上点两点量距离，双击结束。');
    } else {
      rangingTool.turnOff();
    }
    applyMapLayers();
  }

  function clearNearbyMarkers() {
    if (mapInstance && nearbyMarkers.length) {
      try { mapInstance.remove(nearbyMarkers); } catch {}
    }
    nearbyMarkers = [];
    mapState.activeNearbyCat = '';
    document.querySelectorAll('[data-amap-nearby]').forEach(el => el.classList.remove('is-active'));
  }

  function renderNavDrawer() {
    const host = document.querySelector('#amap-nav-drawer');
    if (!host) return;
    const nav = mapState.navPreview;
    if (!nav) {
      host.hidden = true;
      host.innerHTML = '';
      return;
    }
    host.hidden = false;
    const stepsHtml = (nav.steps || []).length
      ? `<ol class="amap-nav-steps">${nav.steps.map(s => `<li><span>${esc(s.instruction)}</span>${s.distance ? `<small>${esc(formatDistance(s.distance))}</small>` : ''}</li>`).join('')}</ol>`
      : '<p class="amap-nav-empty">已在地图标出推荐路线。</p>';
    host.innerHTML = `<div class="amap-nav-head">
      <div class="amap-nav-title">
        <strong>去「${esc(nav.dest.name)}」</strong>
        <span>${MODE_META[nav.mode]?.label || '步行'} · ${esc(formatDistance(nav.distance))} · ${esc(formatDuration(nav.duration))}</span>
      </div>
      <div class="amap-nav-acts">
        <a class="button map-mini-btn" href="${esc(nav.uri)}" target="_blank" rel="noopener noreferrer">高德导航</a>
        <button type="button" class="icon-button" data-amap-nav-close="1" aria-label="关闭导航">${mapSvg('close', 14)}</button>
      </div>
    </div>${stepsHtml}`;
  }

  function clearNavigation() {
    if (mapInstance && navPolyline) {
      try { mapInstance.remove(navPolyline); } catch {}
    }
    navPolyline = null;
    mapState.navPreview = null;
    renderNavDrawer();
  }

  async function navigateToPoi(dest) {
    if (!dest || !Number.isFinite(dest.lng) || !Number.isFinite(dest.lat)) return;
    if (!mapInstance || !window.AMap) return;
    const AMap = window.AMap;
    const { center: origin } = getEffectiveCenter();
    const startPt = origin && Number.isFinite(origin.lng) && Number.isFinite(origin.lat)
      ? origin
      : extractLngLat(mapInstance.getCenter());
    if (!startPt) return;

    const mode = mapState.mode;
    mapState.statusText = `正在规划到「${dest.name}」的${MODE_META[mode]?.label || '步行'}路线…`;
    updateSidebarDom();

    const leg = await planLegWithAMap(AMap, startPt, dest, mode);
    clearNavigation();

    if (leg.path && leg.path.length >= 2) {
      navPolyline = new AMap.Polyline({
        path: leg.path,
        strokeColor: '#16a34a',
        strokeWeight: 7,
        strokeOpacity: 0.94,
        lineJoin: 'round',
        showDir: true,
        zIndex: 135
      });
      mapInstance.add(navPolyline);
      mapInstance.setFitView([navPolyline], false, [70, 70, 140, 70]);
    }
    mapState.navPreview = {
      dest,
      mode,
      distance: leg.distance,
      duration: leg.duration,
      steps: leg.steps || [],
      uri: buildAmapNavUri(startPt, dest, mode)
    };
    renderNavDrawer();
    mapState.statusText = `已规划到「${dest.name}」：${formatDistance(leg.distance)} · ${formatDuration(leg.duration)}`;
    updateSidebarDom();
  }

  function openPoiActionInfoWindow(poi) {
    if (!mapInstance || !window.AMap || !poi) return;
    const AMap = window.AMap;
    const pos = [poi.lng, poi.lat];
    const { center: origin } = getEffectiveCenter();
    const navUri = buildAmapNavUri(origin, poi, mapState.mode);
    const distStr = Number.isFinite(poi.distanceM) && poi.distanceM < 500000 ? ` · 距当前 ${formatDistance(poi.distanceM)}` : '';
    window.__lifepilotLastSearchPoi = poi;
    if (!infoWindow) infoWindow = new AMap.InfoWindow({ offset: new AMap.Pixel(0, -34) });
    infoWindow.setContent(`<div style="min-width:230px;line-height:1.5;font-family:system-ui,sans-serif;color:#101216;padding:4px 2px;">
      <div style="font-weight:700;font-size:14px;margin-bottom:2px;">${esc(poi.name)}</div>
      <div style="font-size:11.5px;color:#0f766e;margin-bottom:2px;">${esc(poi.category || '高德精选点位')}${esc(distStr)}</div>
      <div style="font-size:12px;color:#525c6b;margin-bottom:8px;">${esc(poi.address || '')}</div>
      <div style="display:flex;gap:6px;flex-wrap:wrap;">
        <button type="button" class="button map-mini-btn" data-search-pin-go="1">到这里去</button>
        <button type="button" class="button secondary map-mini-btn" data-search-pin-origin="1">设为起点</button>
        <a class="button secondary map-mini-btn" href="${esc(navUri)}" target="_blank" rel="noopener noreferrer">高德导航</a>
      </div>
    </div>`);
    infoWindow.open(mapInstance, pos);
  }

  async function searchNearbyCategory(query, label) {
    if (!mapInstance || !window.AMap) return;
    const AMap = window.AMap;
    clearNearbyMarkers();
    if (!query) {
      mapState.statusText = '已清除周边探索标记';
      updateSidebarDom();
      return;
    }
    mapState.activeNearbyCat = query;
    document.querySelectorAll('[data-amap-nearby]').forEach(el => {
      el.classList.toggle('is-active', el.dataset.amapNearby === query);
    });
    mapState.statusText = `正在搜索周边「${label || query}」…`;
    updateSidebarDom();

    const items = await searchPoisWithAMap(AMap, query, { isScope: false, pageSize: 16 });
    const valid = items.filter(it => Number.isFinite(it.lng) && Number.isFinite(it.lat));
    if (!valid.length) {
      mapState.statusText = `周边暂未找到「${label || query}」`;
      updateSidebarDom();
      return;
    }
    valid.forEach((poi, idx) => {
      const m = new AMap.Marker({
        position: [poi.lng, poi.lat],
        content: `<div class="amap-nearby-pin"><span>${idx + 1}</span></div>`,
        offset: new AMap.Pixel(-13, -32),
        zIndex: 115
      });
      m.on('click', () => {
        mapInstance.panTo([poi.lng, poi.lat]);
        openPoiActionInfoWindow(poi);
      });
      mapInstance.add(m);
      nearbyMarkers.push(m);
    });
    mapInstance.setFitView(nearbyMarkers, false, [70, 70, 90, 70]);
    openPoiActionInfoWindow(valid[0]);
    mapState.statusText = `附近找到 ${valid.length} 个「${label || query}」，点标点可直接导航或设为起点。`;
    updateSidebarDom();
  }

  function openStopInfoWindow(stop, index, { pan = true } = {}) {
    if (!mapInstance || !window.AMap) return;
    const coord = mapState.resolved.get(stop.task_id);
    if (!coord || coord.error) return;
    const AMap = window.AMap;
    const { center: origin } = getEffectiveCenter();
    const poi = { name: stop.location || stop.title, lng: coord.lng, lat: coord.lat, address: coord.address };
    window.__lifepilotLastSearchPoi = poi;
    const navUri = buildAmapNavUri(origin, poi, mapState.mode);
    const html = `<div style="min-width:220px;line-height:1.5;font-family:system-ui,sans-serif;color:#101216;padding:4px 2px;">
      <div style="font-weight:700;font-size:14px;margin-bottom:4px;">${index}. ${esc(stop.title)}</div>
      <div style="font-size:12px;color:#496481;margin-bottom:2px;">${esc(formatTimeRange(stop))}${stop.duration_minutes ? ` · ${stop.duration_minutes} 分钟` : ''}</div>
      <div style="font-size:12px;color:#525c6b;">地点：${esc(stop.location || '未填写')}</div>
      ${coord.address && coord.address !== stop.location ? `<div style="font-size:11px;color:#737e8f;margin-bottom:6px;">定位：${esc(coord.address)}</div>` : ''}
      ${stop.venue_hours ? `<div style="font-size:11px;color:#0f766e;margin-bottom:6px;">开放时段：${esc(stop.venue_hours)}</div>` : ''}
      <div style="display:flex;gap:6px;flex-wrap:wrap;margin-top:6px;">
        <button type="button" class="button map-mini-btn" data-search-pin-go="1">路线指引</button>
        <a class="button secondary map-mini-btn" href="${esc(navUri)}" target="_blank" rel="noopener noreferrer">高德导航</a>
      </div>
    </div>`;
    if (!infoWindow) {
      infoWindow = new AMap.InfoWindow({ offset: new AMap.Pixel(0, -34) });
    }
    infoWindow.setContent(html);
    const pos = [coord.lng, coord.lat];
    if (pan) mapInstance.panTo(pos);
    infoWindow.open(mapInstance, pos);
  }

  function refineBoxMarkup() {
    const selected = activeStops().find(s => s.task_id === mapState.selectedTaskId);
    if (!selected) return '';
    const coord = mapState.resolved.get(selected.task_id);
    if (selected.location && coord && !coord.error) return '';
    return `<div class="map-refine-box">
      <label for="map-stop-refine">校准「${esc(selected.title)}」位置</label>
      <div class="map-refine-row">
        <input type="text" id="map-stop-refine" class="field-input" data-task-id="${esc(selected.task_id)}" value="${esc(selected.location || '')}" placeholder="输入楼栋/地点名" autocomplete="off">
      </div>
    </div>`;
  }

  function originBoxMarkup() {
    const loc = mapState.userLocation;
    return `<div class="map-origin-box">
      <div class="map-origin-head">
        <span class="map-origin-title"><span class="map-origin-dot-sm"></span>${loc ? esc(loc.label || '当前位置') : '未设起点'}</span>
        <div class="map-origin-btns">
          <button type="button" class="button secondary map-mini-btn ${mapState.pickOriginMode ? 'is-active' : ''}" data-action="map-pick-origin">${mapSvg('pin', 13)}${mapState.pickOriginMode ? '取消点选' : '点图设起点'}</button>
        </div>
      </div>
      <input type="text" id="map-origin-search" class="field-input map-origin-input" placeholder="输入起点位置" autocomplete="off">
    </div>`;
  }

  function optimizerBoxMarkup() {
    const stops = activeStops();
    const checkedCount = stops.filter(s => isStopChecked(s.task_id)).length;
    const opt = mapState.optimizedResult;
    return `<div class="map-opt-bar">
      <div class="map-opt-actions">
        <button type="button" class="button map-opt-btn" data-action="map-optimize-route" ${mapState.optimizing || checkedCount < 2 ? 'disabled' : ''}>${mapSvg('route', 15)}${mapState.optimizing ? '计算中…' : `规划最优路线 (${checkedCount})`}</button>
      </div>
      ${opt ? `<div class="map-opt-result">
        <p>${esc(opt.summary)}</p>
        <div class="map-opt-result-btns">
          <button type="button" class="button map-mini-btn" data-action="map-apply-plan" ${mapState.applyingPlan ? 'disabled' : ''}>${mapState.applyingPlan ? '同步中…' : '同步到今日计划'}</button>
          <button type="button" class="button secondary map-mini-btn" data-action="map-reset-order">还原顺序</button>
        </div>
      </div>` : ''}
    </div>`;
  }

  function updateSidebarDom() {
    const host = document.querySelector('#map-stops-host');
    const summaryHost = document.querySelector('#map-summary-host');
    const statusEl = document.querySelector('#map-canvas-status');
    const refineHost = document.querySelector('#map-refine-host');
    const originHost = document.querySelector('#map-origin-host');
    const optHost = document.querySelector('#map-opt-host');
    if (statusEl) statusEl.textContent = mapState.statusText;
    if (summaryHost) summaryHost.innerHTML = summaryMarkup();
    if (host) host.innerHTML = stopsListMarkup();
    if (optHost) optHost.innerHTML = optimizerBoxMarkup();
    if (originHost && document.activeElement?.id !== 'map-origin-search') {
      originHost.innerHTML = originBoxMarkup();
    }
    if (refineHost && document.activeElement?.id !== 'map-stop-refine') {
      refineHost.innerHTML = refineBoxMarkup();
    }
  }

  function refreshMarkerIcons() {
    const stops = activeStops();
    stops.forEach((stop, idx) => {
      const marker = markerMap.get(stop.task_id);
      if (!marker) return;
      const selected = stop.task_id === mapState.selectedTaskId;
      marker.setContent(markerHtml(idx + 1, selected));
      marker.setzIndex(selected ? 120 : 100);
    });
  }

  async function mountAndPlot() {
    const seq = ++renderSeq;
    const container = document.querySelector('#amap-stage');
    if (!container) return;

    await ensureConfig().catch(err => { mapState.errorText = err.message; });
    if (seq !== renderSeq) return;

    if (!mapState.config?.configured) {
      mapState.statusText = '未配置高德地图 Key';
      updateSidebarDom();
      return;
    }

    if (!mapState.dayData || mapState.dayData.day !== state.mapDay) {
      await loadDay(state.mapDay);
      if (seq !== renderSeq) return;
    }

    mapState.statusText = '正在加载高德地图…';
    updateSidebarDom();

    let AMap;
    try {
      AMap = await loadAMapSdk(mapState.config.key, mapState.config.security_js_code);
    } catch (err) {
      mapState.errorText = err.message;
      mapState.statusText = '地图加载失败';
      updateSidebarDom();
      const overlay = document.querySelector('#map-fallback-overlay');
      if (overlay) {
        overlay.hidden = false;
        overlay.innerHTML = `<h3>地图加载失败</h3><p>${esc(err.message)}</p><button type="button" class="button secondary" data-action="map-retry-load">重新加载</button>`;
      }
      return;
    }
    if (seq !== renderSeq) return;

    const overlay = document.querySelector('#map-fallback-overlay');
    if (overlay) overlay.hidden = true;

    if (!mapInstance || mapContainerEl !== container) {
      if (mapInstance && typeof mapInstance.destroy === 'function') {
        try { mapInstance.destroy(); } catch {}
      }
      satelliteLayer = null;
      roadNetLayer = null;
      trafficLayer = null;
      rangingTool = null;
      infoWindow = null;
      userLocationMarker = null;
      userAccuracyCircle = null;
      searchPinMarker = null;
      nearbyMarkers = [];
      navPolyline = null;
      mapContainerEl = container;
      const { center: initCenter } = getEffectiveCenter();
      const mapOpts = {
        zoom: 16,
        center: (initCenter && Number.isFinite(initCenter.lng) && Number.isFinite(initCenter.lat))
          ? [Number(initCenter.lng), Number(initCenter.lat)]
          : [120.1778, 35.9426],
        viewMode: '3D',
        pitch: mapState.view3D ? 50 : 0,
        resizeEnable: true,
        showLabel: true,
        showBuildingBlock: true,
        features: ['bg', 'road', 'building', 'point']
      };
      mapInstance = new AMap.Map(container, mapOpts);
      if (AMap.Scale) mapInstance.addControl(new AMap.Scale());
      if (AMap.ToolBar) mapInstance.addControl(new AMap.ToolBar({ position: 'RB' }));
      applyMapLayers();
      refreshWeather(AMap);
      mapInstance.on('click', event => {
        if (!mapState.pickOriginMode || !event?.lnglat) return;
        const lng = event.lnglat.getLng();
        const lat = event.lnglat.getLat();
        saveUserLocation({
          lng,
          lat,
          label: `手动起点（${lng.toFixed(4)}, ${lat.toFixed(4)}）`,
          source: 'manual'
        });
        mapState.pickOriginMode = false;
        const stage = document.querySelector('#amap-stage');
        if (stage) stage.classList.remove('is-picking-origin');
        if (setNotice) setNotice('已把这里设为起点。');
        mountAndPlot();
      });
    }

    mapInstance.clearMap();
    markerMap.clear();
    userLocationMarker = null;
    routeOverlays = [];
    mapState.legs = [];

    if (!mapState.userLocation && !mapState.autoLocateAttempted) {
      await locateMe({ silent: true, panTo: false });
      if (seq !== renderSeq) return;
    }

    const overlays = [];
    const userMarker = renderUserLocationMarker(AMap);
    if (userMarker) overlays.push(userMarker);

    const stops = activeStops();
    if (!stops.length) {
      if (userMarker && mapState.userLocation) {
        mapInstance.setZoomAndCenter(15, [mapState.userLocation.lng, mapState.userLocation.lat]);
      }
      mapState.statusText = mapState.userLocation
        ? '已显示当前位置（当日暂无带地点的任务或排程）'
        : '当前日期暂无带地点的任务或排程';
      updateSidebarDom();
      return;
    }

    mapState.statusText = `正在解析 ${stops.length} 个任务地点…`;
    updateSidebarDom();

    const resolvedStops = [];
    for (let i = 0; i < stops.length; i++) {
      if (seq !== renderSeq) return;
      const stop = stops[i];
      if (!stop.location) {
        mapState.resolved.set(stop.task_id, { error: '未填写地点' });
        continue;
      }
      let coord = stop.cached_coord || null;
      const scope = (mapState.cityScope || '').trim();
      const expectedQuery = scope && !stop.location.includes(scope) ? `${scope} ${stop.location}` : stop.location;
      const prev = mapState.resolved.get(stop.task_id);
      if (!coord && prev && !prev.error && prev.query === expectedQuery) {
        coord = prev;
      }
      if (!coord) {
        const hit = await geocodeWithAMap(AMap, stop.location);
        if (seq !== renderSeq) return;
        if (hit) {
          coord = hit;
          api('/map/geocode-cache', 'PUT', {
            query: hit.query,
            lng: hit.lng,
            lat: hit.lat,
            address: hit.address
          }).catch(() => {});
        }
      }
      if (coord) {
        mapState.resolved.set(stop.task_id, { ...coord, query: expectedQuery });
        resolvedStops.push({ stop, index: i + 1, coord, checked: isStopChecked(stop.task_id) });
      } else {
        mapState.resolved.set(stop.task_id, { error: '地图上没找到这个地方，写具体一点或改下左侧范围试试' });
      }
    }

    if (seq !== renderSeq || !mapInstance) return;

    const fitOverlays = [];
    resolvedStops.forEach(({ stop, index, coord, checked }) => {
      if (!mapInstance) return;
      const selected = stop.task_id === mapState.selectedTaskId;
      const marker = new AMap.Marker({
        position: [coord.lng, coord.lat],
        content: markerHtml(index, selected),
        offset: new AMap.Pixel(-15, -36),
        zIndex: selected ? 120 : (checked ? 100 : 80)
      });
      marker.on('click', () => {
        mapState.selectedTaskId = stop.task_id;
        refreshMarkerIcons();
        openStopInfoWindow(stop, index);
        updateSidebarDom();
      });
      mapInstance.add(marker);
      markerMap.set(stop.task_id, marker);
      overlays.push(marker);
      fitOverlays.push(marker);
    });

    // Only include userLocationMarker in fitView if it's within 50km of the stops
    // (prevents cross-province IP drift from zooming the map out to level 5!)
    if (userMarker && mapState.userLocation && resolvedStops.length) {
      const nearAnyStop = resolvedStops.some(
        ({ coord }) => haversineMeters(mapState.userLocation.lng, mapState.userLocation.lat, coord.lng, coord.lat) <= 50000
      );
      if (nearAnyStop) fitOverlays.push(userMarker);
    } else if (userMarker) {
      fitOverlays.push(userMarker);
    }

    if (fitOverlays.length === 1) {
      mapInstance.setZoomAndCenter(16, fitOverlays[0].getPosition(), true);
      if (typeof mapInstance.panBy === 'function') mapInstance.panBy(0, 48, 0);
    } else if (fitOverlays.length > 1) {
      mapInstance.setFitView(fitOverlays, false, [56, 56, 56, 56]);
    }

    const mode = mapState.mode;
    const strokeColor = MODE_META[mode]?.color || '#496481';
    const routeNodes = resolvedStops.filter(item => item.checked);

    if (routeNodes.length >= 1) {
      mapState.statusText = `正在规划${MODE_META[mode]?.label || '步行'}路线…`;
      updateSidebarDom();

      // First leg from live userLocation -> first checked stop
      if (mapState.userLocation && routeNodes.length >= 1) {
        const first = routeNodes[0];
        const leg = await planLegWithAMap(AMap, mapState.userLocation, first.coord, mode);
        if (seq !== renderSeq || !mapInstance) return;
        mapState.legs.push({
          fromId: '__origin__',
          toId: first.stop.task_id,
          distance: leg.distance,
          duration: leg.duration,
          sameZone: leg.sameZone,
          fallback: leg.fallback,
          mode
        });
        if (!leg.sameZone && leg.path.length >= 2) {
          const polyline = new AMap.Polyline({
            path: leg.path,
            strokeColor: '#2563eb',
            strokeWeight: leg.fallback ? 3 : 6,
            strokeOpacity: leg.fallback ? 0.7 : 0.92,
            strokeStyle: leg.fallback ? 'dashed' : 'solid',
            lineJoin: 'round',
            showDir: !leg.fallback
          });
          mapInstance.add(polyline);
          routeOverlays.push(polyline);
          overlays.push(polyline);
          if ((leg.distance || 0) <= 50000) fitOverlays.push(polyline);
        }
      }

      for (let i = 0; i < routeNodes.length - 1; i++) {
        if (seq !== renderSeq) return;
        const from = routeNodes[i];
        const to = routeNodes[i + 1];
        const sameZone = Boolean(from.stop.zone && to.stop.zone && from.stop.zone === to.stop.zone && from.stop.location === to.stop.location);
        const leg = sameZone
          ? { distance: 0, duration: 0, path: [[from.coord.lng, from.coord.lat], [to.coord.lng, to.coord.lat]], sameZone: true, fallback: false }
          : await planLegWithAMap(AMap, from.coord, to.coord, mode);
        if (seq !== renderSeq || !mapInstance) return;
        mapState.legs.push({
          fromId: from.stop.task_id,
          toId: to.stop.task_id,
          distance: leg.distance,
          duration: leg.duration,
          sameZone: leg.sameZone,
          fallback: leg.fallback,
          mode
        });
        if (!leg.sameZone && leg.path.length >= 2) {
          const polyline = new AMap.Polyline({
            path: leg.path,
            strokeColor,
            strokeWeight: leg.fallback ? 3 : 6,
            strokeOpacity: leg.fallback ? 0.65 : 0.9,
            strokeStyle: leg.fallback ? 'dashed' : 'solid',
            lineJoin: 'round',
            showDir: !leg.fallback
          });
          mapInstance.add(polyline);
          routeOverlays.push(polyline);
          overlays.push(polyline);
          if ((leg.distance || 0) <= 50000) fitOverlays.push(polyline);
        }
      }
      if (fitOverlays.length === 1) {
        mapInstance.setZoomAndCenter(16, fitOverlays[0].getPosition(), true);
        if (typeof mapInstance.panBy === 'function') mapInstance.panBy(0, 62, 0);
      } else if (fitOverlays.length > 1) {
        mapInstance.setFitView(fitOverlays, false, [56, 56, 56, 56]);
      }
    }

    mapState.statusText = resolvedStops.length
      ? `已定位 ${resolvedStops.length} / ${stops.length} 个点位 · ${MODE_META[mode]?.label || '步行'}路线（高德地图）`
      : '暂未能定位当前列表中的地点，请尝试填写「检索范围（城市/学校）」';
    updateSidebarDom();

    if (mapState.selectedTaskId) {
      const hit = resolvedStops.find(item => item.stop.task_id === mapState.selectedTaskId);
      if (hit) openStopInfoWindow(hit.stop, hit.index, { pan: false });
    }
  }

  function summaryMarkup() {
    const stops = activeStops();
    const resolvedCount = stops.filter(s => {
      const c = mapState.resolved.get(s.task_id);
      return c && !c.error;
    }).length;
    const totalDist = mapState.legs.reduce((sum, leg) => sum + (leg.distance || 0), 0);
    const totalDur = mapState.legs.reduce((sum, leg) => sum + (leg.duration || 0), 0);
    return `<div class="map-summary-metric"><span>已定位点位</span><strong>${resolvedCount} / ${stops.length}</strong></div>
      <div class="map-summary-metric"><span>预计总路程</span><strong>${mapState.legs.length ? formatDistance(totalDist) : '—'}</strong></div>
      <div class="map-summary-metric"><span>预计总通勤</span><strong>${mapState.legs.length ? formatDuration(totalDur) : '—'}</strong></div>`;
  }

  function stopsListMarkup() {
    const stops = activeStops();
    if (!stops.length) {
      return `<p class="plan-hint">当日暂无带地点的任务。</p>`;
    }
    const legByFrom = new Map(mapState.legs.map(leg => [leg.fromId, leg]));
    const originLeg = legByFrom.get('__origin__');
    const optByTask = new Map((mapState.optimizedResult?.stops || []).map(s => [s.task_id, s]));
    const fmtClock = iso => iso ? new Date(iso).toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit', hour12: false }) : '';

    return `${originLeg ? `<div class="map-leg-connector is-origin"><strong>从当前位置出发</strong><span>${MODE_META[originLeg.mode]?.label || '步行'}</span><strong>${formatDistance(originLeg.distance)}</strong><span>· ${formatDuration(originLeg.duration)}${originLeg.fallback ? '（估算）' : ''}</span></div>` : ''}<ol class="map-stops-list">${stops.map((stop, idx) => {
      const coord = mapState.resolved.get(stop.task_id);
      const unresolved = !stop.location || Boolean(coord?.error);
      const selected = stop.task_id === mapState.selectedTaskId;
      const checked = isStopChecked(stop.task_id);
      const leg = legByFrom.get(stop.task_id);
      const optStop = optByTask.get(stop.task_id);
      const sourceBadge = stop.source_type === 'planned' ? '已排程' : stop.source_type === 'deadline' ? '当日截止' : '待办任务';
      return `<li class="${checked ? '' : 'is-unchecked'}">
        <div class="map-stop-row">
          <input type="checkbox" class="map-stop-check" data-action="map-toggle-stop" data-id="${esc(stop.task_id)}" ${checked ? 'checked' : ''} aria-label="纳入路线：${esc(stop.title)}">
          <button type="button" class="map-stop-card ${selected ? 'is-selected' : ''} ${unresolved ? 'is-unresolved' : ''}" data-action="map-focus-stop" data-id="${esc(stop.task_id)}">
            <span class="map-stop-badge">${idx + 1}</span>
            <span class="map-stop-body">
              <span class="map-stop-title-row"><strong>${esc(stop.title)}</strong><span class="tag">${sourceBadge}</span>${optStop ? (optStop.deadline_ok ? '<span class="tag success">准时</span>' : '<span class="tag warning">超时风险</span>') : ''}</span>
              <span class="map-stop-meta"><span>${optStop ? `预计 ${fmtClock(optStop.eta_start)}–${fmtClock(optStop.eta_end)}` : esc(formatTimeRange(stop))}</span><span>· ${esc(stop.location || '未填写地点')}</span></span>
              ${stop.venue_hours ? `<span class="map-stop-meta">开放 ${esc(stop.venue_hours)}</span>` : ''}
              <span class="map-stop-status">${unresolved ? esc(coord?.error || '待补充地点') : esc(coord?.address || '已定位')}</span>
            </span>
          </button>
        </div>
        ${leg ? `<div class="map-leg-connector">${leg.sameZone ? '<strong>同区域顺路</strong><span>· 无需往返通勤</span>' : `<span>${MODE_META[leg.mode]?.label || '步行'}</span><strong>${formatDistance(leg.distance)}</strong><span>· ${formatDuration(leg.duration)}${leg.fallback ? '（直线估算）' : ''}</span>`}</div>` : ''}
      </li>`;
    }).join('')}</ol>`;
  }

  function renderPage() {
    const day = state.mapDay || dayKey(new Date());
    const extras = mapState.dayData?.other_located_tasks || [];
    const hasPlannedForDay = Boolean((mapState.dayData?.stops || []).length);
    const configured = mapState.config ? mapState.config.configured : true;

    return `${heading('地图规划', '')}
      <div class="map-planning-layout">
        <section class="panel map-sidebar" aria-label="路线与点位控制">
          <div class="map-controls-row">
            <div class="map-date-nav">
              <button type="button" class="icon-button" data-action="map-shift-day" data-offset="-1" aria-label="前一天" ${disabled()}>${icon('back', 16)}</button>
              <input type="date" id="map-day-input" class="field-input map-date-input" value="${esc(day)}" aria-label="选择规划日期" ${disabled()}>
              <button type="button" class="icon-button" data-action="map-shift-day" data-offset="1" aria-label="后一天" ${disabled()}>${icon('arrow', 16)}</button>
            </div>
            <button type="button" class="text-button" data-action="map-today" ${disabled()}>回到今天</button>
          </div>
          <div class="map-mode-switch" role="group" aria-label="选择出行方式">
            ${Object.entries(MODE_META).map(([key, meta]) => `<button type="button" class="map-mode-btn ${mapState.mode === key ? 'is-active' : ''}" data-action="map-mode" data-mode="${key}" aria-pressed="${mapState.mode === key}">${mapSvg(meta.icon, 14)}<span>${meta.label}</span></button>`).join('')}
          </div>
          <div id="map-origin-host">${originBoxMarkup()}</div>
          <form id="map-scope-form" class="map-scope-bar" autocomplete="off">
            <input type="text" id="map-city-scope" class="field-input" value="${esc(mapState.cityScope)}" placeholder="校园或城市范围（回车切换）" aria-label="检索城市或校园范围">
          </form>
          <div id="map-opt-host">${optimizerBoxMarkup()}</div>
          <div id="map-refine-host">${refineBoxMarkup()}</div>
          <div id="map-summary-host" class="map-summary-strip">${summaryMarkup()}</div>
          <div id="map-stops-host">${stopsListMarkup()}</div>
          ${hasPlannedForDay && extras.length ? `<label class="preference-row"><span>纳入其他待办（${extras.length} 项）</span><input type="checkbox" id="map-include-backlog" ${mapState.includeBacklog ? 'checked' : ''}></label>` : ''}
        </section>
        <section class="panel map-canvas-panel" aria-label="地图视图">
          <div class="map-canvas-toolbar">
            <span id="map-weather-pill" class="map-weather-pill" hidden></span>
            <div class="map-canvas-actions">
              <button type="button" class="button secondary" data-action="map-locate-me">${mapSvg('crosshair', 14)}定位</button>
              <button type="button" class="button secondary" data-action="map-fit-all">${mapSvg('expand', 14)}全览</button>
              <button type="button" class="button secondary" data-action="map-open-selected-task">${mapSvg('task', 14)}查看任务</button>
            </div>
          </div>
          <div class="map-stage-wrap">
            <div class="amap-floating-top">
              <div class="amap-floating-search" role="search" aria-label="搜索地点">
                ${mapBadge('search', 'sky', 14)}
                <input type="text" id="map-canvas-search" class="amap-floating-search-input" placeholder="搜索地点或楼栋" autocomplete="off">
              </div>
              <div class="amap-nearby-bar" role="group" aria-label="周边分类">
                ${NEARBY_CATEGORIES.map(c => `<button type="button" class="amap-nearby-chip ${mapState.activeNearbyCat === c.query ? 'is-active' : ''}" data-amap-nearby="${esc(c.query)}" data-amap-label="${esc(c.label)}">${mapBadge(c.icon, c.tone, 12)}<span>${esc(c.label)}</span></button>`).join('')}
                <button type="button" class="amap-nearby-chip clear" data-amap-nearby="" data-amap-label="">${mapSvg('close', 12)}<span>清除</span></button>
              </div>
            </div>
            <div class="amap-mobile-tools" role="group" aria-label="地图工具">
              <button type="button" class="amap-tool-btn ${mapState.satelliteOn ? 'is-active' : ''}" data-amap-tool="satellite" title="卫星影像">${mapBadge('satellite', 'sky', 15)}<small>卫星</small></button>
              <button type="button" class="amap-tool-btn ${mapState.trafficOn ? 'is-active' : ''}" data-amap-tool="traffic" title="实时路况">${mapBadge('traffic', 'yellow', 15)}<small>路况</small></button>
              <button type="button" class="amap-tool-btn ${mapState.view3D ? 'is-active' : ''}" data-amap-tool="3d" title="3D 视角">${mapBadge('cube', 'lavender', 15)}<small>3D</small></button>
              <button type="button" class="amap-tool-btn ${mapState.rulerOn ? 'is-active' : ''}" data-amap-tool="ruler" title="测距">${mapBadge('ruler', 'mint', 15)}<small>测距</small></button>
              <button type="button" class="amap-tool-btn" data-action="map-locate-me" title="回到当前位置">${mapBadge('crosshair', 'pink', 15)}<small>定位</small></button>
            </div>
            <div id="amap-stage" class="baidu-map-stage ${mapState.pickOriginMode ? 'is-picking-origin' : ''}"></div>
            <div id="amap-nav-drawer" class="amap-nav-drawer" hidden></div>
            <div id="map-fallback-overlay" class="map-fallback-overlay" ${configured && !mapState.errorText ? 'hidden' : ''}>
              <div class="map-fallback-badge">${mapBadge('map', 'pink', 26)}</div>
              <h3>${configured ? '地图暂时不可用' : '未配置高德地图 Key'}</h3>
              <p>${esc(mapState.errorText || '请在 .env 中配置 AMAP_KEY 与 AMAP_SECURITY_JS_CODE 后重启服务。')}</p>
            </div>
          </div>
        </section>
      </div>`;
  }

  function focusStop(taskId) {
    mapState.selectedTaskId = taskId;
    const stops = activeStops();
    const idx = stops.findIndex(s => s.task_id === taskId);
    refreshMarkerIcons();
    if (idx >= 0) openStopInfoWindow(stops[idx], idx + 1);
    updateSidebarDom();
  }

  function fitAll() {
    if (!mapInstance) return;
    const overlays = [...markerMap.values(), ...routeOverlays];
    if (userLocationMarker) overlays.push(userLocationMarker);
    if (overlays.length === 1) {
      mapInstance.setZoomAndCenter(16, overlays[0].getPosition());
    } else if (overlays.length > 1) {
      mapInstance.setFitView(overlays, false, [56, 56, 56, 56]);
    }
  }

  function setMode(mode) {
    if (!MODE_META[mode]) return;
    mapState.mode = mode;
    localStorage.setItem(MODE_STORAGE_KEY, mode);
  }

  function setCityScope(scope, anchor = null) {
    mapState.cityScope = scope.trim();
    localStorage.setItem(SCOPE_STORAGE_KEY, mapState.cityScope);
    if (anchor) saveCampusAnchor(anchor);
    else if (!mapState.cityScope || mapState.campusAnchor?.name !== mapState.cityScope) saveCampusAnchor(null);
    mapState.resolved.clear();
  }

  function installAutocomplete() {
    if (window.__lifepilotMapAcInstalled) return;
    window.__lifepilotMapAcInstalled = true;

    const dropdown = document.createElement('div');
    dropdown.className = 'map-poi-dropdown';
    dropdown.setAttribute('role', 'listbox');
    dropdown.hidden = true;
    document.body.appendChild(dropdown);

    let activeInput = null;
    let debounceTimer = null;
    let searchSeq = 0;
    let currentItems = [];
    let activePoiIdx = -1;
    const poiSearchCache = new Map(); // key -> { ts, items }

    const syncActivePoiHighlight = () => {
      dropdown.querySelectorAll('[data-poi-idx]').forEach(el => {
        const isAct = Number(el.dataset.poiIdx) === activePoiIdx;
        el.classList.toggle('is-active', isAct);
        if (isAct) el.scrollIntoView({ block: 'nearest' });
      });
    };

    const isEligible = el => Boolean(
      el &&
      el.tagName === 'INPUT' &&
      !el.disabled &&
      !el.readOnly &&
      (el.id === 'map-city-scope' || el.id === 'map-stop-refine' || el.id === 'map-origin-search' || el.id === 'map-canvas-search' || el.name === 'location')
    );

    function mountDropdownNear(input) {
      const dialog = input.closest('dialog[open]');
      const targetParent = dialog || document.body;
      if (dropdown.parentElement !== targetParent) targetParent.appendChild(dropdown);
      const rect = input.getBoundingClientRect();
      dropdown.style.left = `${Math.max(8, rect.left)}px`;
      dropdown.style.top = `${Math.min(window.innerHeight - 60, rect.bottom + 4)}px`;
      dropdown.style.width = `${Math.max(240, Math.min(440, rect.width))}px`;
    }

    function hideDropdown() {
      dropdown.hidden = true;
      currentItems = [];
      activeInput = null;
    }

    async function cachePoi(name, poi) {
      const address = poi.address ? `${poi.name}（${poi.address}）` : poi.name;
      const scope = (mapState.cityScope || '').trim();
      const queries = [name];
      if (scope && !name.includes(scope)) queries.push(`${scope} ${name}`);
      await Promise.all(queries.map(q => api('/map/geocode-cache', 'PUT', {
        query: q,
        lng: poi.lng,
        lat: poi.lat,
        address
      }).catch(() => {})));
    }

    async function selectItem(poi) {
      const input = activeInput;
      hideDropdown();
      if (!input || !poi) return;

      let resolvedPoi = poi;
      if (!Number.isFinite(resolvedPoi.lng) || !Number.isFinite(resolvedPoi.lat)) {
        try {
          const cfg = await ensureConfig();
          const AMap = cfg?.configured ? await loadAMapSdk(cfg.key, cfg.security_js_code) : null;
          if (AMap) {
            const hit = await geocodeWithAMap(AMap, `${resolvedPoi.city || ''} ${resolvedPoi.name}`.trim());
            if (hit) resolvedPoi = { ...resolvedPoi, lng: hit.lng, lat: hit.lat, address: hit.address || resolvedPoi.address };
          }
        } catch {}
      }

      if (input.id === 'map-canvas-search') {
        if (!Number.isFinite(resolvedPoi.lng) || !Number.isFinite(resolvedPoi.lat)) return;
        input.value = resolvedPoi.name;
        await cachePoi(resolvedPoi.name, resolvedPoi);
        if (mapInstance && window.AMap) {
          const AMap = window.AMap;
          if (searchPinMarker) {
            try { mapInstance.remove(searchPinMarker); } catch {}
          }
          const pos = [resolvedPoi.lng, resolvedPoi.lat];
          searchPinMarker = new AMap.Marker({
            position: pos,
            content: `<div class="amap-search-pin">${mapSvg('pin', 14)}</div>`,
            offset: new AMap.Pixel(-15, -36),
            zIndex: 150
          });
          mapInstance.add(searchPinMarker);
          mapInstance.setZoomAndCenter(16, pos);
          openPoiActionInfoWindow(resolvedPoi);
        }
        return;
      }

      if (input.id === 'map-origin-search') {
        if (!Number.isFinite(resolvedPoi.lng) || !Number.isFinite(resolvedPoi.lat)) return;
        input.value = resolvedPoi.name;
        saveUserLocation({
          lng: resolvedPoi.lng,
          lat: resolvedPoi.lat,
          city: resolvedPoi.city || mapState.userLocation?.city || '',
          label: resolvedPoi.name,
          source: 'manual'
        });
        mapState.pickOriginMode = false;
        if (setNotice) setNotice(`起点已改为：${resolvedPoi.name}`);
        await mountAndPlot();
        return;
      }

      if (input.id === 'map-city-scope') {
        input.value = resolvedPoi.name;
        setCityScope(resolvedPoi.name, { name: resolvedPoi.name, lng: resolvedPoi.lng, lat: resolvedPoi.lat, city: resolvedPoi.city || '' });
        await loadDay(state.mapDay);
        if (render) render();
        if (setNotice) setNotice(`范围已切换为：${resolvedPoi.name}`);
        return;
      }

      if (input.id === 'map-stop-refine') {
        const tid = input.dataset.taskId;
        input.value = resolvedPoi.name;
        if (Number.isFinite(resolvedPoi.lng) && Number.isFinite(resolvedPoi.lat)) {
          await cachePoi(resolvedPoi.name, resolvedPoi);
        }
        if (tid) {
          try {
            const updated = await api(`/tasks/${tid}`, 'PATCH', { location: resolvedPoi.name });
            if (updateTask) updateTask(updated);
            if (Number.isFinite(resolvedPoi.lng) && Number.isFinite(resolvedPoi.lat)) {
              mapState.resolved.set(tid, {
                lng: resolvedPoi.lng,
                lat: resolvedPoi.lat,
                address: resolvedPoi.address ? `${resolvedPoi.name}（${resolvedPoi.address}）` : resolvedPoi.name,
                query: resolvedPoi.name
              });
            }
            await loadDay(state.mapDay, { focusTaskId: tid });
            if (render) render();
            if (setNotice) setNotice(`地点已改为：${resolvedPoi.name}`);
          } catch (err) {
            if (setNotice) setNotice(err.message || '更新任务地点失败');
          }
        }
        return;
      }

      // Generic task location input (#quick-location, #task-location, candidate location)
      input.value = resolvedPoi.name;
      input.dispatchEvent(new Event('input', { bubbles: true }));
      input.dispatchEvent(new Event('change', { bubbles: true }));
      if (Number.isFinite(resolvedPoi.lng) && Number.isFinite(resolvedPoi.lat)) {
        cachePoi(resolvedPoi.name, resolvedPoi);
      }
    }

    async function triggerSearch(input) {
      if (!state.connected) return hideDropdown();
      const keyword = (input.value || '').trim();
      const hasCjk = /[\u4e00-\u9fff]/.test(keyword);
      if (!keyword || (!hasCjk && keyword.length < 2)) return hideDropdown();
      activeInput = input;
      const seq = ++searchSeq;
      mountDropdownNear(input);
      dropdown.innerHTML = '<div class="map-poi-status">正在找地点…</div>';
      dropdown.hidden = false;

      try {
        const cfg = await ensureConfig();
        if (!cfg?.configured) return hideDropdown();
        const AMap = await loadAMapSdk(cfg.key, cfg.security_js_code);
        if (seq !== searchSeq || activeInput !== input) return;
        const isScope = input.id === 'map-city-scope';
        if (!isScope && !mapState.userLocation && !mapState.autoLocateAttempted) {
          await locateMe({ silent: true, panTo: false });
          if (seq !== searchSeq || activeInput !== input) return;
        }
        if (!isScope && mapState.userLocation && !mapState.userLocation.city) {
          const rev = await reverseGeocodeCity(AMap, mapState.userLocation.lng, mapState.userLocation.lat);
          if (rev?.city) {
            mapState.userLocation.city = rev.city;
            saveUserLocation(mapState.userLocation);
          }
        }
        if (!isScope && mapState.cityScope && (!mapState.campusAnchor || mapState.campusAnchor.name !== mapState.cityScope)) {
          await resolveAnchorForScope(AMap, mapState.cityScope);
        }
        const { center: activeCenter } = isScope ? { center: null } : getEffectiveCenter();
        const cacheKey = `${isScope ? 'S' : 'P'}|${keyword.toLowerCase()}|${mapState.searchSort}|${activeCenter ? `${activeCenter.lng.toFixed(2)},${activeCenter.lat.toFixed(2)}` : 'none'}`;
        const cachedEntry = poiSearchCache.get(cacheKey);
        let items;
        if (cachedEntry && Date.now() - cachedEntry.ts < 120000) {
          items = cachedEntry.items;
        } else {
          items = await searchPoisWithAMap(AMap, keyword, { isScope, pageSize: 16 });
          if (items.length) {
            if (poiSearchCache.size > 80) poiSearchCache.clear();
            poiSearchCache.set(cacheKey, { ts: Date.now(), items });
          }
        }
        if (seq !== searchSeq || activeInput !== input) return;
        currentItems = items;
        activePoiIdx = items.length ? 0 : -1;
        if (!items.length) {
          dropdown.innerHTML = `<div class="map-poi-status">没找到「${esc(keyword)}」${!isScope && !mapState.userLocation && !mapState.cityScope ? '，先在左侧设个学校或城市试试' : ''}</div>`;
          return;
        }
        const refText = !isScope && activeCenter
          ? `${activeCenter.city ? `${activeCenter.city} · ` : ''}${activeCenter.name || activeCenter.label || '当前视野'}（${items.length}）`
          : `共 ${items.length} 个地点`;
        const sortBtns = !isScope && activeCenter
          ? `<span class="map-poi-sorts"><button type="button" class="map-poi-sort-btn ${mapState.searchSort === 'smart' ? 'is-active' : ''}" data-poi-sort="smart">综合</button><button type="button" class="map-poi-sort-btn ${mapState.searchSort === 'distance' ? 'is-active' : ''}" data-poi-sort="distance">最近</button></span>`
          : (!isScope && !mapState.userLocation ? '<button type="button" class="map-poi-loc-btn" data-poi-locate="1">获取定位</button>' : '');
        const headHtml = `<div class="map-poi-head"><span>${esc(refText)}</span>${sortBtns}</div>`;
        dropdown.innerHTML = headHtml + items.map((item, idx) => {
          const distPill = Number.isFinite(item.distanceM) && item.distanceM < 500000
            ? `<span class="map-poi-dist">${esc(formatDistance(item.distanceM))}</span>`
            : '';
          const catPill = item.category ? `<span class="map-poi-cat">${esc(item.category)}</span>` : '';
          return `<button type="button" class="map-poi-item" role="option" data-poi-idx="${idx}">
            <div class="map-poi-item-top">
              <strong>${esc(item.name)}</strong>
              <span class="map-poi-badges">${catPill}${distPill}</span>
            </div>
            <small>${esc(item.address)}</small>
          </button>`;
        }).join('');
      } catch {
        if (seq === searchSeq) hideDropdown();
      }
    }

    document.addEventListener('input', event => {
      if (!isEligible(event.target)) return;
      clearTimeout(debounceTimer);
      const target = event.target;
      debounceTimer = setTimeout(() => triggerSearch(target), 260);
    });

    dropdown.addEventListener('mousedown', async event => {
      const sortBtn = event.target.closest('[data-poi-sort]');
      if (sortBtn) {
        event.preventDefault();
        mapState.searchSort = sortBtn.dataset.poiSort || 'smart';
        const inp = activeInput;
        if (inp) triggerSearch(inp);
        return;
      }
      const locBtn = event.target.closest('[data-poi-locate]');
      if (locBtn) {
        event.preventDefault();
        const inp = activeInput;
        await locateMe({ silent: false, panTo: false });
        if (inp) triggerSearch(inp);
        return;
      }
      const btn = event.target.closest('[data-poi-idx]');
      if (!btn) return;
      event.preventDefault();
      const item = currentItems[Number(btn.dataset.poiIdx)];
      if (item) selectItem(item);
    });

    document.addEventListener('click', async event => {
      const toolBtn = event.target.closest('[data-amap-tool]');
      if (toolBtn) {
        const t = toolBtn.dataset.amapTool;
        if (t === 'satellite') { mapState.satelliteOn = !mapState.satelliteOn; applyMapLayers(); }
        else if (t === 'traffic') { mapState.trafficOn = !mapState.trafficOn; applyMapLayers(); }
        else if (t === '3d') { mapState.view3D = !mapState.view3D; applyMapLayers(); }
        else if (t === 'ruler') { toggleRuler(); }
        return;
      }
      const nearbyBtn = event.target.closest('[data-amap-nearby]');
      if (nearbyBtn) {
        await searchNearbyCategory(nearbyBtn.dataset.amapNearby || '', nearbyBtn.dataset.amapLabel || '');
        return;
      }
      if (event.target.closest('[data-weather-replan]')) {
        const prompt = mapState.weatherInfo?.impact?.disruption_prompt;
        if (prompt && window.__lifepilotOpenDisruption) {
          window.__lifepilotOpenDisruption(prompt);
        } else if (setNotice && mapState.weatherInfo?.impact?.advice) {
          setNotice(mapState.weatherInfo.impact.advice);
        }
        return;
      }
      if (event.target.closest('[data-amap-nav-close]')) {
        clearNavigation();
        return;
      }
      const goBtn = event.target.closest('[data-search-pin-go]');
      if (goBtn && window.__lifepilotLastSearchPoi) {
        await navigateToPoi(window.__lifepilotLastSearchPoi);
        return;
      }
      const pinBtn = event.target.closest('[data-search-pin-origin]');
      if (!pinBtn || !window.__lifepilotLastSearchPoi) return;
      const poi = window.__lifepilotLastSearchPoi;
      saveUserLocation({
        lng: poi.lng,
        lat: poi.lat,
        city: poi.city || '',
        label: poi.name,
        source: 'manual'
      });
      if (setNotice) setNotice(`已把「${poi.name}」设为起点。`);
      await mountAndPlot();
    });

    document.addEventListener('keydown', event => {
      if (dropdown.hidden) return;
      if (event.key === 'Escape') {
        hideDropdown();
      } else if (event.key === 'ArrowDown' && currentItems.length) {
        event.preventDefault();
        activePoiIdx = (activePoiIdx + 1) % currentItems.length;
        syncActivePoiHighlight();
      } else if (event.key === 'ArrowUp' && currentItems.length) {
        event.preventDefault();
        activePoiIdx = (activePoiIdx - 1 + currentItems.length) % currentItems.length;
        syncActivePoiHighlight();
      } else if (event.key === 'Enter' && activePoiIdx >= 0 && currentItems[activePoiIdx]) {
        event.preventDefault();
        selectItem(currentItems[activePoiIdx]);
      }
    });

    document.addEventListener('pointerdown', event => {
      if (dropdown.hidden) return;
      if (event.target === activeInput || dropdown.contains(event.target)) return;
      hideDropdown();
    });

    window.addEventListener('scroll', () => {
      if (!dropdown.hidden && activeInput) mountDropdownNear(activeInput);
    }, true);
  }

  function setIncludeBacklog(flag) {
    mapState.includeBacklog = Boolean(flag);
  }

  function openSelectedTask() {
    if (mapState.selectedTaskId) openTask(mapState.selectedTaskId);
  }

  function resetInstance() {
    if (rangingTool && typeof rangingTool.turnOff === 'function') {
      try { rangingTool.turnOff(); } catch {}
    }
    if (mapInstance && typeof mapInstance.destroy === 'function') {
      try { mapInstance.destroy(); } catch {}
    }
    mapInstance = null;
    mapContainerEl = null;
    infoWindow = null;
    userLocationMarker = null;
    userAccuracyCircle = null;
    searchPinMarker = null;
    nearbyMarkers = [];
    navPolyline = null;
    satelliteLayer = null;
    roadNetLayer = null;
    trafficLayer = null;
    rangingTool = null;
    mapState.rulerOn = false;
    markerMap.clear();
    routeOverlays = [];
  }

  return {
    mapState,
    loadDay,
    mountAndPlot,
    renderPage,
    focusStop,
    fitAll,
    setMode,
    setCityScope,
    setIncludeBacklog,
    openSelectedTask,
    locateMe,
    togglePickOrigin,
    toggleStopCheck,
    selectAllStops,
    optimizeRoute,
    applyRoutePlan,
    resetOptimizedOrder,
    resetInstance,
    installAutocomplete
  };
}
