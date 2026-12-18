// ============================================================
// 作业区列表页地图视图（field-map.js）
// ------------------------------------------------------------
// 对应页面：/field?view=map（field.jsp），地图挂载点 #areaListMap。
// 只读地图（任务书 7(4)：区域地图查看分区边界、计划点位、任务进度与关联样本）：
//   ① 当前筛选页每个作业区：画边界轮廓 + 分区边界（虚线细线）
//   ② 计划点位：按任务状态着色（待接收/待开始/进行中/待验收/已完成/异常）
//   ③ 点击轮廓或分区弹出：名称、状态、版本、分区数、任务数、计划点数、
//      已采/已核验点数、样本数、照片数、待鉴定数
//
// 为什么单独一个文件（不复用 field-area.js）：
//   field-area.js 是「新建/编辑表单」的双向联动脚本，依赖 #areaForm/#subareaForm；
//   列表页没有表单，混用会让两边的初始化条件互相牵制。
//
// 数据来源：#areaListMap 的 data-areas（当前页作业区 JSON，含 boundary_json 与中心点，
// 以及 areas() 补充的 subs / points / progress；队员只拿到自己的任务数据）。
// 坐标约定：boundary_json 里 rect 用 lat1/lng1/lat2/lng2，circle 圆心取 center_lat/center_lng，
// polygon 用 vertices[{lat,lng}]；统一 WGS84。
// CSP：script-src 'self'，不得内联脚本；本文件通过 defer 引入，DOM 已就绪。
// ============================================================
(function () {
  'use strict';

  var el = document.getElementById('areaListMap');
  if (!el || typeof L === 'undefined') return;

  var areas = [];
  try {
    areas = JSON.parse(el.getAttribute('data-areas') || '[]');
    if (!Array.isArray(areas)) areas = [];
  } catch (e) {
    areas = [];
  }

  // 计划点颜色：与任务状态保持一致（与 field.jsp 的状态中文一致）
  var STATE_COLOR = {
    DRAFT: '#6f7f74', ASSIGNED: '#1f5c99', PENDING_START: '#2f6f4f',
    ACTIVE: '#b07d2b', SUBMITTED: '#7b5ea7', DONE: '#2a5c3d',
    RETURNED: '#c0392b', REJECTED: '#c0392b', CANCELLED: '#8a8f8c'
  };

  // 默认视野：校园林地（与种子数据一致）
  var map = L.map(el, { center: [40.0020, 116.3388], zoom: 16, zoomControl: true });

  // 本地经纬网格底图（不加载在线瓦片：断网可用、避免 GCJ02 偏移）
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

  /** 解析 boundary_json（字符串或对象）并转成统一形状。 */
  function parseBoundary(raw) {
    if (!raw) return null;
    try {
      return typeof raw === 'string' ? JSON.parse(raw) : raw;
    } catch (e) {
      return null;
    }
  }

  /**
   * 画一个边界（rect/circle/polygon）。
   * @returns {L.Layer|null} 画出的图层（用于绑定弹窗），bounds 由调用方自行收集
   */
  function drawBoundary(b, centerLat, centerLng, style) {
    if (!b || !b.type) return null;
    if (b.type === 'rect') {
      var sw = [Math.min(Number(b.lat1), Number(b.lat2)), Math.min(Number(b.lng1), Number(b.lng2))];
      var ne = [Math.max(Number(b.lat1), Number(b.lat2)), Math.max(Number(b.lng1), Number(b.lng2))];
      if (!isFinite(sw[0]) || !isFinite(sw[1]) || !isFinite(ne[0]) || !isFinite(ne[1])) return null;
      return L.rectangle([sw, ne], style).addTo(map);
    }
    if (b.type === 'circle') {
      var cl = Number(centerLat), cg = Number(centerLng);
      if (!isFinite(cl) || !isFinite(cg) || !(Number(b.radius) > 0)) return null;
      return L.circle([cl, cg], {
        radius: Number(b.radius), color: style.color, weight: style.weight,
        fillOpacity: style.fillOpacity, dashArray: style.dashArray
      }).addTo(map);
    }
    if (b.type === 'polygon' && Array.isArray(b.vertices)) {
      var pts = b.vertices.map(function (v) { return [Number(v.lat), Number(v.lng)]; });
      if (pts.length < 3) return null;
      return L.polygon(pts, style).addTo(map);
    }
    return null;
  }

  /** 把边界的顶点/包围盒加入 bounds 数组，保证 fitBounds 能看到全部内容。 */
  function collectBounds(b, centerLat, centerLng, out) {
    if (!b || !b.type) return;
    if (b.type === 'rect') {
      out.push([Math.min(Number(b.lat1), Number(b.lat2)), Math.min(Number(b.lng1), Number(b.lng2))]);
      out.push([Math.max(Number(b.lat1), Number(b.lat2)), Math.max(Number(b.lng1), Number(b.lng2))]);
    } else if (b.type === 'circle') {
      var cl = Number(centerLat), cg = Number(centerLng);
      if (isFinite(cl) && isFinite(cg) && Number(b.radius) > 0) {
        out.push([cl, cg]);
      }
    } else if (b.type === 'polygon' && Array.isArray(b.vertices)) {
      for (var i = 0; i < b.vertices.length; i++) {
        var v = b.vertices[i];
        var la = Number(v.lat), lo = Number(v.lng);
        if (isFinite(la) && isFinite(lo)) out.push([la, lo]);
      }
    }
  }

  /** 弹窗里的一行「标签：值」，用 textContent 避免 XSS。 */
  function line(parent, label, value) {
    var div = document.createElement('div');
    div.className = 'meta';
    var b = document.createElement('strong');
    b.textContent = label + '：';
    div.appendChild(b);
    div.appendChild(document.createTextNode(String(value)));
    parent.appendChild(div);
  }

  /** 作业区弹窗：名称 + 状态/版本/分区/任务 + 任务进度与样本。 */
  function buildPopup(a) {
    var tip = document.createElement('div');
    var title = document.createElement('strong');
    title.textContent = a.name || '作业区';
    tip.appendChild(title);
    var active = a.state_code === 'ACTIVE';
    var meta = document.createElement('div');
    meta.className = 'meta';
    meta.textContent = (active ? '启用' : '停用') + ' · 版本 v' + (a.version || 1) +
      ' · 分区 ' + (a.sub_count || 0) + ' 个 · 任务 ' + (a.task_count || 0) + ' 项';
    tip.appendChild(meta);
    var p = a.progress || {};
    line(tip, '计划点', (p.points_total || 0) + ' 个');
    line(tip, '已采集', (p.visited || 0) + ' 个（已核验 ' + (p.verified || 0) + ' 个）');
    line(tip, '关联样本', (p.samples || 0) + ' 份 · 照片 ' + (p.photos || 0) + ' 张');
    line(tip, '待鉴定', (p.pending || 0) + ' 份 · 已完成任务 ' + (p.done || 0) + ' 项');
    return tip;
  }

  var bounds = [];
  for (var i = 0; i < areas.length; i++) {
    var a = areas[i];
    var b = parseBoundary(a.boundary_json);
    if (!b || !b.type) continue;
    var active = a.state_code === 'ACTIVE';
    var style = {
      color: active ? '#2f6f4f' : '#9a6b2f',
      weight: 2,
      fillOpacity: active ? 0.12 : 0.06,
      dashArray: active ? null : '5 4'
    };
    var layer = drawBoundary(b, a.center_lat, a.center_lng, style);
    collectBounds(b, a.center_lat, a.center_lng, bounds);
    if (layer) {
      layer.bindPopup(buildPopup(a));
      layer.bindTooltip(a.name || '作业区', { sticky: true });
    }

    // 分区边界：细虚线，颜色比父区浅；弹窗显示分区名/编号/状态/版本
    var subs = a.subs || [];
    for (var s = 0; s < subs.length; s++) {
      var sub = subs[s];
      var sb = parseBoundary(sub.boundary_json);
      if (!sb || !sb.type) continue;
      var subStyle = {
        color: sub.state_code === 'ACTIVE' ? '#7d9c88' : '#9a6b2f',
        weight: 1,
        fillOpacity: 0.03,
        dashArray: '3 4'
      };
      var subLayer = drawBoundary(sb, a.center_lat, a.center_lng, subStyle);
      if (subLayer) {
        subLayer.bindTooltip((sub.name || '分区') + '（' + (sub.code || '') + '）', { sticky: true });
        (function (sub, activeArea) {
          var tip = document.createElement('div');
          var t = document.createElement('strong');
          t.textContent = (sub.name || '分区') + '（' + (sub.code || '') + '）';
          tip.appendChild(t);
          line(tip, '父作业区', activeArea.name || '');
          line(tip, '状态', sub.state_code === 'ACTIVE' ? '启用' : '停用');
          line(tip, '版本', 'v' + (sub.version || 1));
          line(tip, '负责人', sub.manager_name || '默认同父作业区');
          subLayer.bindPopup(tip);
        })(sub, a);
      }
    }

    // 计划点位：按任务状态着色，弹窗显示点位标签、所属任务与状态
    var points = a.points || [];
    for (var k = 0; k < points.length; k++) {
      var pt = points[k];
      var pla = Number(pt.lat), plo = Number(pt.lng);
      if (!isFinite(pla) || !isFinite(plo)) continue;
      var color = STATE_COLOR[pt.state_code] || '#1f5c99';
      L.circleMarker([pla, plo], {
        radius: 4, color: color, fillColor: color, fillOpacity: 0.9
      }).addTo(map).bindTooltip('计划点：' + (pt.label || '') + ' · ' + (pt.title || '')).bindPopup(
        (function (pt) {
          var tip = document.createElement('div');
          var t = document.createElement('strong');
          t.textContent = '计划点：' + (pt.label || '');
          tip.appendChild(t);
          line(tip, '所属任务', pt.title || '');
          line(tip, '任务状态', pt.state_code || '');
          return tip;
        })(pt)
      );
      // 点位也纳入 bounds，保证首次打开地图时计划点都在视野内
      bounds.push([pla, plo]);
    }
  }
  if (bounds.length >= 2) {
    map.fitBounds(L.latLngBounds(bounds), { padding: [24, 24], maxZoom: 17 });
  } else if (bounds.length === 1) {
    map.setView(bounds[0], 16);
  }
})();
