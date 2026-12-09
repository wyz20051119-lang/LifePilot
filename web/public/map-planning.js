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
  walking: { label: '步行', color: '#496481' },
  riding: { label: '骑行', color: '#0f766e' },
  transit: { label: '公交地铁', color: '#4f46e5' },
  driving: { label: '驾车', color: '#c2410c' }
};

let sdkPromise = null;
let loadedKey = null;

const AMAP_PLUGINS = [
  'AMap.AutoComplete',
  'AMap.PlaceSearch',
  'AMap.Geocoder',
  'AMap.Geolocation',
  'AMap.Walking',
  'AMap.Riding',
  'AMap.Transfer',
  'AMap.Driving',
  'AMap.Scale',
  'AMap.ToolBar'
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
      finish(false, new Error('高德地图 SDK 加载超时，请检查网络连接或 Key 配置。'));
    }, 15000);
    const script = document.createElement('script');
    script.src = `https://webapi.amap.com/maps?v=2.0&key=${encodeURIComponent(key)}`;
    script.async = true;
    script.onload = () => {
      if (!window.AMap) {
        finish(false, new Error('高德地图脚本已加载但未初始化 AMap 对象，请检查 Key 是否为 Web 端 (JS API)。'));
        return;
      }
      if (typeof window.AMap.plugin === 'function') {
        window.AMap.plugin(AMAP_PLUGINS, () => finish(true, window.AMap));
      } else {
        finish(true, window.AMap);
      }
    };
    script.onerror = () => {
      const hint = lastCspViolation
        ? `浏览器安全策略拦截（${lastCspViolation}），请按 Ctrl+F5 强刷页面。`
        : '无法加载高德地图脚本（https://webapi.amap.com），请检查本机网络/代理，或尝试在系统浏览器（Chrome/Edge）打开 http://127.0.0.1:8000/?page=map。';
      finish(false, new Error(hint));
    };
    document.head.appendChild(script);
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
    const loc = mapState.userLocation;
    if (!loc || !Number.isFinite(loc.lng) || !Number.isFinite(loc.lat)) return null;
    userLocationMarker = new AMap.Marker({
      position: [loc.lng, loc.lat],
      content: `<div class="amap-user-dot" title="${esc(loc.label || '当前位置')}"><span class="amap-user-pulse"></span><span class="amap-user-core"></span></div>`,
      offset: new AMap.Pixel(-12, -12),
      zIndex: 140
    });
    userLocationMarker.on('click', () => {
      if (!infoWindow) infoWindow = new AMap.InfoWindow({ offset: new AMap.Pixel(0, -18) });
      infoWindow.setContent(`<div style="min-width:180px;line-height:1.5;font-family:system-ui,sans-serif;color:#101216;padding:4px 2px;">
        <div style="font-weight:700;font-size:13px;color:#1d4ed8;">📍 ${esc(loc.label || '当前位置')}</div>
        <div style="font-size:11.5px;color:#525c6b;">${loc.source === 'manual' ? '已手动校准为路线起点' : '自动定位（多任务路线起点）'}</div>
        <div style="font-size:11px;color:#737e8f;">${loc.lng.toFixed(5)}, ${loc.lat.toFixed(5)}</div>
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
        navigator.geolocation.getCurrentPosition(
          pos => resolve({
            lng: pos.coords.longitude,
            lat: pos.coords.latitude,
            city: '',
            district: '',
            label: '当前位置（GPS）',
            accuracy: pos.coords.accuracy || null,
            source: 'auto'
          }),
          () => resolve(null),
          { enableHighAccuracy: true, timeout: 6000, maximumAge: 60000 }
        );
      });

      let hit = await tryAMapGeo();
      if (!hit) hit = await tryBrowserGeo();
      if (hit) {
        if (!hit.city && AMap) {
          const rev = await reverseGeocodeCity(AMap, hit.lng, hit.lat);
          if (rev) {
            hit.city = rev.city || '';
            hit.district = rev.district || '';
            if (rev.formatted && hit.label === '当前位置（GPS）') {
              hit.label = `当前位置（${rev.formatted.slice(0, 24)}）`;
            }
          }
        }
        saveUserLocation(hit);
        if (AMap && mapInstance) {
          renderUserLocationMarker(AMap);
          if (panTo) mapInstance.setZoomAndCenter(15, [hit.lng, hit.lat]);
        }
        if (!silent && setNotice) setNotice(`已获取${hit.label}`);
        return hit;
      }
      if (!silent && setNotice) {
        setNotice('浏览器未获取到定位权限，可点击「📌 地图点选起点」或搜索校内建筑手动校准当前位置。');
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
      setNotice('请在地图上任意点击一个位置，即可将其设为您的当前位置 / 路线起点。');
    }
    const btn = document.querySelector('[data-action="map-pick-origin"]');
    if (btn) {
      btn.classList.toggle('is-active', mapState.pickOriginMode);
      btn.textContent = mapState.pickOriginMode ? '取消点选起点' : '📌 地图点选起点';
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
      if (setNotice) setNotice('请至少勾选 2 个已成功定位的任务后再进行自动最优路线规划。');
      return;
    }
    mapState.optimizing = true;
    mapState.statusText = `正在计算 ${ready.length} 个任务的最高效率路线…`;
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
      if (setNotice) setNotice(res.summary || '已完成多任务最优路线规划！');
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
      if (setNotice) setNotice(`已将最优顺路顺序（${res.count} 项任务）一键同步到今日计划！`);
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
    if (mapState.campusAnchor && mapState.campusAnchor.name === scope) {
      return Promise.resolve(mapState.campusAnchor);
    }
    return new Promise(resolve => {
      const timer = setTimeout(() => resolve(null), 5000);
      try {
        const ps = new AMap.PlaceSearch({ city: '全国', pageSize: 1 });
        ps.search(scope, (status, result) => {
          clearTimeout(timer);
          const poi = result?.poiList?.pois?.[0];
          if (status === 'complete' && poi?.location) {
            const anchor = {
              name: scope,
              lng: poi.location.lng,
              lat: poi.location.lat,
              city: poi.cityname || poi.adname || ''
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

  function searchPoisWithAMap(AMap, keyword, { isScope = false, pageSize = 10 } = {}) {
    const text = (keyword || '').trim();
    if (!text) return Promise.resolve([]);
    const scope = (mapState.cityScope || '').trim();
    const userLoc = !isScope ? mapState.userLocation : null;
    const anchor = !isScope ? mapState.campusAnchor : null;
    const nearbyCenter = userLoc || anchor;
    const activeCity = userLoc?.city || anchor?.city || mapState.config?.default_city || scope || '全国';

    const mapPois = pois => (pois || [])
      .map(p => {
        const pt = extractLngLat(p?.location);
        if (!p || !pt) return null;
        return {
          name: p.name || text,
          address: [p.cityname, p.adname, p.address].filter(Boolean).join(' · ') || p.name || '',
          city: p.cityname || p.adname || '',
          lng: pt.lng,
          lat: pt.lat
        };
      })
      .filter(Boolean);

    const runPlaceSearch = (q, city) => new Promise(resolve => {
      const timer = setTimeout(() => resolve([]), 5000);
      try {
        const ps = new AMap.PlaceSearch({ city: city || '全国', citylimit: false, pageSize: Math.max(pageSize, 12) });
        ps.search(q, (status, result) => {
          clearTimeout(timer);
          resolve(status === 'complete' ? mapPois(result?.poiList?.pois) : []);
        });
      } catch {
        clearTimeout(timer);
        resolve([]);
      }
    });

    const runNearby = (q, center, radius = 3500) => new Promise(resolve => {
      const timer = setTimeout(() => resolve([]), 5000);
      try {
        const ps = new AMap.PlaceSearch({ pageSize: Math.max(pageSize, 12) });
        ps.searchNearBy(q, center, radius, (status, result) => {
          clearTimeout(timer);
          resolve(status === 'complete' ? mapPois(result?.poiList?.pois) : []);
        });
      } catch {
        clearTimeout(timer);
        resolve([]);
      }
    });

    const runAutoComplete = (q, city) => new Promise(resolve => {
      if (!AMap.AutoComplete) return resolve([]);
      const timer = setTimeout(() => resolve([]), 4500);
      try {
        const ac = new AMap.AutoComplete({ city: city || '全国', citylimit: false });
        ac.search(q, (status, result) => {
          clearTimeout(timer);
          if (status !== 'complete') return resolve([]);
          const tips = (result?.tips || [])
            .filter(t => t && t.name)
            .slice(0, Math.max(pageSize, 12))
            .map(t => {
              const pt = extractLngLat(t.location);
              return {
                name: t.name || q,
                address: [t.district, t.address].filter(Boolean).join(' · ') || t.name || '',
                city: t.district || '',
                lng: pt ? pt.lng : null,
                lat: pt ? pt.lat : null
              };
            });
          resolve(tips);
        });
      } catch {
        clearTimeout(timer);
        resolve([]);
      }
    });

    const dedupe = list => {
      const seen = new Set();
      const out = [];
      for (const item of list) {
        const coordKey = Number.isFinite(item.lng) && Number.isFinite(item.lat)
          ? `${item.lng.toFixed(4)},${item.lat.toFixed(4)}`
          : item.address;
        const k = `${item.name}|${coordKey}`;
        if (seen.has(k)) continue;
        seen.add(k);
        out.push(item);
        if (out.length >= pageSize) break;
      }
      return out;
    };

    if (isScope) {
      return Promise.all([runPlaceSearch(text, '全国'), runAutoComplete(text, '全国')])
        .then(([a, b]) => dedupe([...a, ...b].filter(x => Number.isFinite(x.lng) && Number.isFinite(x.lat))));
    }

    const combinedQuery = scope && !text.includes(scope) ? `${scope} ${text}` : text;
    const tasks = [];
    if (nearbyCenter) {
      tasks.push(runNearby(text, [nearbyCenter.lng, nearbyCenter.lat], 3500));
      tasks.push(runAutoComplete(text, activeCity));
      if (combinedQuery !== text) {
        tasks.push(runAutoComplete(combinedQuery, activeCity));
      }
      if (anchor && userLoc && (Math.abs(anchor.lng - userLoc.lng) > 0.005 || Math.abs(anchor.lat - userLoc.lat) > 0.005)) {
        tasks.push(runNearby(text, [anchor.lng, anchor.lat], 3500));
      }
      tasks.push(runPlaceSearch(combinedQuery, activeCity));
    } else {
      tasks.push(runAutoComplete(combinedQuery, activeCity));
      tasks.push(runPlaceSearch(combinedQuery, activeCity));
    }
    return Promise.all(tasks).then(groups => {
      const merged = groups.flat();
      if (nearbyCenter) {
        const cLng = Number(nearbyCenter.lng);
        const cLat = Number(nearbyCenter.lat);
        merged.forEach(item => {
          if (Number.isFinite(item.lng) && Number.isFinite(item.lat) && Number.isFinite(cLng) && Number.isFinite(cLat)) {
            item.distanceM = haversineMeters(cLng, cLat, item.lng, item.lat);
            item.nearUser = Boolean(userLoc);
          } else {
            item.distanceM = 1e9;
            item.nearUser = false;
          }
        });
        merged.sort((a, b) => (a.distanceM ?? 1e9) - (b.distanceM ?? 1e9));
      }
      return dedupe(merged);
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
            const path = (route.rides || []).flatMap(seg => seg.path || []);
            done({
              distance: Number(route.distance) || straight,
              duration: Number(route.time) || Math.round(straight / 3.8),
              path: path.length >= 2 ? path : [origin, dest],
              sameZone: false,
              fallback: path.length < 2
            });
          });
        } else if (mode === 'transit' && AMap.Transfer) {
          const scope = (mapState.cityScope || mapState.config?.default_city || '北京').trim();
          const transfer = new AMap.Transfer({ city: scope, hideMarkers: true });
          transfer.search(origin, dest, (status, result) => {
            clearTimeout(timer);
            const plan = result?.plans?.[0];
            if (status !== 'complete' || !plan) return fallbackEstimate();
            const path = (plan.segments || []).flatMap(seg => seg.transit?.path || seg.walking?.path || []);
            done({
              distance: Number(plan.distance) || straight,
              duration: Number(plan.time) || Math.round(straight / 5.5),
              path: path.length >= 2 ? path : [origin, dest],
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
            const path = (route.steps || []).flatMap(step => step.path || []);
            done({
              distance: Number(route.distance) || straight,
              duration: Number(route.time) || Math.round(straight / 9.0),
              path: path.length >= 2 ? path : [origin, dest],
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
            const path = (route.steps || []).flatMap(step => step.path || []);
            done({
              distance: Number(route.distance) || straight,
              duration: Number(route.time) || Math.round(straight / 1.25),
              path: path.length >= 2 ? path : [origin, dest],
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

  function openStopInfoWindow(stop, index) {
    if (!mapInstance || !window.AMap) return;
    const coord = mapState.resolved.get(stop.task_id);
    if (!coord || coord.error) return;
    const AMap = window.AMap;
    const html = `<div style="min-width:210px;line-height:1.5;font-family:system-ui,sans-serif;color:#101216;padding:4px 2px;">
      <div style="font-weight:700;font-size:14px;margin-bottom:4px;">${index}. ${esc(stop.title)}</div>
      <div style="font-size:12px;color:#496481;margin-bottom:2px;">${esc(formatTimeRange(stop))}${stop.duration_minutes ? ` · ${stop.duration_minutes} 分钟` : ''}</div>
      <div style="font-size:12px;color:#525c6b;">地点：${esc(stop.location || '未填写')}</div>
      ${coord.address && coord.address !== stop.location ? `<div style="font-size:11px;color:#737e8f;">定位：${esc(coord.address)}</div>` : ''}
      ${stop.venue_hours ? `<div style="font-size:11px;color:#0f766e;">开放时段：${esc(stop.venue_hours)}</div>` : ''}
    </div>`;
    if (!infoWindow) {
      infoWindow = new AMap.InfoWindow({ offset: new AMap.Pixel(0, -34) });
    }
    infoWindow.setContent(html);
    const pos = [coord.lng, coord.lat];
    mapInstance.panTo(pos);
    infoWindow.open(mapInstance, pos);
  }

  function refineBoxMarkup() {
    const selected = activeStops().find(s => s.task_id === mapState.selectedTaskId);
    if (!selected) return '';
    return `<div class="map-refine-box">
      <label for="map-stop-refine">精准校准「${esc(selected.title)}」的地点（输入关键词选择精确位置）</label>
      <div class="map-refine-row">
        <input type="text" id="map-stop-refine" class="field-input" data-task-id="${esc(selected.task_id)}" value="${esc(selected.location || '')}" placeholder="输入楼栋/地点名（如：16号楼、图书馆）" autocomplete="off">
      </div>
    </div>`;
  }

  function originBoxMarkup() {
    const loc = mapState.userLocation;
    return `<div class="map-origin-box">
      <div class="map-origin-head">
        <span class="map-origin-title"><span class="map-origin-dot-sm"></span>${loc ? esc(loc.label || '当前位置') : '当前位置未定位'}</span>
        <div class="map-origin-btns">
          <button type="button" class="button secondary map-mini-btn" data-action="map-locate-me" ${mapState.locating ? 'disabled' : ''}>${mapState.locating ? '定位中…' : '📍 定位'}</button>
          <button type="button" class="button secondary map-mini-btn ${mapState.pickOriginMode ? 'is-active' : ''}" data-action="map-pick-origin">${mapState.pickOriginMode ? '取消点选' : '📌 点图设起点'}</button>
        </div>
      </div>
      <input type="text" id="map-origin-search" class="field-input map-origin-input" placeholder="输入当前所在楼栋/地点校准起点（如：16号楼）" autocomplete="off">
    </div>`;
  }

  function optimizerBoxMarkup() {
    const stops = activeStops();
    const checkedCount = stops.filter(s => isStopChecked(s.task_id)).length;
    const opt = mapState.optimizedResult;
    return `<div class="map-opt-bar">
      <div class="map-opt-actions">
        <button type="button" class="button map-opt-btn" data-action="map-optimize-route" ${mapState.optimizing || checkedCount < 2 ? 'disabled' : ''}>${mapState.optimizing ? '正在计算最优路线…' : `⚡ 自动规划最优路线 (${checkedCount} 项)`}</button>
        <button type="button" class="button secondary map-mini-btn" data-action="map-select-all">全选</button>
      </div>
      ${opt ? `<div class="map-opt-result">
        <p>${esc(opt.summary)}</p>
        <div class="map-opt-result-btns">
          <button type="button" class="button map-mini-btn" data-action="map-apply-plan" ${mapState.applyingPlan ? 'disabled' : ''}>${mapState.applyingPlan ? '同步中…' : '✓ 一键同步到今日计划'}</button>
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
        overlay.innerHTML = `<h3>高德地图加载受阻</h3><p>${esc(err.message)}</p>`;
      }
      return;
    }
    if (seq !== renderSeq) return;

    const overlay = document.querySelector('#map-fallback-overlay');
    if (overlay) overlay.hidden = true;

    if (!mapInstance || mapContainerEl !== container) {
      mapContainerEl = container;
      mapInstance = new AMap.Map(container, {
        zoom: 13,
        viewMode: '2D',
        resizeEnable: true
      });
      if (AMap.Scale) mapInstance.addControl(new AMap.Scale());
      if (AMap.ToolBar) mapInstance.addControl(new AMap.ToolBar({ position: 'RT' }));
      const initCity = (mapState.cityScope || mapState.config.default_city || '').trim();
      if (initCity) mapInstance.setCity(initCity);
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
        if (setNotice) setNotice('已将地图点击位置设为当前起点！');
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
        mapState.resolved.set(stop.task_id, { error: '未能在高德地图找到该地点，请在左侧补充城市或学校名' });
      }
    }

    if (seq !== renderSeq) return;

    resolvedStops.forEach(({ stop, index, coord, checked }) => {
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
    });

    if (overlays.length === 1) {
      mapInstance.setZoomAndCenter(16, overlays[0].getPosition());
    } else if (overlays.length > 1) {
      mapInstance.setFitView(overlays, false, [56, 56, 56, 56]);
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
        if (seq !== renderSeq) return;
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
        if (seq !== renderSeq) return;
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
        }
      }
      if (overlays.length > 1) {
        mapInstance.setFitView(overlays, false, [56, 56, 56, 56]);
      }
    }

    mapState.statusText = resolvedStops.length
      ? `已定位 ${resolvedStops.length} / ${stops.length} 个点位 · ${MODE_META[mode]?.label || '步行'}路线（高德地图）`
      : '暂未能定位当前列表中的地点，请尝试填写「检索范围（城市/学校）」';
    updateSidebarDom();

    if (mapState.selectedTaskId) {
      const hit = resolvedStops.find(item => item.stop.task_id === mapState.selectedTaskId);
      if (hit) openStopInfoWindow(hit.stop, hit.index);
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
      return `<p class="plan-hint">这一天还没有带地点的排程或任务。你可以先为任务填写「地点」，或切换日期查看。</p>`;
    }
    const legByFrom = new Map(mapState.legs.map(leg => [leg.fromId, leg]));
    const originLeg = legByFrom.get('__origin__');
    const optByTask = new Map((mapState.optimizedResult?.stops || []).map(s => [s.task_id, s]));
    const fmtClock = iso => iso ? new Date(iso).toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit', hour12: false }) : '';

    return `${originLeg ? `<div class="map-leg-connector is-origin"><strong>📍 从当前位置出发</strong><span>${MODE_META[originLeg.mode]?.label || '步行'}</span><strong>${formatDistance(originLeg.distance)}</strong><span>· ${formatDuration(originLeg.duration)}${originLeg.fallback ? '（直线估算）' : ''}</span></div>` : ''}<ol class="map-stops-list">${stops.map((stop, idx) => {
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

    return `${heading('地图规划', '实时显示当前位置，结合截止时间与顺路距离自动规划多任务最高效率路线。')}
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
            ${Object.entries(MODE_META).map(([key, meta]) => `<button type="button" class="map-mode-btn ${mapState.mode === key ? 'is-active' : ''}" data-action="map-mode" data-mode="${key}" aria-pressed="${mapState.mode === key}">${meta.label}</button>`).join('')}
          </div>
          <div id="map-origin-host">${originBoxMarkup()}</div>
          <form id="map-scope-form" class="map-scope-bar" autocomplete="off">
            <input type="text" id="map-city-scope" class="field-input" value="${esc(mapState.cityScope)}" placeholder="输入学校/城市并点选（如：中国石油大学(华东)）" aria-label="检索城市或校园范围">
            <button type="submit" class="button secondary">锁定范围</button>
          </form>
          <div id="map-opt-host">${optimizerBoxMarkup()}</div>
          <div id="map-refine-host">${refineBoxMarkup()}</div>
          <div id="map-summary-host" class="map-summary-strip">${summaryMarkup()}</div>
          ${!hasPlannedForDay && extras.length ? '<p class="plan-hint">当日暂无已确认排程，已自动展示所有带地点的未完成任务以便预览路线。</p>' : ''}
          <div id="map-stops-host">${stopsListMarkup()}</div>
          ${hasPlannedForDay && extras.length ? `<label class="preference-row"><span>同时纳入其他带地点的待办（${extras.length} 项）</span><input type="checkbox" id="map-include-backlog" ${mapState.includeBacklog ? 'checked' : ''}></label>` : ''}
        </section>
        <section class="panel map-canvas-panel" aria-label="高德地图视图">
          <div class="map-canvas-toolbar">
            <span id="map-canvas-status" class="map-canvas-status">${esc(mapState.statusText)}</span>
            <div class="map-canvas-actions">
              <button type="button" class="button secondary" data-action="map-locate-me">📍 我的定位</button>
              <button type="button" class="button secondary" data-action="map-fit-all">适配全览</button>
              <button type="button" class="button secondary" data-action="map-open-selected-task">查看选中任务</button>
            </div>
          </div>
          <div class="map-stage-wrap">
            <div id="amap-stage" class="baidu-map-stage ${mapState.pickOriginMode ? 'is-picking-origin' : ''}"></div>
            <div id="map-fallback-overlay" class="map-fallback-overlay" ${configured && !mapState.errorText ? 'hidden' : ''}>
              <h3>${configured ? '地图暂时不可用' : '尚未配置高德地图 Key'}</h3>
              <p>${esc(mapState.errorText || '请在项目根目录 .env 文件中设置 AMAP_KEY 与 AMAP_SECURITY_JS_CODE 后重启后端服务，即可启用高德地图点位与路线规划。')}</p>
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

    const isEligible = el => Boolean(
      el &&
      el.tagName === 'INPUT' &&
      !el.disabled &&
      !el.readOnly &&
      (el.id === 'map-city-scope' || el.id === 'map-stop-refine' || el.id === 'map-origin-search' || el.name === 'location')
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
        if (setNotice) setNotice(`已校准当前起点：${resolvedPoi.name}`);
        await mountAndPlot();
        return;
      }

      if (input.id === 'map-city-scope') {
        input.value = resolvedPoi.name;
        setCityScope(resolvedPoi.name, { name: resolvedPoi.name, lng: resolvedPoi.lng, lat: resolvedPoi.lat, city: resolvedPoi.city || '' });
        await loadDay(state.mapDay);
        if (render) render();
        if (setNotice) setNotice(`已锁定检索范围：${resolvedPoi.name}`);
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
            if (setNotice) setNotice(`已更新精确地点：${resolvedPoi.name}`);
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
      dropdown.innerHTML = '<div class="map-poi-status">正在高德地图中搜索精确地点…</div>';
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
        const items = await searchPoisWithAMap(AMap, keyword, { isScope, pageSize: 10 });
        if (seq !== searchSeq || activeInput !== input) return;
        currentItems = items;
        if (!items.length) {
          dropdown.innerHTML = `<div class="map-poi-status">未找到「${esc(keyword)}」的精确结果${!isScope && !mapState.userLocation && !mapState.cityScope ? '，可先在地图规划页开启定位或设置学校/城市范围' : ''}</div>`;
          return;
        }
        dropdown.innerHTML = items.map((item, idx) => {
          const distLabel = Number.isFinite(item.distanceM) && item.distanceM < 500000
            ? ` · ${item.nearUser ? '距当前位置' : '距锚点'} ${formatDistance(item.distanceM)}`
            : '';
          return `<button type="button" class="map-poi-item" role="option" data-poi-idx="${idx}">
            <strong>${esc(item.name)}</strong>
            <small>${esc(item.address)}${esc(distLabel)}</small>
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

    dropdown.addEventListener('mousedown', event => {
      const btn = event.target.closest('[data-poi-idx]');
      if (!btn) return;
      event.preventDefault();
      const item = currentItems[Number(btn.dataset.poiIdx)];
      if (item) selectItem(item);
    });

    document.addEventListener('keydown', event => {
      if (event.key === 'Escape' && !dropdown.hidden) hideDropdown();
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
    if (mapInstance && typeof mapInstance.destroy === 'function') {
      try { mapInstance.destroy(); } catch {}
    }
    mapInstance = null;
    mapContainerEl = null;
    infoWindow = null;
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
