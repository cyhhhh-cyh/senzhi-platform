// ============================================================
// 任务详情页脚本（field-task.js）
// ------------------------------------------------------------
// 对应页面：/field/tasks/{id}（field-task.jsp）
// 只做「填数与提示」这类前端体验，**不承担核验判断**：
//   · 位置来源 GPS / MAP / MANUAL / DEMO，只有 GPS 才可能通过核验，
//     真正判定在后端 FieldApi.visit()（来源 + 精度 + 距离 + 是否样图四项同时满足）。
//   · 前端填的坐标、精度后端都会重新校验，改 DOM 绕不过去。
//
// 为什么全部用 data-* 属性绑定、不用 onclick：
//   项目启用了 CSP（BrowserHeaders.java：script-src 'self'），内联事件会被浏览器拦截。
//
// 本文件包含四段：
//   1) 设备定位桥接（window.SenzhiDevice）与教学坐标
//   2) 地图选点（每个点位表单一个本地 Leaflet 地图）
//   3) 本地草稿（localStorage，断网/误刷新不丢已填内容）
//   4) 任务地图（计划点与实测点对照）
// ============================================================
(function () {
  'use strict';

  // 兜底默认视野（与种子数据「林地样区」一致），地图容器无数据时用它
  var DEFAULT_CENTER = [40.0020, 116.3388];

  // ============================================================
  // 1) 设备定位桥接
  // ============================================================
  // 移动端/桌面壳会注入 window.SenzhiDevice.requestLocation()，原生层拿到定位后
  // 回调 window.senzhiLocationResult({lat,lng,accuracy,error})。
  // 普通浏览器没有这个桥接时，退回标准 navigator.geolocation（需 HTTPS 或 localhost，
  // 否则浏览器会直接拒绝：此时提示改用地图选点/教学坐标，不假装定位成功）。
  // 任务书 7(2)：手持设备可刷新定位，精度不足时提示重新定位或转入人工例外。
  function nowText() {
    var d = new Date();
    function p(n) { return n < 10 ? '0' + n : '' + n; }
    return d.getFullYear() + '-' + p(d.getMonth() + 1) + '-' + p(d.getDate()) +
      ' ' + p(d.getHours()) + ':' + p(d.getMinutes());
  }

  function gpsStatus(form, text, warn) {
    var st = form.querySelector('[data-gps-status]');
    if (st) {
      st.hidden = false;
      st.textContent = text;
      st.className = warn ? 'meta notice' : 'meta';
    } else if (warn) {
      alert(text);
    }
  }

  function applyLocation(form, lat, lng, accuracy) {
    if (lat == null || lng == null || !isFinite(Number(lat)) || !isFinite(Number(lng))) {
      gpsStatus(form, '定位结果没有有效经纬度，请重新定位，或改用「在地图上选点」并填写补位原因。', true);
      return;
    }
    form.elements.lat.value = Number(lat).toFixed(6);
    form.elements.lng.value = Number(lng).toFixed(6);
    // 设备不给精度就留空：后端会判成「无有效精度」进人工核验，这是正确降级
    var acc = accuracy == null || accuracy === '' || !isFinite(Number(accuracy)) ? '' : Number(accuracy).toFixed(1);
    form.elements.accuracy.value = acc;
    form.elements.source.value = 'GPS';
    // 定位时间：用户没手填就记当前时间，原始定位与修正时间都可追溯
    if (form.elements.locatedAt && !form.elements.locatedAt.value) {
      form.elements.locatedAt.value = nowText();
    }
    saveDraft(form);
    var radius = Number(form.dataset.planRadius || 80);
    var msg;
    var warn = false;
    if (acc === '') {
      msg = '已获取定位，但设备未返回精度：提交后按「定位例外」交带队人核验；建议重新定位或填写补位原因。';
      warn = true;
    } else if (Number(acc) > radius) {
      msg = '已获取定位，但精度 ±' + acc + ' 米大于到达半径 ' + radius +
        ' 米：可能无法通过核验。请到开阔处重新定位，或改用「在地图上选点」并填写补位原因，交带队人人工核验。';
      warn = true;
    } else {
      msg = '已获取定位（精度 ±' + acc + ' 米，到达半径 ' + radius + ' 米），提交时仍会按实际距离核验。';
    }
    gpsStatus(form, msg, warn);
  }

  function gpsFill(form) {
    var device = window.SenzhiDevice;
    if (device && device.requestLocation) {
      gpsStatus(form, '正在请求设备定位…', false);
      window.senzhiLocationResult = function (data) {
        if (!data || data.error) {
          gpsStatus(form, '定位失败：' + (data && data.error ? data.error : '设备未返回结果') +
            '。可重新定位，或改用「在地图上选点」并填写补位原因。', true);
          return;
        }
        applyLocation(form, data.lat, data.lng, data.accuracy);
      };
      device.requestLocation();
      return;
    }
    if (!navigator.geolocation) {
      gpsStatus(form, '当前浏览器不支持定位，请用「在地图上选点」手工补位并填写补位原因，或使用教学坐标演示采集。', true);
      return;
    }
    if (window.isSecureContext === false) {
      gpsStatus(form, '当前页面不是 HTTPS/localhost，浏览器不允许网页定位：请用「在地图上选点」并填写补位原因，或使用教学坐标演示。', true);
      return;
    }
    gpsStatus(form, '正在请求设备定位…', false);
    navigator.geolocation.getCurrentPosition(
      function (pos) {
        applyLocation(form, pos.coords.latitude, pos.coords.longitude, pos.coords.accuracy);
      },
      function (err) {
        var reason = '无法获取位置';
        if (err && err.code === 1) reason = '浏览器拒绝了定位权限';
        else if (err && err.code === 2) reason = '设备暂时拿不到位置（无 GPS 或无网络）';
        else if (err && err.code === 3) reason = '定位超时';
        gpsStatus(form, '定位失败：' + reason + '。可重新点「获取设备位置」，或改用「在地图上选点」并填写补位原因。', true);
      },
      { enableHighAccuracy: true, timeout: 15000, maximumAge: 0 }
    );
  }

  // 教学坐标：落在「林地样区」边界内（lat 40.0005~40.0035，lng 116.3375~116.3400）。
  // 来源标 DEMO 而不是 GPS，是诚实标注：教学数据不能冒充实测，必然走例外核验。
  function demoFill(form) {
    form.elements.lat.value = '40.0014';
    form.elements.lng.value = '116.3384';
    form.elements.source.value = 'DEMO';
    saveDraft(form);
  }

  // ============================================================
  // 2) 地图选点（每个采集表单一张小地图）
  // ============================================================
  // 地图底图用本地经纬网格（不加载在线瓦片）：断网可演示、不依赖商业地图服务，
  // 也避免 GCJ02 在线瓦片与 WGS84 数据混用产生约 500 米偏移（任务书 7(2)）。
  // 点击地图 = 取实测坐标；来源设为 MAP，并要求填写补位原因（后端强制）。
  function gridLayer() {
    // 自定义 GridLayer：每块瓦片是一块画了经纬网格的 canvas，
    // 不请求任何在线瓦片（断网可用、不依赖商业地图服务）。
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
    return new Grid();
  }

  function initPickMap(form) {
    var box = document.getElementById('pickMapBox-' + form.dataset.pointId);
    var el = document.getElementById('pickMap-' + form.dataset.pointId);
    if (!box || !el || typeof L === 'undefined') return;
    // 已初始化就只展开，不重复建图
    if (form._pickMap) {
      box.hidden = false;
      form._pickMap.invalidateSize();
      return;
    }
    box.hidden = false;
    var planLat = Number(form.dataset.planLat);
    var planLng = Number(form.dataset.planLng);
    var map = L.map(el, { center: [planLat, planLng], zoom: 17, zoomControl: true });
    gridLayer().addTo(map);
    L.circleMarker([planLat, planLng], {
      radius: 6, color: '#1f5c99', fillColor: '#1f5c99', fillOpacity: 0.9
    }).addTo(map).bindTooltip('计划点');
    var actual = null;
    function place(lat, lng) {
      if (!actual) {
        actual = L.circleMarker([lat, lng], {
          radius: 6, color: '#2f6f4f', fillColor: '#2f6f4f', fillOpacity: 0.9
        }).addTo(map);
      } else {
        actual.setLatLng([lat, lng]);
      }
    }
    map.on('click', function (ev) {
      place(ev.latlng.lat, ev.latlng.lng);
      form.elements.lat.value = ev.latlng.lat.toFixed(6);
      form.elements.lng.value = ev.latlng.lng.toFixed(6);
      // 地图选点属于非 GPS 来源：后端会判 EXCEPTION 并强制补位原因
      form.elements.source.value = 'MAP';
      var reason = form.elements.fixReason;
      if (reason && !reason.value) {
        reason.focus();
      }
      saveDraft(form);
    });
    form._pickMap = map;
  }

  // ============================================================
  // 3) 本地草稿（localStorage）
  // ============================================================
  // 加分项里「本地草稿/断网暂存、失败补传」属扩展能力，这里做最小可用版：
  //   · 输入变化时把文本字段存进 localStorage（key 按点位 id 隔离）
  //   · 刷新/断网后回到页面自动恢复，并提示草稿已恢复
  //   · 该点已经采集成功（表单所在点位 visit_id 非空）时不再恢复旧草稿，避免把上次内容当成本次
  // 文件（照片/音频）不能存 localStorage，草稿只包含文本字段。
  var DRAFT_PREFIX = 'senzhi-field-draft:';

  function draftKey(form) {
    return DRAFT_PREFIX + form.dataset.pointId;
  }

  function saveDraft(form) {
    try {
      var data = {};
      for (var i = 0; i < form.elements.length; i++) {
        var el = form.elements[i];
        if (!el.name || el.type === 'file' || el.type === 'submit' || el.type === 'button') continue;
        if (el.type === 'checkbox') {
          data[el.name] = el.checked;
        } else {
          data[el.name] = el.value;
        }
      }
      localStorage.setItem(draftKey(form), JSON.stringify(data));
      var st = form.querySelector('[data-draft-status]');
      if (st) {
        st.textContent = '草稿已保存 ' + new Date().toLocaleTimeString();
      }
    } catch (e) {
      // localStorage 被禁用（隐私模式）时静默失败：不影响正常提交
    }
  }

  function restoreDraft(form) {
    var raw;
    try {
      raw = localStorage.getItem(draftKey(form));
    } catch (e) {
      return;
    }
    if (!raw) return;
    // 已采集过的点位（重采表单）：旧草稿可能属于上一轮，清掉不恢复
    if (form.closest('.cand') && form.closest('.cand').querySelector('[data-collected="1"]')) {
      clearDraft(form);
      return;
    }
    try {
      var data = JSON.parse(raw);
      for (var name in data) {
        if (!Object.prototype.hasOwnProperty.call(data, name)) continue;
        var el = form.elements[name];
        if (!el) continue;
        if (el.type === 'checkbox') {
          el.checked = !!data[name];
        } else {
          el.value = data[name];
        }
      }
      var st = form.querySelector('[data-draft-status]');
      if (st) {
        st.textContent = '已恢复本地草稿，请核对后提交（照片需重新选择）';
      }
    } catch (e) {
      clearDraft(form);
    }
  }

  function clearDraft(form) {
    try {
      localStorage.removeItem(draftKey(form));
    } catch (e) {
      // 忽略
    }
    var st = form.querySelector('[data-draft-status]');
    if (st) st.textContent = '草稿已清空';
  }

  // 提交时：显示上传中提示并禁用重复提交按钮；失败时把内容留在本地草稿里（失败补传的最小形态）。
  // 注意：不拦截浏览器原生提交，照片/音频照常随表单上传。
  function bindSubmit(form) {
    form.addEventListener('submit', function (ev) {
      saveDraft(form);
      var tip = form.querySelector('[data-progress]');
      if (tip) {
        tip.hidden = false;
      }
      var fail = form.querySelector('[data-fail-tip]');
      if (fail) fail.hidden = true;
      var btn = form.querySelector('button[type="submit"]');
      if (btn) {
        btn.disabled = true;
        btn.textContent = '正在提交…';
      }
      // 弹窗/确认都不会中断原生提交；若用户停留过久可刷新页面重试
      window.setTimeout(function () {
        if (btn) {
          btn.disabled = false;
          btn.textContent = '提交点位材料';
        }
        if (tip) tip.hidden = true;
      }, 8000);
    });
  }

  // ============================================================
  // 4) 任务地图（计划点与实测点对照）
  // ============================================================
  function drawBoundary(map, b, style, centerLat, centerLng) {
    if (!b) return;
    try {
      b = typeof b === 'string' ? JSON.parse(b) : b;
    } catch (e) {
      return;
    }
    if (!b || !b.type) return;
    var opts = style || { color: '#244b3c', weight: 2, fillOpacity: 0.06, dashArray: '6 4' };
    if (b.type === 'rect') {
      var sw = [Math.min(Number(b.lat1), Number(b.lat2)), Math.min(Number(b.lng1), Number(b.lng2))];
      var ne = [Math.max(Number(b.lat1), Number(b.lat2)), Math.max(Number(b.lng1), Number(b.lng2))];
      if (isFinite(sw[0]) && isFinite(sw[1]) && isFinite(ne[0]) && isFinite(ne[1])) {
        L.rectangle([sw, ne], opts).addTo(map);
      }
    } else if (b.type === 'circle') {
      // 圆形边界：圆心不在 boundary_json 里，用任务/作业区的中心点
      var cl = Number(centerLat), cg = Number(centerLng);
      if (isFinite(cl) && isFinite(cg) && Number(b.radius) > 0) {
        L.circle([cl, cg], {
          radius: Number(b.radius), color: opts.color, weight: opts.weight, fillOpacity: opts.fillOpacity
        }).addTo(map);
      }
    } else if (b.type === 'polygon' && Array.isArray(b.vertices)) {
      var pts = b.vertices.map(function (v) { return [Number(v.lat), Number(v.lng)]; });
      if (pts.length >= 3) {
        L.polygon(pts, opts).addTo(map);
      }
    }
  }

  function initTaskMap() {
    var el = document.getElementById('taskMap');
    if (!el || typeof L === 'undefined') return;
    var data;
    try {
      data = JSON.parse(el.getAttribute('data-task') || '{}');
    } catch (e) {
      return;
    }
    var map = L.map(el, { center: DEFAULT_CENTER, zoom: 16, zoomControl: true });
    gridLayer().addTo(map);
    // 边界快照优先；没有就用作业区边界
    drawBoundary(map, data.boundary_snapshot || data.area_boundary, {
      color: '#244b3c', weight: 2, fillOpacity: 0.05, dashArray: '6 4'
    }, data.area_center_lat, data.area_center_lng);
    // 任务多边形（可选）：发布时在作业区/分区内进一步圈定的任务边界，用暖色虚线区分
    var taskBoundary = false;
    if (data.task_boundary_json) {
      try {
        var tb = typeof data.task_boundary_json === 'string'
          ? JSON.parse(data.task_boundary_json) : data.task_boundary_json;
        if (tb && tb.type === 'polygon' && Array.isArray(tb.vertices) && tb.vertices.length >= 3) {
          drawBoundary(map, tb, {
            color: '#b07d2b', weight: 2, fillOpacity: 0.04, dashArray: '4 3'
          }, data.area_center_lat, data.area_center_lng);
          taskBoundary = true;
        }
      } catch (e) {
        // 解析失败只是不画任务多边形，不影响计划点与实测点
      }
    }
    // 任务多边形（可选）：发布时在作业区/分区内进一步圈定的任务边界，用暖色虚线区分
    var taskBoundary = false;
    if (data.task_boundary_json) {
      try {
        var tb = typeof data.task_boundary_json === 'string'
          ? JSON.parse(data.task_boundary_json) : data.task_boundary_json;
        if (tb && tb.type === 'polygon' && Array.isArray(tb.vertices) && tb.vertices.length >= 3) {
          drawBoundary(map, tb, {
            color: '#b07d2b', weight: 2, fillOpacity: 0.04, dashArray: '4 3'
          }, data.area_center_lat, data.area_center_lng);
          taskBoundary = true;
        }
      } catch (e) {
        // 解析失败只是不画任务多边形，不影响计划点与实测点
      }
    }
    // 无人机巡查计划（任务书 7(7)）：普查区域（橙红虚线）、起降点（红点）、计划样线（紫色）
    var bounds = [];
    if (data.survey_boundary_json) {
      try {
        var cb = typeof data.survey_boundary_json === 'string'
          ? JSON.parse(data.survey_boundary_json) : data.survey_boundary_json;
        if (cb && cb.type === 'polygon' && Array.isArray(cb.vertices) && cb.vertices.length >= 3) {
          var cpts = cb.vertices.map(function (v) { return [Number(v.lat), Number(v.lng)]; })
            .filter(function (p) { return isFinite(p[0]) && isFinite(p[1]); });
          if (cpts.length >= 3) {
            L.polygon(cpts, {
              color: '#c2410c', weight: 2, fillOpacity: 0.08, dashArray: '5 4'
            }).addTo(map).bindTooltip('普查区域（任务书 7(7)）');
            for (var cv = 0; cv < cpts.length; cv++) bounds.push(cpts[cv]);
          }
        }
      } catch (e) {
        // 普查区域解析失败只是不画，不影响其它图层
      }
    }
    if (data.flight_lines && data.flight_lines.length) {
      for (var fl = 0; fl < data.flight_lines.length; fl++) {
        var line = data.flight_lines[fl];
        var lpts = (line.vertices || []).map(function (v) {
          return [Number(v.lat), Number(v.lng)];
        }).filter(function (p) { return isFinite(p[0]) && isFinite(p[1]); });
        for (var lp = 0; lp < lpts.length; lp++) bounds.push(lpts[lp]);
        if (lpts.length >= 2) {
          L.polyline(lpts, { color: '#6d28d9', weight: 3, opacity: 0.9 }).addTo(map)
            .bindTooltip('计划样线 ' + (line.name || ''));
        }
        for (var lv = 0; lv < lpts.length; lv++) {
          L.circleMarker(lpts[lv], {
            radius: 4, color: '#6d28d9', fillColor: '#6d28d9', fillOpacity: 0.9
          }).addTo(map).bindTooltip('样线 ' + (line.name || '') + ' 顶点 ' + (lv + 1));
        }
      }
    }
    if (data.takeoff_lat != null && data.takeoff_lng != null) {
      var tk = [Number(data.takeoff_lat), Number(data.takeoff_lng)];
      if (isFinite(tk[0]) && isFinite(tk[1])) {
        bounds.push(tk);
        L.circleMarker(tk, {
          radius: 7, color: '#dc2626', fillColor: '#dc2626', fillOpacity: 0.95, weight: 2
        }).addTo(map).bindTooltip('起降点（授权作业区内）');
      }
    }
    var pts = data.points || [];
    if (taskBoundary && data.task_boundary_json) {
      try {
        var tbv = (typeof data.task_boundary_json === 'string'
          ? JSON.parse(data.task_boundary_json) : data.task_boundary_json).vertices;
        for (var v = 0; v < tbv.length; v++) {
          var vb = [Number(tbv[v].lat), Number(tbv[v].lng)];
          if (isFinite(vb[0]) && isFinite(vb[1])) bounds.push(vb);
        }
      } catch (e) {
        // 上面已解析成功，这里理论上不会失败；失败就不把任务多边形纳入视野
      }
    }
    for (var i = 0; i < pts.length; i++) {
      var p = pts[i];
      var plan = [Number(p.lat), Number(p.lng)];
      bounds.push(plan);
      L.circleMarker(plan, {
        radius: 6, color: '#1f5c99', fillColor: '#1f5c99', fillOpacity: 0.9
      }).addTo(map).bindTooltip('计划点：' + (p.label || ''));
      if (p.actual_lat != null && p.actual_lng != null) {
        var act = [Number(p.actual_lat), Number(p.actual_lng)];
        bounds.push(act);
        L.circleMarker(act, {
          radius: 6, color: '#2f6f4f', fillColor: '#2f6f4f', fillOpacity: 0.9
        }).addTo(map).bindTooltip('实测：' + (p.label || '') + ' · ' + p.result_code);
        L.polyline([plan, act], { color: '#b07d2b', weight: 1, dashArray: '3 3' }).addTo(map);
      }
    }
    if (bounds.length >= 2) {
      map.fitBounds(L.latLngBounds(bounds), { padding: [30, 30] });
    } else if (bounds.length === 1) {
      map.setView(bounds[0], 17);
    }
  }

  // ============================================================
  // 绑定
  // ============================================================
  // 每个采集表单：绑定草稿与提交提示
  var forms = document.querySelectorAll('form.visit-form');
  for (var i = 0; i < forms.length; i++) {
    (function (form) {
      bindSubmit(form);
      restoreDraft(form);
      form.addEventListener('input', function () { saveDraft(form); });
      form.addEventListener('change', function () { saveDraft(form); });
      var saveBtn = form.querySelector('[data-save-draft]');
      if (saveBtn) {
        saveBtn.addEventListener('click', function () { saveDraft(form); });
      }
      var clearBtn = form.querySelector('[data-clear-draft]');
      if (clearBtn) {
        clearBtn.addEventListener('click', function () {
          clearDraft(form);
          form.reset();
        });
      }
      var mapBtn = form.querySelector('[data-fill-map]');
      if (mapBtn) {
        mapBtn.addEventListener('click', function () { initPickMap(form); });
      }
    })(forms[i]);
  }

  // 设备定位 / 教学坐标按钮
  var gpsBtns = document.querySelectorAll('[data-fill-gps]');
  for (var g = 0; g < gpsBtns.length; g++) {
    gpsBtns[g].addEventListener('click', function () {
      gpsFill(this.form);
    });
  }
  var demoBtns = document.querySelectorAll('[data-fill-demo]');
  for (var d = 0; d < demoBtns.length; d++) {
    demoBtns[d].addEventListener('click', function () {
      demoFill(this.form);
    });
  }

  // 任务地图：等 Leaflet 脚本执行完（defer 顺序保证）再初始化
  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', initTaskMap);
  } else {
    initTaskMap();
  }
})();
