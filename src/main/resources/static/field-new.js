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

  // ---------------- 无人机巡查绘制（任务书 7(7)） ----------------
  // 执行方式选「无人机巡查」时，地图点击不再追加地面计划点，而是按当前工具
  // 追加普查区域顶点、取起降点或追加计划样线坐标；三个工具互斥，也与任务边界互斥。
  var taskModeSel = document.getElementById('taskModeSelect');
  var groundBlock = document.getElementById('groundBlock');
  var droneBlock = document.getElementById('droneBlock');
  var droneTools = document.getElementById('droneTools');
  var censusText = document.getElementById('censusText');
  var flightLinesText = document.getElementById('flightLinesText');
  var takeoffLatEl = document.getElementById('takeoffLat');
  var takeoffLngEl = document.getElementById('takeoffLng');
  var lineNameEl = document.getElementById('lineName');
  var censusBtn = document.getElementById('censusModeBtn');
  var takeoffBtn = document.getElementById('takeoffPickBtn');
  var flightLineBtn = document.getElementById('flightLineModeBtn');
  var clearDroneBtn = document.getElementById('clearDroneBtn');
  // pickMode: '' | 'census' | 'takeoff' | 'line'
  var pickMode = '';
  function isDrone() {
    return !!(taskModeSel && taskModeSel.value === 'DRONE');
  }

  /**
   * 按执行方式切换表单区块与 required：
   *   地面走查 → 显示计划点（必填），隐藏无人机计划；
   *   无人机巡查 → 显示普查区域/起降点/样线/影像要求/执行时间（必填），计划点选填。
   * 浏览器 required 只是第一道提示，真正的校验仍在 FieldApi.create。
   */
  function syncMode() {
    var drone = isDrone();
    if (groundBlock) groundBlock.hidden = drone;
    if (droneBlock) droneBlock.hidden = !drone;
    if (droneTools) droneTools.hidden = !drone;
    if (pointsText) pointsText.required = !drone;
    if (censusText) censusText.required = drone;
    if (flightLinesText) flightLinesText.required = drone;
    if (takeoffLatEl) takeoffLatEl.required = drone;
    if (takeoffLngEl) takeoffLngEl.required = drone;
    var imgReq = document.getElementById('imageReq');
    var execTimeEl = document.getElementById('execTime');
    if (imgReq) imgReq.required = drone;
    if (execTimeEl) execTimeEl.required = drone;
    if (!drone && pickMode) setPickMode('');
  }

  /** 切换绘制工具：census=普查区域，takeoff=起降点，line=计划样线；传空或同值表示退出。 */
  function setPickMode(mode) {
    var next = pickMode === mode ? '' : mode;
    if (next && boundaryMode) setBoundaryMode(false);
    pickMode = next;
    paintPickButtons();
  }

  /** 刷新三个绘制按钮的高亮/文字与提示，不改变 pickMode 状态。 */
  function paintPickButtons() {
    var btns = [[censusBtn, 'census', '普查区域绘制中（点地图加点，再点此退出）', '画普查区域（点地图）'],
      [takeoffBtn, 'takeoff', '取起降点中（点地图一次即在下方填入坐标）', '取起降点（点地图）'],
      [flightLineBtn, 'line', '样线绘制中（点地图追加，再点此退出）', '画计划样线（点地图）']];
    for (var i = 0; i < btns.length; i++) {
      var b = btns[i];
      if (!b[0]) continue;
      var on = pickMode === b[1];
      b[0].className = on ? '' : 'secondary';
      b[0].textContent = on ? b[2] : b[3];
    }
    if (!hint) return;
    if (pickMode === 'census') {
      hint.textContent = '普查区域绘制：连续点击地图追加顶点（每行 纬度,经度），首尾须闭合；再点按钮退出。';
    } else if (pickMode === 'takeoff') {
      hint.textContent = '取起降点：点击地图一次，坐标写入「起降点纬度 / 经度」；须落在授权作业区（已选分区时也在分区）内。';
    } else if (pickMode === 'line') {
      hint.textContent = '样线绘制：点击地图按「当前样线编号」追加坐标；改编号后再点即可开始下一条样线，每条至少 2 个点。';
    } else {
      hint.textContent = isDrone() ? '已退出绘制模式；可点上方工具继续，或直接在下方的文本框里手填。'
        : '已退出绘制模式，点击地图恢复追加计划点。';
    }
  }

  function setBoundaryMode(on) {
    boundaryMode = on;
    if (boundaryBtn) {
      boundaryBtn.className = on ? '' : 'secondary';
      boundaryBtn.textContent = on ? '边界绘制中（点地图加点，再点此退出）' : '画任务边界（点地图）';
    }
  }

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
    var on = !boundaryMode;
    setBoundaryMode(on);
    if (on) {
      // 进入边界绘制时退出无人机工具，但不反过来改动 boundaryMode
      pickMode = '';
      paintPickButtons();
      if (hint) {
        hint.textContent = '边界绘制模式：连续点击地图追加多边形顶点（每行 纬度,经度），首尾须闭合；再点一次按钮退出。';
      }
    } else if (hint) {
      hint.textContent = isDrone()
        ? '已退出边界绘制模式，点击地图不再追加任何内容；可点无人机工具继续。'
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

  // ---------------- 普查区域 / 起降点 / 计划样线 的解析与绘制 ----------------
  var censusLayer = L.layerGroup().addTo(map);
  var lineLayer = L.layerGroup().addTo(map);
  var takeoffMarker = null;

  // 解析「纬度,经度」文本行（与任务边界同一格式）
  function parseLatLngLines(raw) {
    var pts = [];
    if (!raw) return pts;
    var lines = raw.split(/\r?\n/);
    for (var i = 0; i < lines.length; i++) {
      var parts = lines[i].trim().split(/[\s,，]+/);
      if (parts.length < 2) continue;
      var la = Number(parts[0]), lo = Number(parts[1]);
      if (!isFinite(la) || !isFinite(lo) || Math.abs(la) > 90 || Math.abs(lo) > 180) continue;
      pts.push([la, lo]);
    }
    return pts;
  }

  function renderCensus() {
    censusLayer.clearLayers();
    var pts = parseLatLngLines(censusText ? censusText.value : '');
    if (pts.length >= 3) {
      L.polygon(pts, { color: '#c2410c', weight: 2, fillOpacity: 0.08, dashArray: '5 4' })
        .addTo(censusLayer).bindTooltip('普查区域（任务书 7(7)）');
    } else if (pts.length) {
      L.polyline(pts, { color: '#c2410c', weight: 2, dashArray: '5 4' }).addTo(censusLayer);
    }
    if (pts.length && hint && pickMode === 'census') {
      hint.textContent = '普查区域已取 ' + pts.length + ' 个顶点；至少 3 个且首尾闭合（重复第一点）。';
    }
  }

  // 计划样线文本 → [{name, points:[[lat,lng],...]}]，同一编号按出现顺序归为一条
  function parseFlightLineText() {
    var out = [];
    var byName = {};
    if (!flightLinesText) return out;
    var lines = flightLinesText.value.split(/\r?\n/);
    for (var i = 0; i < lines.length; i++) {
      var parts = lines[i].trim().split(/[\s,，]+/);
      if (parts.length < 3) continue;
      var name = parts[0];
      var la = Number(parts[1]), lo = Number(parts[2]);
      if (!name || !isFinite(la) || !isFinite(lo) || Math.abs(la) > 90 || Math.abs(lo) > 180) continue;
      if (!byName[name]) {
        byName[name] = { name: name, points: [] };
        out.push(byName[name]);
      }
      byName[name].points.push([la, lo]);
    }
    return out;
  }

  function renderFlightLines() {
    lineLayer.clearLayers();
    var lines = parseFlightLineText();
    var modal = null;
    for (var i = 0; i < lines.length; i++) {
      var ln = lines[i];
      if (ln.points.length >= 2) {
        L.polyline(ln.points, { color: '#6d28d9', weight: 3, opacity: 0.9 })
          .addTo(lineLayer).bindTooltip('计划样线 ' + ln.name);
      }
      for (var k = 0; k < ln.points.length; k++) {
        L.circleMarker(ln.points[k], {
          radius: 4, color: '#6d28d9', fillColor: '#6d28d9', fillOpacity: 0.9
        }).addTo(lineLayer).bindTooltip('样线 ' + ln.name + ' 顶点 ' + (k + 1));
      }
      modal = ln;
    }
    if (hint && pickMode === 'line' && modal) {
      hint.textContent = '计划样线「' + modal.name + '」已取 ' + modal.points.length + ' 个点；每条至少 2 个点。';
    }
  }

  function renderTakeoff() {
    if (takeoffMarker) {
      map.removeLayer(takeoffMarker);
      takeoffMarker = null;
    }
    if (!takeoffLatEl || !takeoffLngEl) return;
    var la = Number(takeoffLatEl.value), lo = Number(takeoffLngEl.value);
    if (takeoffLatEl.value === '' || takeoffLngEl.value === '' ||
        !isFinite(la) || !isFinite(lo) || Math.abs(la) > 90 || Math.abs(lo) > 180) return;
    takeoffMarker = L.circleMarker([la, lo], {
      radius: 7, color: '#dc2626', fillColor: '#dc2626', fillOpacity: 0.95, weight: 2
    }).addTo(map).bindTooltip('起降点');
  }

  // 统一刷新无人机图层（下拉/文本变更/页面初始化都调用，空值安全）
  function renderDrone() {
    renderCensus();
    renderFlightLines();
    renderTakeoff();
  }
  if (censusBtn) censusBtn.addEventListener('click', function () { setPickMode('census'); });
  if (takeoffBtn) takeoffBtn.addEventListener('click', function () { setPickMode('takeoff'); });
  if (flightLineBtn) flightLineBtn.addEventListener('click', function () { setPickMode('line'); });
  if (clearDroneBtn) clearDroneBtn.addEventListener('click', function () {
    if (!isDrone()) return;
    if (!window.confirm('确认清空普查区域、起降点与全部计划样线？')) return;
    if (censusText) censusText.value = '';
    if (flightLinesText) flightLinesText.value = '';
    if (takeoffLatEl) takeoffLatEl.value = '';
    if (takeoffLngEl) takeoffLngEl.value = '';
    setPickMode('');
    renderDrone();
    if (hint) hint.textContent = '无人机巡查绘制已清空；可重新取点或直接手填。';
  });
  if (takeoffLatEl) takeoffLatEl.addEventListener('input', renderTakeoff);
  if (takeoffLngEl) takeoffLngEl.addEventListener('input', renderTakeoff);
  if (censusText) {
    var censusTimer = null;
    censusText.addEventListener('input', function () {
      if (censusTimer) clearTimeout(censusTimer);
      censusTimer = setTimeout(renderCensus, 180);
    });
  }
  if (flightLinesText) {
    var lineTimer = null;
    flightLinesText.addEventListener('input', function () {
      if (lineTimer) clearTimeout(lineTimer);
      lineTimer = setTimeout(renderFlightLines, 180);
    });
  }
  if (taskModeSel) taskModeSel.addEventListener('change', function () {
    syncMode();
    if (isDrone()) {
      renderDrone();
      if (hint) hint.textContent = '无人机巡查：可用上方工具画普查区域、取起降点、画计划样线；也可直接手填下方坐标。';
    } else {
      drawArea();
    }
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
    if (isDrone()) {
      var la = ev.latlng.lat.toFixed(6);
      var lo = ev.latlng.lng.toFixed(6);
      if (pickMode === 'census') {
        if (!censusText) return;
        var cl = la + ',' + lo;
        censusText.value = censusText.value ? censusText.value.replace(/\s+$/, '') + '\n' + cl : cl;
        renderCensus();
        if (hint) hint.textContent = '已追加普查区域顶点（' + la + ', ' + lo + '）；至少 3 个点且首尾闭合。';
      } else if (pickMode === 'takeoff') {
        if (!takeoffLatEl || !takeoffLngEl) return;
        takeoffLatEl.value = la;
        takeoffLngEl.value = lo;
        renderTakeoff();
        if (hint) hint.textContent = '已取起降点（' + la + ', ' + lo + '）；须在授权作业区（已选分区时也在分区）内。';
      } else if (pickMode === 'line') {
        if (!flightLinesText) return;
        var name = (lineNameEl && lineNameEl.value.trim()) || 'L1';
        var ll = name + ',' + la + ',' + lo;
        flightLinesText.value = flightLinesText.value ? flightLinesText.value.replace(/\s+$/, '') + '\n' + ll : ll;
        renderFlightLines();
        if (hint) hint.textContent = '已追加样线「' + name + '」坐标（' + la + ', ' + lo + '）；每条样线至少 2 个点。';
      } else if (hint) {
        hint.textContent = '请先点上方「画普查区域」「取起降点」或「画计划样线」，再点击地图；也可直接手填文本框。';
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

  // 初始化：先按当前执行方式显示区块与工具，再画已有边界、计划点与无人机图层。
  syncMode();
  drawArea();
  renderPoints();
  renderTaskBoundary();
  renderDrone();
})();
