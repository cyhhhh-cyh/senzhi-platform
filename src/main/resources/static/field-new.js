// ============================================================
// 发布任务页地图选点（field-new.js）
// ------------------------------------------------------------
// 对应页面：/field/new（field-new.jsp），地图挂载点 #planMap。
// 功能（任务书 7(5) 发布任务 / 7(6) 地图选点）：
//   1) 选中作业区/分区时，在地图上画出对应边界，并定位到该区域；
//   2) 点击地图把「点位名称,纬度,经度,到达半径米」追加到计划点文本框；
//   3) 「清空选点」只清地图上的临时选点与追加行，不删用户手填内容（提示说明）。
//
// 数据来源：#planMap 的 data-areas / data-subs（Jackson 序列化的数组 JSON）。
// 坐标顺序：Leaflet 用 [lat, lng]；boundary_json 的 rect 为 lat1/lng1/lat2/lng2，
// circle 圆心取 center_lat/center_lng，polygon 用 vertices[{lat,lng}]。
// CSP：script-src 'self'，无内联事件；defer 引入时 DOM 已解析。
// ============================================================
(function () {
  'use strict';

  var el = document.getElementById('planMap');
  if (!el || typeof L === 'undefined') return;

  function parseList(raw) {
    try {
      var list = JSON.parse(raw || '[]');
      return Array.isArray(list) ? list : [];
    } catch (e) {
      return [];
    }
  }

  var areas = parseList(el.getAttribute('data-areas'));
  var subs = parseList(el.getAttribute('data-subs'));
  var areaSel = document.getElementById('areaSelect');
  var subSel = document.getElementById('subSelect');
  var pointsText = document.getElementById('pointsText');
  var hint = document.getElementById('planMapHint');
  // 任务边界多边形（可选，任务书 7(4)）：每行 纬度,经度，首尾须闭合
  var boundaryText = document.getElementById('taskBoundaryText');
  var boundaryBtn = document.getElementById('taskBoundaryModeBtn');
  var clearBoundaryBtn = document.getElementById('clearTaskBoundaryBtn');
  var boundaryMode = false;

  var map = L.map(el, { center: [40.0020, 116.3388], zoom: 16, zoomControl: true });

  // 本地经纬网格底图（离线可用；不加载在线瓦片，避免 GCJ02 偏移）
  var Grid = L.GridLayer.extend({
    createTile: function () {
      var tile = document.createElement('canvas');
      var size = this.getTileSize();
      tile.width = size.x;
      tile.height = size.y;
      var ctx = tile.getContext('2d');
      ctx.fillStyle = '#f2f7f3';
      ctx.fillRect(0, 0, size.x, size.y);
      ctx.strokeStyle = '#dbe6df';
      ctx.lineWidth = 1;
      var step = size.x / 4;
      for (var i = 1; i < 4; i++) {
        ctx.beginPath();
        ctx.moveTo(i * step, 0);
        ctx.lineTo(i * step, size.y);
        ctx.stroke();
        ctx.beginPath();
        ctx.moveTo(0, i * step);
        ctx.lineTo(size.x, i * step);
        ctx.stroke();
      }
      return tile;
    }
  });
  new Grid().addTo(map);
  L.control.attribution({ prefix: false }).addTo(map)
    .addAttribution('底图：本地经纬网格（离线可用）· WGS84');

  var areaLayer = L.layerGroup().addTo(map);
  // 只画「当前选中的作业区」和它的分区边界，避免整页轮廓叠在一起看不清
  function boundaryShape(b, centerLat, centerLng) {
    if (!b || !b.type) return null;
    if (b.type === 'rect') {
      var sw = [Math.min(Number(b.lat1), Number(b.lat2)), Math.min(Number(b.lng1), Number(b.lng2))];
      var ne = [Math.max(Number(b.lat1), Number(b.lat2)), Math.max(Number(b.lng1), Number(b.lng2))];
      if (!isFinite(sw[0]) || !isFinite(sw[1]) || !isFinite(ne[0]) || !isFinite(ne[1])) return null;
      return { layer: L.rectangle([sw, ne], { color: '#244b3c', weight: 2, fillOpacity: 0.05, dashArray: '6 4' }),
        bounds: L.latLngBounds([sw, ne]) };
    }
    if (b.type === 'circle') {
      var cl = Number(centerLat), cg = Number(centerLng);
      if (!isFinite(cl) || !isFinite(cg) || !(Number(b.radius) > 0)) return null;
      return { layer: L.circle([cl, cg], { radius: Number(b.radius), color: '#244b3c',
        weight: 2, fillOpacity: 0.05, dashArray: '6 4' }),
        bounds: L.latLng(cl, cg).toBounds(Number(b.radius) * 2.4) };
    }
    if (b.type === 'polygon' && Array.isArray(b.vertices)) {
      var pts = b.vertices.map(function (v) { return [Number(v.lat), Number(v.lng)]; })
        .filter(function (p) { return isFinite(p[0]) && isFinite(p[1]); });
      if (pts.length < 3) return null;
      return { layer: L.polygon(pts, { color: '#244b3c', weight: 2, fillOpacity: 0.05, dashArray: '6 4' }),
        bounds: L.latLngBounds(pts) };
    }
    return null;
  }
  function parseBoundary(raw) {
    try {
      return typeof raw === 'string' ? JSON.parse(raw) : raw;
    } catch (e) {
      return null;
    }
  }

  function drawArea() {
    areaLayer.clearLayers();
    var picked = null;
    var aid = areaSel ? areaSel.value : '';
    var sid = subSel ? subSel.value : '';
    if (!aid) {
      if (hint) hint.textContent = '请先选择作业区，地图会画出它的边界；点击地图可追加计划点。';
      return;
    }
    for (var i = 0; i < areas.length; i++) {
      if (areas[i].id === aid) { picked = areas[i]; break; }
    }
    if (!picked) return;
    if (!sid) {
      var sh = boundaryShape(parseBoundary(picked.boundary_json), picked.center_lat, picked.center_lng);
      if (sh) {
        areaLayer.addLayer(sh.layer);
        map.fitBounds(sh.bounds, { padding: [24, 24] });
      }
    }
    // 分区边界（同一父区的分区都画出来，选中的分区高亮）
    for (var k = 0; k < subs.length; k++) {
      var s = subs[k];
      if (s.area_id !== aid) continue;
      var sb = boundaryShape(parseBoundary(s.boundary_json), picked.center_lat, picked.center_lng);
      if (!sb) continue;
      if (sid && s.id === sid) {
        sb.layer.setStyle({ color: '#b07d2b', weight: 2.5, dashArray: null });
      } else if (sid) {
        sb.layer.setStyle({ color: '#7d9c88', weight: 1, dashArray: '3 4' });
      }
      areaLayer.addLayer(sb.layer);
      if (sid && s.id === sid) {
        map.fitBounds(sb.bounds, { padding: [24, 24] });
      }
    }
    if (hint) {
      hint.textContent = sid ? '已加载所选分区边界；点击地图可追加计划点。'
        : '已加载所选作业区边界；点击地图可追加计划点。';
    }
  }

  if (areaSel) areaSel.addEventListener('change', function () {
    // 选作业区时清空分区下拉里不属于该区的选项（保留「整个作业区」）
    if (subSel) {
      for (var i = 0; i < subSel.options.length; i++) {
        var opt = subSel.options[i];
        if (!opt.value) continue;
        opt.hidden = opt.getAttribute('data-area') !== areaSel.value;
      }
      var cur = subSel.options[subSel.selectedIndex];
      if (cur && cur.value && cur.getAttribute('data-area') !== areaSel.value) {
        subSel.value = '';
      }
    }
    drawArea();
  });
  if (subSel) subSel.addEventListener('change', function () {
    // 选分区时若没选作业区，自动带出它的父作业区
    if (areaSel && !areaSel.value) {
      var opt = subSel.options[subSel.selectedIndex];
      if (opt && opt.getAttribute('data-area')) areaSel.value = opt.getAttribute('data-area');
    }
    drawArea();
  });

  // 计划点图层：地图上的蓝点与可拖拽手柄。
  // 每一行文本对应一个地图点：文本改 → 地图重画；拖手柄 → 改回文本框第 2、3 列（纬度、经度）。
  // 「点位N」只是占位名，真正提交前应改成现场名称。
  var pointLayer = L.layerGroup().addTo(map);
  var pointSeq = 0;

  function linesOf() {
    return pointsText ? pointsText.value.split(/\r?\n/) : [];
  }

  // 解析有效计划点行：必须至少有 4 列且纬度/经度是数字；格式不合法的行先留在地图外，后端会给出明确行号。
  function parseLines() {
    var lines = linesOf();
    var out = [];
    for (var i = 0; i < lines.length; i++) {
      var line = lines[i].trim();
      if (!line) continue;
      var parts = line.split(',');
      if (parts.length < 4) continue;
      var lat = Number(parts[1]);
      var lng = Number(parts[2]);
      if (!isFinite(lat) || !isFinite(lng) || Math.abs(lat) > 90 || Math.abs(lng) > 180) continue;
      out.push({ index: i, name: parts[0].trim(), lat: lat, lng: lng, radius: parts[3].trim() });
    }
    return out;
  }

  // 把拖拽后的经纬度写回该行文本（其余列原样保留），再更新地图手柄位置。
  function writeCoord(index, lat, lng) {
    if (!pointsText) return;
    var lines = linesOf();
    if (index < 0 || index >= lines.length) return;
    var parts = lines[index].split(',');
    if (parts.length < 4) return;
    parts[1] = lat.toFixed(6);
    parts[2] = lng.toFixed(6);
    lines[index] = parts.join(',');
    pointsText.value = lines.join('\n');
    if (hint) {
      hint.textContent = '已调整计划点（' + parts[0].trim() + '）：纬度 ' + parts[1] + '，经度 ' + parts[2];
    }
  }

  function renderPoints() {
    pointLayer.clearLayers();
    var pts = parseLines();
    if (!pts.length) return;
    for (var i = 0; i < pts.length; i++) {
      (function (p) {
        L.circleMarker([p.lat, p.lng], {
          radius: 6, color: '#1f5c99', fillColor: '#1f5c99', fillOpacity: 0.9
        }).addTo(pointLayer).bindTooltip('计划点 ' + (i + 1) + '：' + (p.name || '未命名') +
          ' · 半径 ' + p.radius + ' 米');
        var handle = L.marker([p.lat, p.lng], {
          draggable: true,
          icon: L.divIcon({
            className: 'leaflet-area-handle',
            html: '<span class="leaflet-area-handle-dot"></span>',
            iconSize: [14, 14],
            iconAnchor: [7, 7]
          }),
          zIndexOffset: 1000
        }).addTo(pointLayer).bindTooltip('拖动调整计划点坐标');
        handle.on('drag', function () {
          var ll = handle.getLatLng();
          writeCoord(p.index, ll.lat, ll.lng);
        });
        handle.on('dragend', function () {
          var ll = handle.getLatLng();
          writeCoord(p.index, ll.lat, ll.lng);
        });
      })(pts[i]);
    }
  }

  if (pointsText) {
    // 用户手改文本框后重新画点；拖手柄写入值不会再触发 input（只有脚本赋值），不会循环
    var renderTimer = null;
    pointsText.addEventListener('input', function () {
      if (renderTimer) clearTimeout(renderTimer);
      renderTimer = setTimeout(renderPoints, 180);
    });
  }

  // ---------------- 任务边界多边形（选填） ----------------
  // 与计划点共用同一张地图：默认点击地图追加计划点；点「画任务边界」切到边界模式后，
  // 点击地图依次追加多边形顶点，写进 #taskBoundaryText，并实时画出暖色虚线预览。
  var boundaryLayer = L.layerGroup().addTo(map);

  function parseBoundaryLines() {
    var pts = [];
    if (!boundaryText) return pts;
    var lines = boundaryText.value.split(/\r?\n/);
    for (var i = 0; i < lines.length; i++) {
      var parts = lines[i].trim().split(/[\s,，]+/);
      if (parts.length < 2) continue;
      var la = Number(parts[0]), lo = Number(parts[1]);
      if (!isFinite(la) || !isFinite(lo) || Math.abs(la) > 90 || Math.abs(lo) > 180) continue;
      pts.push([la, lo]);
    }
    return pts;
  }

  function renderTaskBoundary() {
    boundaryLayer.clearLayers();
    var pts = parseBoundaryLines();
    if (pts.length >= 3) {
      L.polygon(pts, {
        color: '#b07d2b', weight: 2, fillOpacity: 0.04, dashArray: '4 3'
      }).addTo(boundaryLayer).bindTooltip('任务边界多边形');
    } else if (pts.length === 2) {
      L.polyline(pts, { color: '#b07d2b', weight: 2, dashArray: '4 3' }).addTo(boundaryLayer);
    }
  }

  if (boundaryBtn) boundaryBtn.addEventListener('click', function () {
    boundaryMode = !boundaryMode;
    boundaryBtn.className = boundaryMode ? '' : 'secondary';
    boundaryBtn.textContent = boundaryMode ? '边界绘制中（点地图加点，再点此退出）' : '画任务边界（点地图）';
    if (hint) {
      hint.textContent = boundaryMode
        ? '边界绘制模式：连续点击地图追加多边形顶点（每行 纬度,经度），首尾须闭合；再点一次按钮退出。'
        : '已退出边界绘制模式，点击地图恢复追加计划点。';
    }
  });

  if (boundaryText) {
    var boundaryTimer = null;
    boundaryText.addEventListener('input', function () {
      if (boundaryTimer) clearTimeout(boundaryTimer);
      boundaryTimer = setTimeout(renderTaskBoundary, 180);
    });
  }

  if (clearBoundaryBtn) clearBoundaryBtn.addEventListener('click', function () {
    if (!boundaryText || !boundaryText.value.trim()) {
      if (hint) hint.textContent = '当前没有任务边界可清空。';
      return;
    }
    if (!window.confirm('确认清空任务边界多边形？计划点不受影响。')) return;
    boundaryText.value = '';
    renderTaskBoundary();
    if (hint) hint.textContent = '任务边界已清空；不填表示整个所选作业区/分区都是执行范围。';
  });

  // 地图点击：追加一行计划点。默认坐标按 6 位小数、半径 80 米。
  // 行首用「点位N」占位，用户可改成现场名称；后续用行尾格式调整必到与照片数。
  map.on('click', function (ev) {
    if (boundaryMode) {
      if (!boundaryText) return;
      var line = ev.latlng.lat.toFixed(6) + ',' + ev.latlng.lng.toFixed(6);
      boundaryText.value = boundaryText.value ? boundaryText.value.replace(/\s+$/, '') + '\n' + line : line;
      renderTaskBoundary();
      if (hint) {
        hint.textContent = '已追加任务边界顶点（' + ev.latlng.lat.toFixed(6) + ', ' +
          ev.latlng.lng.toFixed(6) + '）；至少 3 个点且首尾闭合，全部顶点须在所选范围内。';
      }
      return;
    }
    if (!pointsText) return;
    pointSeq = parseLines().length + 1;
    var line2 = '点位' + pointSeq + ',' + ev.latlng.lat.toFixed(6) + ',' +
      ev.latlng.lng.toFixed(6) + ',' + 80;
    pointsText.value = pointsText.value ? pointsText.value.replace(/\s+$/, '') + '\n' + line2 : line2;
    renderPoints();
    if (hint) {
      hint.textContent = '已追加计划点 ' + pointSeq + '（' + ev.latlng.lat.toFixed(6) + ', ' +
        ev.latlng.lng.toFixed(6) + '）；可直接在文本框里改成现场名称，或拖动蓝点微调。';
    }
  });

  var clearBtn = document.getElementById('clearPickBtn');
  if (clearBtn) clearBtn.addEventListener('click', function () {
    if (!pointsText || !pointsText.value.trim()) {
      if (hint) hint.textContent = '当前没有计划点可清空。';
      return;
    }
    if (!window.confirm('确认清空全部计划点？地图上的蓝点会一起移除。')) return;
    pointsText.value = '';
    renderPoints();
    if (hint) hint.textContent = '计划点已清空；可以重新点击地图选点，或直接在文本框手填。';
  });

  drawArea();
  renderPoints();
  renderTaskBoundary();
})();
