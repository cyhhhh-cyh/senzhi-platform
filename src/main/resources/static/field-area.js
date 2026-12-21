// ============================================================
// 作业区与分区页面：地图选点 + 按边界类型切换表单字段 + 编辑/拖拽
// ============================================================
// 这个文件负责：
//   ① sync()             —— 按「边界类型」下拉框，只显示要填的那组输入框
//   ② 地图点击取点        —— 点地图取经纬度，自动填进当前表单
//   ③ 编辑模式回填        —— 读 #areaEditData 的 JSON，还原类型与坐标、重画边界
//   ④ 可拖拽控制点        —— 矩形两角 / 圆心 / 多边形顶点，拖动时双向同步输入框
//   ⑤ 清零语义            —— 清空绘制只清草稿；重置坐标才清坐标输入
//
// 为什么合成一个文件：两个表单（作业区/分区）共用同一套切换逻辑和同一张地图，
// 拆开会让「当前点的是哪个表单」这个状态散落在两个文件里，容易乱。
//
// CSP 限制（BrowserHeaders.java）：script-src 'self'
//   → 不能写内联 <script>，不能写 onclick=""
//   → 所有事件都必须在 JS 里用 addEventListener / L.bind 绑定
//   → 本文件必须是外部文件（这就是它存在的原因之一）
//
// 坐标顺序坑（05 文档点名）：
//   Leaflet 的 L.latLng(lat, lng) 是「纬度在前」
//   GeoJSON 规范是 [lng, lat]（经度在前）
//   本文件统一按 lat, lng 处理；读 boundary_json 时按字段名取，避免顺序搞反。
//
// 写成 IIFE（立即执行函数）：避免 sync / map 这些名字污染全局，
// 也防止和 site-actions.js、community.js 撞名。
(function () {
  'use strict';

  // 地图默认视野：校园林地中心（与种子数据 area-forest 一致）
  var CAMPUS_LAT = 40.0020;
  var CAMPUS_LNG = 116.3388;
  var AREA_ZOOM = 16;

  // 会参与「画草稿」的表单字段：只监听这些字段，改名称/生境时不动地图。
  var COORD_FIELDS = ['lat1', 'lng1', 'lat2', 'lng2', 'radius', 'vertices',
    'centerLat', 'centerLng'];

  // 草稿相关图层统一放一个图层组：清空只需 clearLayers()
  var draftGroup = null;
  var draftShape = null;
  // 参考层：另一张表单的临时几何（建分区时左栏作业区尚未保存的边界）。
  // 不能放进 draftGroup，因为切换表单时 redrawFromForm 会清空 draftGroup；
  // 单独一层才能在当前草稿清空后仍把父区草稿画成灰绿虚线，避免「刚画的作业区不见了」。
  var refGroup = null;
  var mapRef = null;
  // 当前草稿的控制点（矩形两角 / 圆心 / 多边形顶点）。
  // 单独记数组是因为清空草稿、首尾闭合同步、拖拽后重画都要遍历它们。
  var dragMarkers = [];
  // 最近一次聚焦/输入/点击的表单：地图点击填给谁、输入框改动重画哪张表单，都以它为准。
  var currentForm = null;
  // 编辑模式状态：编辑时从 #areaEditData 读出的作业区 JSON，新建时为 null。
  var editState = null;
  // 编辑分区模式状态：从 #subEditData 读出的分区 JSON，新建时为 null。
  var editSubState = null;
  // 表单 focusin/mousedown 触发 panTo 的节流记录：
  // 一次点击同时触发 mousedown 和 focusin，不节流会连续 pan 两次。
  var lastPanForm = null;
  var lastPanAt = 0;
  // 拖拽控制点后浏览器还会补一个 click，这个标志用来吃掉那一次地图点击，
  // 否则「拖完矩形角点」会立刻被当成「在地图上取第一个点」，把刚拖好的坐标清掉。
  var suppressMapClick = false;
  // 拖拽过程中禁止「输入框变化 → 重画草稿」：
  // applyHandleMarker 会把坐标写回输入框，从而触发 input 事件；
  // 若不拦住，150ms 防抖后的 redrawFromForm 会 clearLayers() 删掉用户正拖着的 marker，
  // 拖拽立即中断。
  var dragInProgress = false;
  var inputSyncTimer = null;
  // 拖拽控制点的图标只建一次，避免每次重画都生成新对象
  var handleIconCache = null;

  // 绘制状态。points 只在多边形时有意义，按 [lat, lng] 存，和 textarea 的有效行一一对应。
  var state = { mode: 'free', target: 'area', points: [] };

  // ------------------------------------------------------------
  // 一、工具函数
  // ------------------------------------------------------------
  function field(form, name) {
    return form ? form.querySelector('[name="' + name + '"]') : null;
  }

  /** 从表单里找边界类型下拉框：优先 name="type"，找不到再用旧 id 兜底。 */
  function typeSelect(form) {
    if (!form) return null;
    var sel = form.querySelector('select[name="type"]');
    if (sel) return sel;
    return document.getElementById(form.id === 'subareaForm' ? 'subType' : 'boundaryType');
  }

  function typeOf(form) {
    var sel = typeSelect(form);
    return sel ? sel.value : '';
  }

  function hintIdFor(form) {
    return (form && form.id === 'subareaForm') ? 'subHint' : 'areaHint';
  }

  function hintsFor(form) {
    return (form && form.id === 'subareaForm') ? SUB_HINTS : HINTS;
  }

  /** 读一个数字输入框；空串或非数字返回 null。 */
  function readNum(el) {
    if (!el || typeof el.value !== 'string') return null;
    var txt = el.value.trim();
    if (!txt) return null;
    var n = Number(txt);
    return isFinite(n) ? n : null;
  }

  /** 校验经纬度范围。Leaflet 对越界纬度会直接抛错，输入到一半也不能让地图崩。 */
  function isValidLatLng(lat, lng) {
    // 必须显式检查 typeof：isFinite(null) 在 JS 里是 true（Number(null)===0），
    // 只写 isFinite 会把「空输入框」当成 (0, 0) 画到几内亚湾去。
    return typeof lat === 'number' && typeof lng === 'number' &&
      isFinite(lat) && isFinite(lng) &&
      lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180;
  }

  /** 由纬经度两个输入框读出一个有效点；任一无效返回 null。 */
  function readPoint(latEl, lngEl) {
    var la = readNum(latEl);
    var lo = readNum(lngEl);
    if (la === null || lo === null || !isValidLatLng(la, lo)) return null;
    return [la, lo];
  }

  /** 统一保留 6 位小数，写进输入框和 textarea 时都用它。 */
  function fmt6(n) {
    var v = Number(n);
    return isFinite(v) ? v.toFixed(6) : '';
  }

  /** 把坐标值转成输入框文本；保留原精度，避免编辑回填时把 40.002 变成 40.002000。 */
  function coordText(v) {
    if (v === null || v === undefined) return null;
    var n = Number(v);
    return isFinite(n) ? String(n) : null;
  }

  function pick(data, a, b) {
    if (!data) return undefined;
    if (data[a] !== undefined && data[a] !== null) return data[a];
    return data[b];
  }

  /** 表单字段存在才赋值：JSP 里新加的字段不一定每个页面都有，缺了也不能报错。 */
  function setField(form, name, value) {
    if (!form || value === null || value === undefined) return;
    var el = field(form, name);
    if (el) el.value = String(value);
  }

  function writeInput(form, name, value) {
    var el = field(form, name);
    if (el) el.value = value;
  }

  function attrNumber(el, name) {
    if (!el) return null;
    var raw = el.getAttribute(name);
    if (raw === null || String(raw).trim() === '') return null;
    var n = Number(raw);
    return isFinite(n) ? n : null;
  }

  // ------------------------------------------------------------
  // 二、按边界类型切换字段显隐
  // ------------------------------------------------------------
  // 三种边界形状的参数完全不同：
  //   矩形   → 需要 4 个数（两个对角点的纬经度）
  //   圆形   → 需要 1 个数（半径），圆心复用「中心点」两个框
  //   多边形 → 需要一串顶点（每行一个纬经度）
  // 三组同时显示用户会不知道填哪组，所以按类型动态显隐。
  //
  // 两个动作必须一起做，缺一个就出 bug：
  //   ① 控制显示/隐藏（style.display）
  //   ② 同步取消/恢复 required
  // 为什么 ② 必须做：浏览器校验 required 时，对「隐藏但仍带 required」
  // 的输入框一样会拦截提交并提示「请填写此字段」，但用户看不到那个框，就卡死。
  var HINTS = {
    rect: '填两个对角点即可（中心点会按边界自动算出，也可手动修改），或直接在地图上点两次取对角点。',
    circle: '填圆心（中心点两个框）和半径即可，也可以在图上点圆心。',
    polygon: '每行一个顶点，首尾须闭合；中心点会按边界自动算出，也可手动修改；也可以在地图上连续点选顶点。'
  };
  var SUB_HINTS = {
    rect: '分区用矩形最快：在地图上点两次分别取两个对角点。',
    polygon: '在地图上连续点选顶点，会自动追加到下面的文本框。'
  };

  /**
   * 按当前类型同步字段显隐与 required。
   * @param {HTMLSelectElement} select 边界类型下拉框
   * @param {HTMLFormElement} form    要在其内部查找 data-group 的表单
   * @param {HTMLElement|null} hint   提示文字容器，null 表示不需要
   * @param {Object} hints            该表单对应的提示文案表
   */
  function sync(select, form, hint, hints) {
    var type = select.value;
    var groups = form.querySelectorAll('[data-group]');
    for (var i = 0; i < groups.length; i++) {
      var g = groups[i];
      var kind = g.getAttribute('data-group');
      // always 组永远显示（中心点那一组）；其余组只有和当前类型相同才显示
      var show = (kind === 'always') || (kind === type);
      // 空字符串表示恢复默认（继承 CSS），比写死 'block' 安全：
      // 原元素可能是 flex 或 grid，写死 block 会破坏布局
      g.style.display = show ? '' : 'none';

      var fields = g.querySelectorAll('input, textarea, select');
      for (var j = 0; j < fields.length; j++) {
        var f = fields[j];
        if (!show) {
          // 隐藏了就必须取消 required，否则提交时被浏览器拦住却看不到输入框
          f.required = false;
        } else if (f.dataset.keepRequired === '1') {
          // 该字段在 HTML 里本来就写了 required：显示时恢复必填
          f.required = true;
        }
      }
    }
    if (hint) hint.textContent = hints[type] || '';
  }

  /**
   * 把「原本就该必填」的字段标记出来。
   *
   * 思路：页面刚加载时，HTML 里写了 required 的字段就是业务上的必填项。
   * 先扫一遍记下它们，之后 sync() 切换类型时据此恢复 required。
   * 这样以后新增字段只要在 HTML 写 required 就够了，不用回来改 JS。
   */
  function markRequired(form) {
    var all = form.querySelectorAll('[required]');
    for (var i = 0; i < all.length; i++) {
      all[i].dataset.keepRequired = '1';
    }
  }

  /**
   * 绑定一个表单的类型切换：变化时 sync 显隐、清掉草稿但不删输入框里的坐标。
   *
   * 为什么切类型不清输入：用户可能只是想换个形状描述同一块地，
   * 先把已输入的坐标留住，改完/点完地图后如果形状完整会自动重画。
   * （类型切换后本函数不主动重画，保持「清图层」的确定语义，避免手滑丢数据。）
   */
  function bindTypeSwitch(form) {
    if (!form) return;
    var sel = typeSelect(form);
    if (!sel) return;
    sel.addEventListener('change', function () {
      // 切换类型也算「当前操作这张表单」，之后点地图会填给它
      currentForm = form;
      sync(sel, form, document.getElementById(hintIdFor(form)), hintsFor(form));
      clearDraftOnly();
      syncCenterFromBoundary(form);
      var opt = sel.options[sel.selectedIndex];
      setHint('已切换为「' + (opt ? opt.text : '') + '」。' +
        (hintsFor(form)[sel.value] || '') +
        ' 表单里的经纬度保留不动；重新点地图或修改坐标即可重画。');
    });
    sync(sel, form, document.getElementById(hintIdFor(form)), hintsFor(form));
  }

  /** 两个表单的类型下拉框绑定（作业区：3 种；分区：2 种）。 */
  function initFormSwitching(areaForm, subForm) {
    bindTypeSwitch(areaForm);
    bindTypeSwitch(subForm);
  }

  // ============================================================
  // 三、地图
  // ============================================================
  // 底图方案：不加载在线瓦片（课程要求断网可演示、不依赖商业地图服务），
  // 改为在 Leaflet 上画一层「经纬网格」当底图，再加已有作业区的参考轮廓。
  //
  // 为什么仍然用 Leaflet 而不是自己写 canvas：
  //   Leaflet 提供成熟的缩放/平移/坐标换算/图层管理，
  //   点地图取经纬度只要一个 map.on('click') 回调，比手写省很多代码，
  //   而且它是课程要求里明确点名的技术栈（00 文档 4.1 节）。
  //
  // 为什么用「网格」而不是 OSM 瓦片：
  //   1) 离线可演示（断网也能画）
  //   2) 不依赖任何在线地图服务、不涉及坐标偏移（WGS84 直接用）
  //   3) 不需要额外下载几十 MB 的瓦片文件

  /** 主入口：等 DOM 就绪后初始化。 */
  function boot() {
    var mapEl = document.getElementById('areaMap');
    if (!mapEl) return; // 不是这个页面，直接退出

    var areaForm = document.getElementById('areaForm');
    var subForm = document.getElementById('subareaForm');
    currentForm = areaForm;

    // 编辑数据先读出来：即使 Leaflet 没加载，输入框也要能回填
    editState = readEditArea();
    // 编辑分区模式：由 EditSubData 或 hidden id 识别，回填类型与几何坐标（文字字段 JSP 已回填）
    editSubState = readEditSub();

    // 分区表单「选了父作业区」时，用 data-areas 里的中心/边界做定位；
    // 但即使 Leaflet 没加载，下面 initParentAreaFocus 也会安全跳过（它先判 map）。
    var areas = readAreas(mapEl);

    // 先记住哪些字段原本必填，再初始化表单切换
    if (areaForm) markRequired(areaForm);
    if (subForm) markRequired(subForm);
    if (areaForm && editState) fillEditForm(areaForm, editState);
    // 分区编辑：用 boundary_json 回填边界类型与坐标（父作业区只读展示，由 JSP 写好）
    if (subForm && editSubState) fillEditSubForm(subForm, editSubState);
    initFormSwitching(areaForm, subForm);

    // Leaflet 必须已加载；没加载就只保留手填功能，不报错
    if (typeof L === 'undefined') {
      setHint('地图组件未加载，请直接手工填写经纬度（表单仍可正常提交）。');
      return;
    }

    mapRef = initMap(mapEl, areas);
    draftGroup = L.layerGroup().addTo(mapRef);
    refGroup = L.layerGroup().addTo(mapRef);

    initMapToolbar(mapRef);
    initMapClick(mapRef, areaForm, subForm);
    initParentAreaFocus(mapRef, subForm, areas);
    initFormFocus(mapRef, areaForm, subForm);
    initFormInputSync(areaForm, subForm);
    bindGpsLocate(mapRef, areaForm, subForm);

    // 编辑模式：地图就绪后把边界画成可拖草稿，并定位到该作业区
    if (areaForm && editState) initEditMode(areaForm, mapRef);
    // 分区编辑：把分区边界画成可拖草稿并定位（文字字段 JSP 已回填）
    if (subForm && editSubState) initEditSubMode(subForm, mapRef);

    // 工具栏下方的小坐标读数：只在这里更新，不覆盖操作提示
    mapRef.on('mousemove', function (ev) {
      // 防御：地图尚未完成布局、或容器尺寸为 0 的瞬间，Leaflet 可能给出
      // 超出经纬度范围的值（实测见过 -752 这种经度）。这种读数展示给用户
      // 会让人以为坐标系坏了，所以超出范围就直接清空读数。
      var la = ev.latlng.lat, lo = ev.latlng.lng;
      if (!isFinite(la) || !isFinite(lo) || la < -90 || la > 90 || lo < -180 || lo > 180) {
        setCursor('');
        return;
      }
      setCursor('光标处：纬度 ' + la.toFixed(6) + '，经度 ' + lo.toFixed(6));
    });
    mapRef.on('mouseout', function () { setCursor(''); });
  }

  /** 从地图容器的 data-areas 读已有作业区数据（Jackson 序列化好的 JSON）。 */
  function readAreas(el) {
    var raw = el.getAttribute('data-areas');
    if (!raw) return [];
    try {
      var list = JSON.parse(raw);
      return Array.isArray(list) ? list : [];
    } catch (e) {
      // JSON 坏掉不应该让整页功能失效，退化成"没有参考轮廓"
      return [];
    }
  }

  /**
   * 建地图 + 网格底图 + 已有作业区轮廓。
   * @returns {L.Map}
   */
  function initMap(el, areas) {
    var map = L.map(el, {
      center: [CAMPUS_LAT, CAMPUS_LNG],
      zoom: AREA_ZOOM,
      zoomControl: true,
      attributionControl: true
    });

    // ---- 底图：经纬网格 ----
    // 自定义 GridLayer：每块瓦片就是一块画了网格的 canvas。
    // 用 L.GridLayer.extend 定义类，再 new 一个实例 addTo(map)。
    // 注意：L.GridLayer.extend({...}) 返回的是构造函数，不是实例，
    // 所以必须 new 一次（直接 .addTo 会报错）。
    var Grid = L.GridLayer.extend({
      createTile: function () {
        var tile = document.createElement('canvas');
        var size = this.getTileSize();
        tile.width = size.x;
        tile.height = size.y;
        var ctx = tile.getContext('2d');
        // 浅绿底色 + 细网格线，和全站配色（--forest / --mist）协调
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

    // 底图声明（attribution）：写清楚没有用在线地图服务，答辩/合规都能看到。
    // 为什么不用高德/百度/OSM 的在线瓦片，有三条硬理由（答辩可以直接照这段讲）：
    //   ① 任务书第 105 行：「可采用本地底图、带坐标的区域轮廓或点位地图，
    //      不强制购买地图服务」——本页面用的正是「带坐标的区域轮廓」这一种。
    //   ② 国内的在线瓦片是 GCJ-02 加密坐标，本项目数据是 WGS84，
    //      两者混用会让点位整体偏移约 500 米（任务书第 242 行要求统一 WGS84）。
    //   ③ 演示环境要求断网可跑（任务书「拔网线刷新首页，样式不乱」），
    //      在线瓦片一断网就是白板，反而演示不了。
    L.control.attribution({ prefix: false })
      .addTo(map)
      .addAttribution('底图：本地经纬网格（离线可用）· 区域轮廓绘制 · 坐标系 WGS84');

    // ---- 已有作业区轮廓：虚线描边 + 极淡填充，当参考 ----
    // 目的是让用户知道"这块地已经被划走了"，避免重复画同一个区域。
    // 注意 areas() 返回的 Map 键是 SQL 列名（center_lat / boundary_json），
    // 不是 Java 驼峰属性名——Jackson 序列化 Map 时键名原样保留。
    for (var i = 0; i < areas.length; i++) {
      var a = areas[i];
      // 正在编辑的那块地会单独画成可拖草稿，参考层里跳过它，避免两套线重叠。
      if (editState && editState.id !== undefined && editState.id !== null &&
        String(a.id) === String(editState.id)) {
        continue;
      }
      var shape = boundaryToShape(a.boundary_json, a.center_lat, a.center_lng);
      if (!shape) continue;
      var layer = drawShape(map, shape, {
        color: '#244b3c', weight: 2, fillOpacity: 0.06, dashArray: '6 4'
      });
      if (layer) {
        layer.bindTooltip(a.name || '已有作业区', { sticky: true });
      }
    }

    return map;
  }

  /** 解析 boundary_json：允许传字符串或已经解析好的对象。 */
  function parseBoundary(raw) {
    if (!raw) return null;
    var b;
    try {
      b = typeof raw === 'string' ? JSON.parse(raw) : raw;
    } catch (e) {
      return null;
    }
    return (b && b.type) ? b : null;
  }

  /** 把 boundary_json 转成「形状描述」，供 drawShape 画图。 */
  function boundaryToShape(json, centerLat, centerLng) {
    var b = parseBoundary(json);
    if (!b) return null;

    if (b.type === 'rect') {
      // 矩形：两个对角点 → 补出西南/东北两个角
      var la1 = Number(b.lat1), lo1 = Number(b.lng1);
      var la2 = Number(b.lat2), lo2 = Number(b.lng2);
      if (!isValidLatLng(la1, lo1) || !isValidLatLng(la2, lo2)) return null;
      return {
        kind: 'rect',
        sw: [Math.min(la1, la2), Math.min(lo1, lo2)],
        ne: [Math.max(la1, la2), Math.max(lo1, lo2)]
      };
    }
    if (b.type === 'circle') {
      // 圆形：圆心 + 半径（米）→ Leaflet 的 circle
      var r = Number(b.radius);
      var cLa = Number(centerLat), cLo = Number(centerLng);
      if (!isFinite(r) || r <= 0 || !isValidLatLng(cLa, cLo)) return null;
      return {
        kind: 'circle',
        center: [cLa, cLo],
        radius: r
      };
    }
    if (b.type === 'polygon' && Array.isArray(b.vertices)) {
      // 多边形：顶点数组。本项目 boundary_json 存的是 {lat, lng} 对象，
      // 按字段名取就不会和 GeoJSON 的 [lng, lat] 顺序搞反。
      var pts = b.vertices.map(function (v) {
        return [Number(v.lat), Number(v.lng)];
      }).filter(function (p) {
        return isValidLatLng(p[0], p[1]);
      });
      if (pts.length < 3) return null;
      return { kind: 'polygon', points: pts };
    }
    return null;
  }

  /**
   * 按形状描述画到地图上，返回图层（方便后续绑定提示）。
   * @param {L.Map} map
   * @param {Object} shape
   * @param {Object} style
   * @param {L.LayerGroup} group 可选：不给就画到 map 上，草稿会传 draftGroup
   */
  function drawShape(map, shape, style, group) {
    var opts = style || { color: '#244b3c', weight: 2, fillOpacity: 0.06 };
    var target = group || map;
    if (shape.kind === 'rect') {
      return L.rectangle([shape.sw, shape.ne], opts).addTo(target);
    }
    if (shape.kind === 'circle') {
      // 保持 ES5 写法：手动复制样式，再补上 radius，不用 Object.assign
      var cOpts = {};
      for (var k in opts) {
        if (Object.prototype.hasOwnProperty.call(opts, k)) cOpts[k] = opts[k];
      }
      cOpts.radius = shape.radius;
      return L.circle(shape.center, cOpts).addTo(target);
    }
    if (shape.kind === 'polygon') {
      return L.polygon(shape.points, opts).addTo(target);
    }
    return null;
  }

  // ============================================================
  // 四、从表单读草稿 / 重画 / 可拖控制点
  // ============================================================
  /** 矩形两个对角点：各自可能没填完，所以分开返回。 */
  function readRectPoints(form) {
    return {
      p1: readPoint(field(form, 'lat1'), field(form, 'lng1')),
      p2: readPoint(field(form, 'lat2'), field(form, 'lng2'))
    };
  }

  /** 圆心 + 半径（半径缺失时用 300 米做预览）。圆心无效返回 null。 */
  function readCircle(form) {
    var la = readNum(field(form, 'centerLat'));
    var lo = readNum(field(form, 'centerLng'));
    if (!isValidLatLng(la, lo)) return null;
    var r = readNum(field(form, 'radius'));
    if (!r || r <= 0) r = 300;
    return { center: [la, lo], radius: r };
  }

  function verticesText(form) {
    var ta = field(form, 'vertices');
    return ta ? ta.value : '';
  }

  /**
   * 解析多边形的文本框：每行「纬度,经度」，空行和写坏的行忽略。
   * 与后端 FieldApi 的解析口径一致（逗号/空白分隔取前两个数），
   * 额外过滤超出经纬度范围的值——Leaflet 遇到越界点会直接抛错。
   * 返回 [[lat, lng], ...]。
   */
  function parseVertices(text) {
    var out = [];
    var lines = String(text || '').split(/\r?\n/);
    for (var i = 0; i < lines.length; i++) {
      var parts = lines[i].trim().split(/[\s,，]+/);
      if (parts.length < 2) continue;
      var la = Number(parts[0]);
      var lo = Number(parts[1]);
      if (isValidLatLng(la, lo)) out.push([la, lo]);
    }
    return out;
  }

  /** 把顶点数组写成 textarea 文本，每行 lat,lng 保留 6 位小数。 */
  function verticesTextOf(points) {
    var lines = [];
    for (var i = 0; i < points.length; i++) {
      lines.push(fmt6(points[i][0]) + ',' + fmt6(points[i][1]));
    }
    return lines.join('\n');
  }

  /** 多边形是否首尾闭合：与后端 FieldApi 一致，容差 1e-9。 */
  function isClosed(points) {
    if (!points || points.length < 2) return false;
    var a = points[0];
    var b = points[points.length - 1];
    return Math.abs(a[0] - b[0]) <= 1e-9 && Math.abs(a[1] - b[1]) <= 1e-9;
  }

  function findVertexMarker(index) {
    for (var i = 0; i < dragMarkers.length; i++) {
      var ref = dragMarkers[i]._areaRef;
      if (ref && ref.role === 'vertex' && ref.index === index) return dragMarkers[i];
    }
    return null;
  }

  /**
   * 由表单当前输入构造形状；不完整（如矩形只填一个角）返回 null。
   * 画草稿和定位都用它，保证「地图上画的就是表单里填的」。
   */
  function shapeFromForm(form) {
    if (!form) return null;
    var type = typeOf(form);
    if (type === 'rect') {
      var rp = readRectPoints(form);
      if (!rp.p1 || !rp.p2) return null;
      return {
        kind: 'rect',
        sw: [Math.min(rp.p1[0], rp.p2[0]), Math.min(rp.p1[1], rp.p2[1])],
        ne: [Math.max(rp.p1[0], rp.p2[0]), Math.max(rp.p1[1], rp.p2[1])]
      };
    }
    if (type === 'circle') {
      var c = readCircle(form);
      if (!c) return null;
      return { kind: 'circle', center: c.center, radius: c.radius };
    }
    if (type === 'polygon') {
      var pts = parseVertices(verticesText(form));
      if (pts.length < 3) return null;
      return { kind: 'polygon', points: pts };
    }
    return null;
  }

  /** 控制点图标：用 divIcon 自绘，不依赖 Leaflet 的 marker-icon.png 图片。 */
  function handleIcon() {
    if (handleIconCache) return handleIconCache;
    // 具体样式在 field-area.css 的 .leaflet-area-handle-dot 里：
    // 不写行内 style，避免 page CSP 的 style-src 收紧时拖拽手柄没了外观。
    // 16px 图标里放 16px 圆点（12px + 2px 边框 × 2），anchor 取中心点 (8,8)。
    handleIconCache = L.divIcon({
      className: 'leaflet-area-handle',
      html: '<span class="leaflet-area-handle-dot"></span>',
      iconSize: [16, 16],
      iconAnchor: [8, 8]
    });
    return handleIconCache;
  }

  /**
   * 给当前表单加一个可拖的控制点。
   * 用 L.marker（Leaflet 里只有 Marker 支持 draggable；CircleMarker/Polygon 是 Path，
   * 不能拖），拖动后自己改输入框和草稿图形，实现双向同步。
   */
  function addHandle(form, role, index, lat, lng) {
    var marker = L.marker([lat, lng], {
      draggable: true,
      // 点手柄不能触发地图的 click，否则「点一下手柄」会当成在地图上取点
      bubblingMouseEvents: false,
      icon: handleIcon()
    }).addTo(draftGroup);
    // 把归属信息挂在 marker 上：drag 事件里要据此决定改哪个字段
    marker._areaRef = { form: form, role: role, index: index };
    marker.on('dragstart', function () {
      currentForm = form;
      // 拖动期间禁止输入同步重画（见 dragInProgress 注释），
      // 并清掉可能已在排队的重画定时器
      dragInProgress = true;
      if (inputSyncTimer) {
        clearTimeout(inputSyncTimer);
        inputSyncTimer = null;
      }
      // 拖完会冒出一次 click，见 suppressMapClick 的注释
      suppressMapClick = true;
    });
    marker.on('drag', function () { applyHandleMarker(marker); });
    marker.on('dragend', function () {
      onHandleDragEnd(marker);
      // 给足够时间让 mouseup 后的那一下 click 被吃掉；之后自动恢复普通点击
      setTimeout(function () { suppressMapClick = false; }, 250);
      dragInProgress = false;
    });
    dragMarkers.push(marker);
    return marker;
  }

  /**
   * 把 marker 当前位置写回表单并更新草稿图形。
   * drag 过程中会连续调用，因此这里只做增量更新，不重建 marker
   * （拖动中重建会卸载正在拖的那个 marker，Leaflet 的拖拽就断了）。
   */
  function applyHandleMarker(marker) {
    var ref = marker && marker._areaRef;
    if (!ref || !ref.form) return;
    var form = ref.form;
    var ll = marker.getLatLng();
    var la = ll.lat, lo = ll.lng;
    if (!isValidLatLng(la, lo)) return;

    if (ref.role === 'rect') {
      if (ref.index === 0) {
        writeInput(form, 'lat1', fmt6(la));
        writeInput(form, 'lng1', fmt6(lo));
      } else {
        writeInput(form, 'lat2', fmt6(la));
        writeInput(form, 'lng2', fmt6(lo));
      }
      var rp = readRectPoints(form);
      if (rp.p1 && rp.p2) {
        var sw = [Math.min(rp.p1[0], rp.p2[0]), Math.min(rp.p1[1], rp.p2[1])];
        var ne = [Math.max(rp.p1[0], rp.p2[0]), Math.max(rp.p1[1], rp.p2[1])];
        if (draftShape && draftShape.setBounds) {
          draftShape.setBounds(L.latLngBounds(sw, ne));
        }
      }
      syncCenterFromBoundary(form);
      return;
    }

    if (ref.role === 'circle') {
      writeInput(form, 'centerLat', fmt6(la));
      writeInput(form, 'centerLng', fmt6(lo));
      form._centerAuto = null;
      if (draftShape && draftShape.setLatLng) draftShape.setLatLng([la, lo]);
      return;
    }

    if (ref.role === 'vertex') {
      var pts = state.points;
      if (!pts || ref.index < 0 || ref.index >= pts.length) return;
      // 必须在新坐标写入之前判断「原本是否闭合」：
      // 先改 pts[ref.index] 会让首尾变得不相等，之后 isClosed() 永远为 false，
      // 联动就失效了。
      var wasClosed = isClosed(pts);
      pts[ref.index] = [la, lo];
      // 闭合多边形的首尾是同一个点：拖任意一端，另一端和 marker 一起动，
      // 否则一松手就变成「不闭合」，保存时被后端拒绝。
      if (wasClosed) {
        var other = -1;
        if (ref.index === 0) other = pts.length - 1;
        else if (ref.index === pts.length - 1) other = 0;
        if (other >= 0) {
          pts[other] = [la, lo];
          var otherMarker = findVertexMarker(other);
          if (otherMarker) otherMarker.setLatLng([la, lo]);
        }
      }
      if (draftShape && draftShape.setLatLngs) draftShape.setLatLngs(pts);
      // 文本域每行 lat,lng，保留 6 位小数；拖顶点后整份重写，
      // 免得出现「地图上动了、框里没动」的不一致。
      writeInput(form, 'vertices', verticesTextOf(pts));
      syncCenterFromBoundary(form);
    }
  }

  /** 松手：再同步一次（确保最终位置落进输入框），并给出提示。 */
  function onHandleDragEnd(marker) {
    applyHandleMarker(marker);
    var ref = marker && marker._areaRef;
    var role = ref ? ref.role : '';
    if (role === 'vertex') {
      setHint('已移动多边形顶点（首尾闭合点会联动）；保存时以后端校验为准。');
    } else if (role === 'circle') {
      setHint('已移动圆心；半径可在表单里修改。');
    } else {
      setHint('已移动矩形对角点；保存时以后端校验为准。');
    }
  }

  /**
   * 按表单输入重画草稿：图形 + 全部控制点。
   * 输入框改动、地图取点、编辑模式初始化都走这里，保证只有一套绘制逻辑。
   * 不写任何输入框——用户正在打字/选点时不能被反向覆盖。
   */
  function redrawFromForm(form) {
    if (!draftGroup) return;
    clearDraftOnly();
    drawParentDraftRef(form);
    if (!form) return;
    var type = typeOf(form);

    if (type === 'rect') {
      var rp = readRectPoints(form);
      if (rp.p1) addHandle(form, 'rect', 0, rp.p1[0], rp.p1[1]);
      if (rp.p2) addHandle(form, 'rect', 1, rp.p2[0], rp.p2[1]);
      if (rp.p1 && rp.p2) {
        var sw = [Math.min(rp.p1[0], rp.p2[0]), Math.min(rp.p1[1], rp.p2[1])];
        var ne = [Math.max(rp.p1[0], rp.p2[0]), Math.max(rp.p1[1], rp.p2[1])];
        draftShape = L.rectangle([sw, ne], {
          color: '#2f6f4f', weight: 2, fillOpacity: 0.12
        }).addTo(draftGroup);
      }
      return;
    }

    if (type === 'circle') {
      var c = readCircle(form);
      if (!c) return;
      addHandle(form, 'circle', 0, c.center[0], c.center[1]);
      draftShape = L.circle(c.center, {
        radius: c.radius, color: '#2f6f4f', weight: 2, fillOpacity: 0.12
      }).addTo(draftGroup);
      return;
    }

    if (type === 'polygon') {
      var pts = parseVertices(verticesText(form));
      // state.points 必须和 textarea 的有效行一一对应，drag 里按下标写回
      state.points = pts;
      for (var i = 0; i < pts.length; i++) {
        addHandle(form, 'vertex', i, pts[i][0], pts[i][1]);
      }
      // 至少 2 个点才画折线（还没首尾闭合，形状只是预览；
      // 闭合是靠用户最后再点一次第一个顶点做到的）
      if (pts.length >= 2) {
        draftShape = L.polyline(pts, {
          color: '#2f6f4f', weight: 2
        }).addTo(draftGroup);
      }
    }
  }

  /**
   * 由当前边界算一个默认中心点：
   *   矩形   → 两个对角点的中点
   *   多边形 → 顶点外接矩形的中心（中心点只用于地图定位视野，不参与边界判断）
   *   圆形   → 不推算（圆心就是中心点本身，由用户在图上点或手填）
   * 分区表单没有中心点输入框，直接返回 null。
   */
  function boundaryCenter(form) {
    if (!form || !field(form, 'centerLat') || !field(form, 'centerLng')) return null;
    var type = typeOf(form);
    if (type === 'rect') {
      var rp = readRectPoints(form);
      if (!rp.p1 || !rp.p2) return null;
      return [(rp.p1[0] + rp.p2[0]) / 2, (rp.p1[1] + rp.p2[1]) / 2];
    }
    if (type === 'polygon') {
      var pts = parseVertices(verticesText(form));
      if (pts.length < 3) return null;
      var minLat = pts[0][0], maxLat = pts[0][0];
      var minLng = pts[0][1], maxLng = pts[0][1];
      for (var i = 1; i < pts.length; i++) {
        minLat = Math.min(minLat, pts[i][0]);
        maxLat = Math.max(maxLat, pts[i][0]);
        minLng = Math.min(minLng, pts[i][1]);
        maxLng = Math.max(maxLng, pts[i][1]);
      }
      return [(minLat + maxLat) / 2, (minLng + maxLng) / 2];
    }
    return null;
  }

  /**
   * 边界坐标变化后同步中心点。
   * 只有「中心点还是空的」或「中心点等于上次自动算出的值」才写回；
   * 用户手动改过中心点（form._centerAuto 为 null）时不覆盖，尊重手填值。
   */
  function syncCenterFromBoundary(form) {
    if (!form) return;
    var cla = field(form, 'centerLat');
    var clo = field(form, 'centerLng');
    if (!cla || !clo) return;
    var c = boundaryCenter(form);
    if (!c) return;
    var curLa = readNum(cla), curLo = readNum(clo);
    var auto = form._centerAuto;
    var untouched = (curLa === null && curLo === null) ||
      (auto && curLa !== null && curLo !== null &&
       fmt6(curLa) === fmt6(auto[0]) && fmt6(curLo) === fmt6(auto[1]));
    if (!untouched) return;
    cla.value = fmt6(c[0]);
    clo.value = fmt6(c[1]);
    form._centerAuto = c;
  }

  /** 编辑回填后：原中心点正好等于边界中心时按「自动中心」对待，拖边界时跟着更新。 */
  function markCenterAutoIfMatches(form) {
    if (!form) return;
    var c = boundaryCenter(form);
    var curLa = readNum(field(form, 'centerLat'));
    var curLo = readNum(field(form, 'centerLng'));
    if (c && curLa !== null && curLo !== null &&
        fmt6(curLa) === fmt6(c[0]) && fmt6(curLo) === fmt6(c[1])) {
      form._centerAuto = c;
    } else {
      form._centerAuto = null;
    }
  }

  /**
   * 在参考层画出「另一张表单」的临时几何，只显不编辑：
   *   - 正在建/改分区时，左栏作业区表单里尚未保存的边界会画成灰绿虚线；
   *   - 正在建/改作业区时，右栏分区的边界也照此显示，方便对照。
   * 为什么需要：分区表单聚焦或输入会触发 redrawFromForm(subForm)，原先唯一的
   * draftGroup 被清空后，左栏刚画的作业区草稿就从地图上消失了，用户会以为选错区，
   * 进而在父区之外画出越界分区。参考层不参与拖拽，保存仍以后端校验为准。
   */
  function drawParentDraftRef(form) {
    if (!refGroup || !mapRef) return;
    refGroup.clearLayers();
    var other = form && form.id === 'subareaForm'
      ? document.getElementById('areaForm')
      : document.getElementById('subareaForm');
    var shape = shapeFromForm(other);
    if (!shape) return;
    // 父区草稿用比当前草稿更淡的样式，避免和正在编辑的边界混淆。
    drawShape(mapRef, shape, {
      color: '#7d9c88', weight: 2, dashArray: '5 4', fillOpacity: 0.06
    }, refGroup);
  }

  /**
   * 清空另一张表单的参考草稿（不碰输入框）。
   * 新建分区后点击「清空绘制」时，清掉的是当前分区草稿；父区未保存草稿仍留在参考层，
   * 因为用户没说要清空作业区表单。
   */
  function clearRefOnly() {
    if (refGroup) refGroup.clearLayers();
  }

  /**
   * 兼容旧调用：保留 redrawPolygonDraft 这个名字。
   * 现在多边形顶点是「可拖 marker」，所以统一走 redrawFromForm：
   * 按当前表单（多边形）的真值重画折线与全部可拖顶点。
   */
  function redrawPolygonDraft() {
    redrawFromForm(currentForm || document.getElementById('areaForm'));
  }

  /**
   * 只清地图草稿：形状 + 控制点 + state.points。**不动表单输入**。
   * 用于「清空绘制」和「切换边界类型」。
   *
   * 注意 draftShape 必须先置 null 再 clearLayers()：
   * clearLayers() 只删图层组里的图层，不会把 draftShape 这个引用置空，
   * 留着它的话后续 setBounds/setRadius 会作用在已移除的图层上。
   */
  function clearDraftOnly() {
    draftShape = null;
    state.points = [];
    dragMarkers = [];
    if (draftGroup) draftGroup.clearLayers();
  }

  // 旧名字保留成别名：如果别的片段/测试仍调用 resetDraft，行为等同于清草稿。
  // 真正的「重置全部」是下面的 resetAll()。
  function resetDraft() {
    clearDraftOnly();
  }

  /**
   * 重置地图与坐标输入：清掉两张表单的 8 个坐标字段 + 草稿，
   * 但保留名称、生境、重点动植物、行政区划、分区编号、负责人、隐藏 id 等
   * 「文字/选择类」信息。这样「重画边界」不必重填整张表。
   */
  function resetAll() {
    var forms = [document.getElementById('areaForm'), document.getElementById('subareaForm')];
    for (var i = 0; i < forms.length; i++) {
      var form = forms[i];
      if (!form) continue;
      for (var j = 0; j < COORD_FIELDS.length; j++) {
        var els = form.querySelectorAll('[name="' + COORD_FIELDS[j] + '"]');
        for (var k = 0; k < els.length; k++) els[k].value = '';
      }
    }
    clearDraftOnly();
    setHint('已重置地图与坐标输入（名称、生境、负责人等文字信息保留）。');
  }

  // ============================================================
  // 五、编辑模式（和新建模式共用同一个页面、同一张表单、同一个 JS）
  // ============================================================
  //
  // 【第一步：先分清现在到底是“新建”还是“编辑”】
  // 本页 field-area.jsp 实际承担 4 件事，全靠「有没有编辑数据 JSON」来区分：
  //
  //  (A) 新建作业区：从任务列表 field.jsp 第 164 行的「新建作业区」链接进来（GET /field/area，不带参数）。
  //      结果：JSP 的 #areaEditData 上 data-edit-area 是空串。
  //      → readEditArea() 返回 null；boot() 不会调 fillEditForm()。
  //      → 左栏表单 hidden id 为空；第 174 行按钮显示「建档」；提交 POST /field/areas。
  //      → FieldController.createArea() 看到 id 为空，走 FieldApi.createArea()（新建，版本 v1）。
  //
  //  (B) 编辑作业区：从 field.jsp 第 237 行每行的「编辑」链接进来（GET /field/area?editId={id}）。
  //      结果：FieldController.newArea() 按 editId 查出该作业区，序列化成 editAreaJson 交给 JSP。
  //      → JSP 把 JSON 写到 #areaEditData 的 data-edit-area（field-area.jsp 第 44~45 行）。
  //      → readEditArea() 解析出对象；boot() 先 fillEditForm() 回填文字/中心点/边界坐标。
  //      → 地图就绪后再 initEditMode() 把边界画成可拖草稿。
  //      → 左栏 hidden id 已有值；第 174 行按钮显示「保存修改」；提交 POST /field/areas（带 id）。
  //      → FieldController.createArea() 看到 id 非空，走 FieldApi.updateArea()（版本 +1）。
  //
  //  (C) 新建分区：不点已有分区的「编辑」，直接在右栏填表。
  //      结果：页面没有 #subEditData；readEditSub() 返回 null。
  //      → 父作业区下拉可选（JSP 第 207~219 行）；第 275 行按钮显示「建档分区」。
  //      → 表单 action = /field/subareas（见 JSP 第 196 行的 subAction）；提交后走 FieldApi.createSubArea()。
  //
  //  (D) 编辑分区：点「已有分区」列表某行的「编辑」链接（field-area.jsp 第 291 行，GET /field/area?editSubId={id}）。
  //      结果：FieldController.newArea() 按 editSubId 找到分区，序列化成 editSubJson。
  //      → JSP 第 47~48 行输出 #subEditData 的 data-edit-sub；readEditSub() 解析出对象。
  //      → boot() 先 fillEditSubForm() 回填边界类型与坐标；地图就绪后再 initEditSubMode() 画草稿。
  //      → 右栏表单 action 变成 /field/subareas/{id}/update（JSP 第 196 行 subAction 决定）；
  //        父作业区变成只读文本 + hidden areaId（JSP 第 199~206 行），编辑时不能换父区。
  //      → 第 275 行按钮显示「保存分区修改」；提交后走 FieldApi.updateSubArea()（版本 +1）。
  //
  //  (E) 退出编辑改新建：field-area.jsp 第 39 行「退出编辑，改为新建」→ GET /field/area（清掉 editId/editSubId）。
  //
  // 【第二步：从 JSP 来的按钮/链接速查（答辩找入口时照这个看）】
  //   入口链接在任务列表 field.jsp：
  //     * 新建作业区：field.jsp 第 164 行 -> GET /field/area
  //     * 编辑作业区：field.jsp 第 237 行 -> GET /field/area?editId={id}
  //   本页 field-area.jsp 的按钮：
  //     * 左栏作业区提交按钮（第 174 行）：无 editArea 时是「建档」，有 editArea 时是「保存修改」；
  //       它的 form 在第 92 行：action 永远是 /field/areas；是新建还是更新由 hidden id 决定。
  //     * 右栏分区提交按钮（第 275 行）：无 editSub 时是「建档分区」，有 editSub 时是「保存分区修改」；
  //       它的 form 在第 197 行：action 来自第 196 行的 subAction（新建 /field/subareas，编辑 /field/subareas/{id}/update）。
  //     * 已有分区每行「编辑」：第 291 行 -> GET /field/area?editSubId={id}
  //     * 已有分区每行「停用/启用」：第 292~295 行 -> POST /field/subareas/{id}/state（和编辑模式无关）
  //     * 左栏是否编辑：JSP 用 ${not empty editArea} 判断（第 85、95 行等）；
  //       右栏是否编辑：JSP 用 ${not empty editSub} 判断（第 180、196、200 行等）。
  //   给 JS 的编辑数据放在两个隐藏 div 里：
  //     * field-area.jsp 第 44~45 行：#areaEditData 的 data-edit-area -> readEditArea() 读；
  //     * field-area.jsp 第 47~48 行：#subEditData 的 data-edit-sub -> readEditSub() 读；
  //     * 另外 #areaForm 的 hidden id（第 95 行）、#subareaForm 的 hidden id（第 200 行）作为兜底。
  //
  // 【第三步：这些函数在什么时候被调用（对应 boot() 里的顺序）】
  //   1) 页面加载后，boot() 第一件事就是 readEditArea()/readEditSub()：
  //      有 JSON = 编辑，没有 = 新建。此刻还没有初始化地图。
  //   2) 在 initFormSwitching() 之前调 fillEditForm()/fillEditSubForm()：
  //      先把文字、类型、坐标填好，保证地图还没加载时表单也是对的。
  //   3) 地图 ready 后调 initEditMode()/initEditSubMode()：
  //      把已经填好的表单边界画成地图上的可拖草稿，并定位到该作业区/分区。
  //   → 所以即使脚本是“新建模式”，这几个函数也不会碰表单（因为 editState/editSubState 是 null）。
  // ============================================================

  /**
   * 读取「作业区编辑数据」，同时充当“新建作业区 / 编辑作业区”的开关。
   *
   * 谁把数据放到页面上的：
   *   field-area.jsp 第 44~45 行
   *     <div id="areaEditData" hidden data-edit-area="<c:out value='${editAreaJson}'/>"></div>
   *   editAreaJson 来自 FieldController.newArea()：
   *     只有请求带了 ?editId=xxx 才会查 field.areas() 找到对应作业区并序列化；
   *     不带 editId 时 editAreaJson 为空 → 这里读不到数据 → 返回 null → 新建模式。
   *
   * 返回值：
   *   null  ：没有编辑数据 → 新建作业区（boot 不会调 fillEditForm）。
   *   对象  ：编辑作业区；对象的键就是数据库列名（id、name、habitat、key_species、
   *          admin_region、center_lat、center_lng、boundary_json ...），由 fillEditForm 回填。
   */
  function readEditArea() {
    // 优先读 JSP 专门放的 #areaEditData（这样和表单本身解耦）
    var holder = document.getElementById('areaEditData');
    var raw = holder ? (holder.getAttribute('data-edit-area') || '') : '';
    var form = document.getElementById('areaForm');
    // 兼容旧写法：如果有人把 data-edit-area 直接挂在 #areaForm 上，也能读到
    if (!raw && form) raw = form.getAttribute('data-edit-area') || '';
    raw = String(raw || '').trim();
    // 空串 / 字符串 null / 字符串 undefined 都视为“没有编辑数据” → 新建模式
    if (!raw || raw === 'null' || raw === 'undefined') return null;
    try {
      var data = JSON.parse(raw);
      if (!data || typeof data !== 'object') return null;
      // 兼容：JSON 里万一只给了名字没给 id，就从表单 hidden id 补齐（编辑必须带 id，后端靠它走 update）
      if (!data.id && form) {
        var idEl = field(form, 'id');
        if (idEl && idEl.value) data.id = idEl.value;
      }
      return data;
    } catch (e) {
      // JSON 损坏时降级为“新建”，保证页面还能用（后端仍会做完整校验，不会写入脏数据）
      return null;
    }
  }

  /**
   * 把作业区/分区的「边界类型」下拉框（name=type，作业区是 #boundaryType，分区是 #subType）
   * 选中成 boundary_json 里记录的类型。
   * 只在编辑模式下用：新建时类型默认（作业区是 rect，分区是 rect），用户自己选。
   * 如果数据里的 type 在当前下拉里找不到（例如旧数据/不支持的 circle 类型），就保持原样，不硬改。
   */
  function selectType(form, type) {
    var sel = typeSelect(form);
    if (!sel || !type) return;
    for (var i = 0; i < sel.options.length; i++) {
      if (sel.options[i].value === type) {
        sel.value = type;
        return;
      }
    }
  }

  /**
   * 编辑模式下写隐藏 id（#areaForm/name=id 或 #subareaForm/name=id）。
   * 新建模式下这里是空值（JSP 输出的是 '${not empty editArea ? editArea.id : ''}'）。
   * JSP 在编辑时已经用 EL 填了这个 hidden，所以这里用「只在为空时补」的写法，
   * 不会把 JSP 已经填好的 id 覆盖掉；也兼容只从 JSON 取 id 的页面。
   */
  function writeHiddenId(form, id) {
    if (!form || id === undefined || id === null) return;
    var el = field(form, 'id');
    if (el && !el.value) el.value = String(id);
  }

  /**
   * 编辑作业区第一步：把 readEditArea() 读到的对象填回左栏表单。
   * 注意：文字字段（name/habitat/keySpecies/adminRegion/managerId）JSP 的 value="${editArea.xxx}"
   * 已经回填过一次；这里再写一遍是为了让 JS 自己也能独立工作（比如 JSON 有值但 JSP 没输出）。
   * 真正必须由 JS 回填的是：
   *   1) 中心点 centerLat/centerLng；
   *   2) boundary_json 里的 type 与坐标：rect→lat1/lng1/lat2/lng2，circle→radius，polygon→vertices 多行文本；
   *   3) hidden id（决定提交时走“新建”还是“更新”）；
   *   4) 调 sync() 把对应类型的输入框显示出来、required 补上。
   * 字段名对应关系（JSON 数据库列 → 表单 name）：
   *   key_species -> keySpecies；admin_region -> adminRegion；center_lat -> centerLat 坐标；
   *   center_lng -> centerLng；boundary_json -> type/lat1/lng1/lat2/lng2/radius/vertices。
   */
  function fillEditForm(form, data) {
    // 1) 文字字段（JSP 已回填，这里保证 JSON 也能独立还原）
    setField(form, 'name', data.name);
    setField(form, 'habitat', data.habitat);
    // JSON 键是 SQL 列名 key_species / admin_region；兼容驼峰写法（keySpecies / adminRegion）
    setField(form, 'keySpecies', pick(data, 'key_species', 'keySpecies'));
    setField(form, 'adminRegion', pick(data, 'admin_region', 'adminRegion'));
    // 2) 中心点（coordText 会把数字格式化成适合输入框的精度）
    setField(form, 'centerLat', coordText(data.center_lat));
    setField(form, 'centerLng', coordText(data.center_lng));

    // 3) 边界：boundary_json 是数据库存的 JSON 文本，parseBoundary 解析成 {type, ...} 对象
    var b = parseBoundary(data.boundary_json);
    // 类型以 boundary_json.type 为准；如果 boundary_json 缺 type（老数据/损坏），
    // 就退回作业区行上的 type / boundaryType 字段。
    var editType = (b && b.type) || data.type || data.boundaryType || '';
    if (editType) selectType(form, editType);
    if (b) {
      if (b.type === 'rect') {
        // 矩形：两个对角点（作业区支持矩形）
        setField(form, 'lat1', coordText(b.lat1));
        setField(form, 'lng1', coordText(b.lng1));
        setField(form, 'lat2', coordText(b.lat2));
        setField(form, 'lng2', coordText(b.lng2));
      } else if (b.type === 'circle') {
        // 圆形：圆心不在这里填——圆心用上面回填的 centerLat/centerLng，这里只回填半径
        setField(form, 'radius', coordText(b.radius));
      } else if (b.type === 'polygon' && Array.isArray(b.vertices)) {
        // 多边形：顶点数组 [{lat,lng},...] 还原成每行「纬度,经度」的 textarea
        var lines = [];
        for (var i = 0; i < b.vertices.length; i++) {
          var v = b.vertices[i];
          var la = Number(v.lat), lo = Number(v.lng);
          if (isValidLatLng(la, lo)) lines.push(fmt6(la) + ',' + fmt6(lo));
        }
        if (lines.length) setField(form, 'vertices', lines.join('\n'));
      }
    }

    // 4) hidden id：编辑必须让后端知道“更新哪一条”，所以这里再兜底写一次
    writeHiddenId(form, data.id);

    // 5) 类型变好后，把对应输入框显示/隐藏、required 同步一次；
    //    因为 boot() 里 fillEditForm 是在 initFormSwitching 之前调用的，
    //    如果不先 sync，初始画面可能出现“类型是 polygon 但显示矩形输入框”的闪动。
    var sel = typeSelect(form);
    if (sel) sync(sel, form, document.getElementById(hintIdFor(form)), hintsFor(form));
    // 6) 如果原来的中心点正好等于边界几何中心，就标记为“自动中心”：
    //    之后拖边界控制点时中心点继续跟着变；若原先中心点是手填/定位来的，则不覆盖。
    markCenterAutoIfMatches(form);
  }

  /**
   * 读取「分区编辑数据」，同时充当“新建分区 / 编辑分区”的开关。
   * 谁放的数据：
   *   field-area.jsp 第 47~48 行：编辑分区时才有 #subEditData，data-edit-sub=editSubJson。
   *   editSubJson 来自 FieldController.newArea()：带 ?editSubId=xxx 时，在 owner 单位的分区列表里
   *   找到该分区后序列化得到。
   * 返回：
   *   null  ：没有编辑数据 → 新建分区（父作业区下拉可选；提交到 /field/subareas）。
   *   对象  ：编辑分区（包含 id、area_id、code、name、boundary_json 等）；父作业区固定。
   * 注意和作业区的区别：分区没有“只改部分字段”的兜底 JSON 来源，
   * 如果 #subEditData 被清掉，只剩 hidden id，就返回 {id} 这种占位对象——代表仍是编辑模式，
   * 但边界无法从 JS 回填（正常不会发生，因为 JSP 只要 editSub 非空就会输出 subEditData）。
   */
  function readEditSub() {
    var holder = document.getElementById('subEditData');
    var raw = holder ? (holder.getAttribute('data-edit-sub') || '') : '';
    raw = String(raw || '').trim();
    if (!raw || raw === 'null' || raw === 'undefined') {
      // 兜底：编辑分区时 JSP 第 200 行在表单里放了 hidden id；有 id 仍算编辑模式
      var form = document.getElementById('subareaForm');
      var idEl = form ? field(form, 'id') : null;
      if (idEl && idEl.value) return { id: idEl.value };
      return null; // 没有编辑数据且没有 hidden id → 新建分区
    }
    try {
      var data = JSON.parse(raw);
      if (!data || typeof data !== 'object') return null;
      return data;
    } catch (e) {
      // JSON 损坏时退回新建（和 readEditArea 一样的降级策略）
      return null;
    }
  }

  /**
   * 编辑分区第一步：把分区边界 JSON 还原为类型与坐标。
   * 文字字段（编号 code/名称 name/生境 habitat/负责人 managerId）由 JSP 的 value="${editSub.xxx}"
   * 已回填；父作业区在编辑模式下是只读文本 + hidden areaId（JSP 第 199~206 行），不可改。
   * 分区只支持矩形（rect）和多边形（polygon），没有圆形；所以这里不处理 circle。
   * 最后同步一次显隐/required，保证刚打开页面时类型对应字段是正确的。
   */
  function fillEditSubForm(form, data) {
    var b = parseBoundary(data.boundary_json);
    var editType = (b && b.type) || data.type || '';
    if (editType) selectType(form, editType);
    if (b) {
      if (b.type === 'rect') {
        setField(form, 'lat1', coordText(b.lat1));
        setField(form, 'lng1', coordText(b.lng1));
        setField(form, 'lat2', coordText(b.lat2));
        setField(form, 'lng2', coordText(b.lng2));
      } else if (b.type === 'polygon' && Array.isArray(b.vertices)) {
        // 分区多边形的顶点数组还原成每行「纬度,经度」
        var lines = [];
        for (var i = 0; i < b.vertices.length; i++) {
          var v = b.vertices[i];
          var la = Number(v.lat), lo = Number(v.lng);
          if (isValidLatLng(la, lo)) lines.push(fmt6(la) + ',' + fmt6(lo));
        }
        if (lines.length) setField(form, 'vertices', lines.join('\n'));
      }
    }
    var sel = typeSelect(form);
    if (sel) sync(sel, form, document.getElementById(hintIdFor(form)), hintsFor(form));
  }

  /**
   * 编辑分区第二步（地图已经初始化好之后调用）：
   *   1) 把刚回填的分区边界画成地图上可拖拽的草稿（redrawFromForm 会读 subForm 里的坐标）；
   *   2) 用形状的包围盒中心把地图定位到该分区，zoom=17；
   *   3) 在提示区告诉用户当前正在编辑哪个分区，以及“保存后版本 +1、不影响已发布任务快照”。
   * 注意：这里传入的是 #subareaForm，不是作业区的 #areaForm。
   */
  function initEditSubMode(subForm, map) {
    currentForm = subForm;
    redrawFromForm(subForm);
    // 取当前几何形状；分区只有 rect / polygon 两种。矩形取 bounds 中心；多边形取顶点 bounds 中心
    var shape = shapeFromForm(subForm);
    var center = null;
    if (shape) {
      if (shape.kind === 'rect') center = L.latLngBounds([shape.sw, shape.ne]).getCenter();
      else if (shape.kind === 'polygon') center = L.latLngBounds(shape.points).getCenter();
    }
    if (center) map.setView(center, 17);
    setHint('已载入分区「' + ((editSubState && editSubState.name) || '当前分区') +
      '」的边界，可拖动控制点或修改坐标；保存后分区版本 +1，已发布任务的计划快照不受影响。');
  }

  /**
   * 编辑作业区第二步（地图已经初始化好之后调用）：
   *   1) 把 form 里的边界坐标画成可拖拽的草稿（控制点由 addHandle/applyHandleMarker 绑定）；
   *   2) 把地图定位到该作业区（focusEditMap）；
   *   3) 提示用户当前编辑的作业区名称、可以拖控制点、保存后版本 +1。
   * 为什么不在 fillEditForm 里画：fillEditForm 在 initFormSwitching 之前执行，
   * 那时地图还没有创建（L 可能未加载/地图容器还没初始化），所以画图必须延后到地图 ready 之后。
   */
  function initEditMode(areaForm, map) {
    redrawFromForm(areaForm);
    focusEditMap(map, areaForm);
    var name = editState && editState.name ? editState.name : '当前作业区';
    setHint('已载入作业区「' + name + '」的边界，可直接拖动控制点或修改下方坐标；保存后版本 +1。');
  }

  /**
   * 编辑作业区时把地图视野对准这块地。
   * 规则：
   *   - 地图中心：优先用中心点输入框 centerLat/centerLng（即数据库的 center_lat/center_lng；
   *     它可能是手填、GPS、或按边界自动算的）；只有中心点无效时才用形状包围盒中心；
   *   - 缩放：按完整边界算「能看全」的 zoom（getBoundsZoom），最多放大到 17；
   *     但画面中心始终用 center（不是包围盒中心），这样打开编辑页第一眼看到的就是这块地；
   *   - 矩形/多边形用 latLngBounds；圆形用 L.latLng(center).toBounds(radius*2.4) 近似范围。
   * 注意过滤 Infinity：退化边界（单点/极窄）getBoundsZoom 可能返回 Infinity，
   * 这时保留 zoom=17，避免 setView 抛错/地图消失。
   */
  function focusEditMap(map, form) {
    var shape = shapeFromForm(form);
    var bounds = null;
    if (shape) {
      if (shape.kind === 'rect') {
        bounds = L.latLngBounds([shape.sw, shape.ne]);
      } else if (shape.kind === 'circle') {
        bounds = L.latLng(shape.center).toBounds(shape.radius * 2.4);
      } else if (shape.kind === 'polygon') {
        bounds = L.latLngBounds(shape.points);
      }
    }
    var la = readNum(field(form, 'centerLat'));
    var lo = readNum(field(form, 'centerLng'));
    var center = isValidLatLng(la, lo) ? [la, lo] : (bounds ? bounds.getCenter() : null);
    if (!center) return;
    var zoom = 17;
    if (bounds) {
      // getBoundsZoom 对退化边界（单点/极窄）可能返回 Infinity，需过滤
      var fitZoom = map.getBoundsZoom(bounds, false, L.point(30, 30));
      if (isFinite(fitZoom) && fitZoom > 0) zoom = Math.min(fitZoom, 17);
    }
    map.setView(center, zoom);
  }

  // ============================================================
  // 六、工具栏、地图点击、输入同步、聚焦定位
  // ============================================================
  /**
   * 地图工具栏：
   *   [data-map-mode="reset"]     「清空绘制」→ clearDraftOnly()，坐标输入保留
   *   [data-map-mode="reset-all"] 或 [data-reset-inputs] → resetAll()，连坐标一起清
   *   [data-map-mode="free"]      自由选点提示
   * 按钮是页面上的静态 DOM，必须存在才绑定，缺了不影响其它功能。
   */
  function initMapToolbar(map) {
    var btns = document.querySelectorAll('[data-map-mode]');
    for (var i = 0; i < btns.length; i++) {
      btns[i].addEventListener('click', function (ev) {
        var mode = ev.currentTarget.getAttribute('data-map-mode');
        if (mode === 'reset') {
          // 关键语义：清空绘制 ≠ 清空表单。用户只是想重画，不想把刚填的坐标弄丢。
          clearDraftOnly();
          setHint('已清空地图上的临时绘制；表单里的经纬度保留不动。' +
            '改动任一坐标后会自动重画，或由页面提供「重置坐标」按钮。');
        } else if (mode === 'reset-all') {
          resetAll();
        } else {
          state.mode = 'free';
          setHint('自由选点：点一下地图，就把该点写入当前表单。');
        }
      });
    }
    // 额外挂一个「重置坐标」按钮时的兜底选择器（不需要 data-map-mode）。
    // 若按钮同时带 data-map-mode 与 data-reset-inputs，上面已经绑过，跳过，
    // 免得同一次点击先清草稿再 resetAll、提示文案互相覆盖。
    var extra = document.querySelectorAll('[data-reset-inputs]');
    for (var j = 0; j < extra.length; j++) {
      if (extra[j].getAttribute('data-map-mode')) continue;
      extra[j].addEventListener('click', function (ev) {
        ev.preventDefault();
        resetAll();
      });
    }
  }

  /**
   * 地图点击：把经纬度写进当前表单。
   *
   * 目标表单怎么判断：
   *   鼠标最近一次聚焦/输入/点击的是哪张表单，就填哪张。
   *   用 focusin / mousedown 事件记录，比"两张表单都填"更符合直觉。
   *
   * 按当前边界类型决定填几个数：
   *   rect    → 第一次点填 lat1/lng1，第二次点填 lat2/lng2（第三次重新开始）
   *   circle  → 点哪里哪里就是圆心，填 centerLat/centerLng
   *   polygon → 每点一次追加一个顶点到 textarea
   * 写完统一走 redrawFromForm()：图形 + 可拖控制点一起出，和手工输入同一套逻辑。
   */
  function initMapClick(map, areaForm, subForm) {
    map.on('click', function (ev) {
      // 拖控制点松手后浏览器补的 click 不是「在地图上取点」，吃掉它。
      // 顺带复位 dragInProgress：正常情况下 dragend 已经复位；若拖拽被异常中断
      // 没收到 dragend，这里兜底，避免「输入框改动重画」从此失效。
      if (suppressMapClick) {
        suppressMapClick = false;
        dragInProgress = false;
        return;
      }
      var form = currentForm || areaForm;
      if (!form) return;
      var type = typeOf(form);
      var lat = ev.latlng.lat;
      var lng = ev.latlng.lng;
      if (!isValidLatLng(lat, lng)) return;

      // ---- 矩形：两点定框 ----
      if (type === 'rect') {
        var la1 = field(form, 'lat1');
        var lo1 = field(form, 'lng1');
        var la2 = field(form, 'lat2');
        var lo2 = field(form, 'lng2');
        if (!la1 || !lo1 || !la2 || !lo2) return;

        var hasP1 = la1.value.trim() !== '' && lo1.value.trim() !== '';
        var hasP2 = la2.value.trim() !== '' && lo2.value.trim() !== '';

        if (!hasP1 || hasP2) {
          // 第一点（或已画完一个框，重新开始）：填点1，清掉点2
          la1.value = fmt6(lat);
          lo1.value = fmt6(lng);
          la2.value = '';
          lo2.value = '';
          redrawFromForm(form);
          syncCenterFromBoundary(form);
          setHint('已取第 1 个对角点（' + fmt6(lat) + ', ' + fmt6(lng) +
            '）。请再点一次取第 2 个对角点。');
        } else {
          // 第二点：填点2，重画矩形预览
          la2.value = fmt6(lat);
          lo2.value = fmt6(lng);
          redrawFromForm(form);
          syncCenterFromBoundary(form);
          var rp = readRectPoints(form);
          if (rp.p1 && rp.p2) {
            map.fitBounds([
              [Math.min(rp.p1[0], rp.p2[0]), Math.min(rp.p1[1], rp.p2[1])],
              [Math.max(rp.p1[0], rp.p2[0]), Math.max(rp.p1[1], rp.p2[1])]
            ], { padding: [24, 24] });
            var w = Math.abs(rp.p2[1] - rp.p1[1]) * 111320 *
              Math.cos(rp.p1[0] * Math.PI / 180);
            var h = Math.abs(rp.p2[0] - rp.p1[0]) * 111320;
            setHint('已取第 2 个对角点。框出约 ' + Math.round(w) + ' × ' +
              Math.round(h) + ' 米（最终以后端校验为准）。');
          }
        }
        return;
      }

      // ---- 圆形：点即圆心 ----
      if (type === 'circle') {
        var clat = field(form, 'centerLat');
        var clng = field(form, 'centerLng');
        if (!clat || !clng) return;
        clat.value = fmt6(lat);
        clng.value = fmt6(lng);
        form._centerAuto = null;
        redrawFromForm(form);
        var c = readCircle(form);
        setHint('圆心已取（' + fmt6(lat) + ', ' + fmt6(lng) +
          '），按当前半径 ' + (c ? c.radius : 300) + ' 米预览。半径可改（10–5000 米）。');
        return;
      }

      // ---- 多边形：每次点追加一个顶点 ----
      if (type === 'polygon') {
        var ta = field(form, 'vertices');
        if (!ta) return;
        var line = fmt6(lat) + ',' + fmt6(lng);
        ta.value = ta.value ? ta.value.replace(/\s+$/, '') + '\n' + line : line;

        // 以 textarea 的实际内容为准重画：
        // 用户可能手改过文本框、或从别的类型切回来时 state.points 已被清空。
        // 只 push 内存里的 points 会让提示的「第 N 个顶点」和实际行数对不上，
        // 所以整份重画最稳。
        redrawFromForm(form);
        syncCenterFromBoundary(form);
        setHint('已追加第 ' + state.points.length + ' 个顶点。首尾要闭合' +
          '（最后一个点和第一个点相同），至少 3 个顶点、面积 ≥ 1000 ㎡。');
        return;
      }
    });
  }

  /**
   * 手工修改坐标输入框时重画草稿：
   * 监听 input/change，只处理坐标字段；用 150ms 防抖，避免每敲一个字符就重建图层。
   * 只读表单 → 画图，不写回输入框，所以不会和用户的光标打架。
   */
  function initFormInputSync(areaForm, subForm) {
    [areaForm, subForm].forEach(function (form) {
      if (!form) return;
      var onEdit = function (ev) {
        var target = ev.target;
        if (!target || typeof target.getAttribute !== 'function') return;
        var name = target.getAttribute('name');
        if (COORD_FIELDS.indexOf(name) < 0) return;
        currentForm = form;
        if (name === 'centerLat' || name === 'centerLng') {
          // 用户手改了中心点：之后边界再变也不覆盖；两格都清空则恢复「按边界自动计算」
          form._centerAuto = null;
          var cla = field(form, 'centerLat');
          var clo = field(form, 'centerLng');
          if (cla && clo && cla.value.trim() === '' && clo.value.trim() === '') {
            syncCenterFromBoundary(form);
          }
        } else {
          // 边界坐标一改就立刻算/更新中心点，避免点提交时中心点还是空的、被 required 拦住
          syncCenterFromBoundary(form);
        }
        // 拖拽控制点时写回输入框也会触发 input，不能让它重建图层删掉正在拖的 marker
        if (dragInProgress) return;
        if (inputSyncTimer) clearTimeout(inputSyncTimer);
        inputSyncTimer = setTimeout(function () {
          inputSyncTimer = null;
          redrawFromForm(form);
        }, 150);
      };
      // input 覆盖边打字边改，change 覆盖失焦/上下箭头/浏览器自动填充
      form.addEventListener('input', onEdit);
      form.addEventListener('change', onEdit);
      // 兜底：提交前再算一次（手填中心点或已清空中心点的场景由上面的规则保护）
      form.addEventListener('submit', function () { syncCenterFromBoundary(form); });
    });
  }

  /** 找当前表单在地图上的落点：优先已画的草稿中心，其次输入的中心点/父作业区中心。 */
  function formAnchor(form) {
    if (!form) return null;
    var type = typeOf(form);
    if (type === 'rect') {
      var rp = readRectPoints(form);
      if (rp.p1 && rp.p2) {
        return [(rp.p1[0] + rp.p2[0]) / 2, (rp.p1[1] + rp.p2[1]) / 2];
      }
      if (rp.p1) return rp.p1;
      if (rp.p2) return rp.p2;
    } else if (type === 'circle') {
      var c = readCircle(form);
      if (c) return c.center;
    } else if (type === 'polygon') {
      var pts = parseVertices(verticesText(form));
      if (pts.length) return boundsCenter(pts);
    }
    // 还没有草稿：退回到中心点输入框（作业区有），或父作业区下拉的 data 属性
    var la = readNum(field(form, 'centerLat'));
    var lo = readNum(field(form, 'centerLng'));
    if (isValidLatLng(la, lo)) return [la, lo];
    if (form.id === 'subareaForm') {
      var sel = field(form, 'areaId');
      if (sel && sel.selectedIndex >= 0) {
        var opt = sel.options[sel.selectedIndex];
        var ola = attrNumber(opt, 'data-center-lat');
        var olo = attrNumber(opt, 'data-center-lng');
        if (ola !== null && olo !== null && isValidLatLng(ola, olo)) return [ola, olo];
      }
    }
    return null;
  }

  function boundsCenter(points) {
    var minLa = points[0][0], maxLa = points[0][0];
    var minLo = points[0][1], maxLo = points[0][1];
    for (var i = 1; i < points.length; i++) {
      if (points[i][0] < minLa) minLa = points[i][0];
      if (points[i][0] > maxLa) maxLa = points[i][0];
      if (points[i][1] < minLo) minLo = points[i][1];
      if (points[i][1] > maxLo) maxLo = points[i][1];
    }
    return [(minLa + maxLa) / 2, (minLo + maxLo) / 2];
  }

  /**
   * 表单 focusin/mousedown 时把地图 panTo 到该表单的落点。
   * 为什么只 panTo 不 fitBounds：聚焦/输入很频繁，fitBounds 每次改缩放会晃眼；
   * 平移只是把目标挪到视野中央，用户仍能看清正在编辑的边界。
   * 450ms 节流：一次点击会同时触发 mousedown 与 focusin，不节流会连 pan 两次。
   */
  function panToForm(map, form) {
    if (!map || !form) return;
    var now = new Date().getTime();
    if (lastPanForm === form && now - lastPanAt < 450) return;
    var anchor = formAnchor(form);
    if (!anchor) return;
    lastPanForm = form;
    lastPanAt = now;
    map.panTo(anchor, { animate: true, duration: 0.25 });
  }

  /** 聚焦哪张表单，currentForm 就指向哪张；地图点击据此决定填谁。 */
  function initFormFocus(map, areaForm, subForm) {
    [areaForm, subForm].forEach(function (form) {
      if (!form) return;
      var activate = function (ev) {
        // 点表单里任何地方都记成「当前表单」；但只有聚焦到输入控件时才挪地图，
        // 避免点提交按钮/空白处时地图也跟着平移。
        currentForm = form;
        var tag = ev.target && ev.target.tagName ? ev.target.tagName : '';
        if (tag !== 'INPUT' && tag !== 'SELECT' && tag !== 'TEXTAREA') return;
        panToForm(map, form);
      };
      form.addEventListener('focusin', activate);
      form.addEventListener('mousedown', activate);
    });
  }

  /** 分区表单：选了父作业区就把地图移到该作业区。 */
  function initParentAreaFocus(map, subForm, areas) {
    if (!map || !subForm) return;
    var sel = subForm.querySelector('[name="areaId"]');
    if (!sel) return;
    sel.addEventListener('change', function () {
      var id = sel.value;
      if (!id) return;
      for (var i = 0; i < areas.length; i++) {
        if (String(areas[i].id) !== String(id)) continue;
        var a = areas[i];
        var shape = boundaryToShape(a.boundary_json, a.center_lat, a.center_lng);
        // 先按已有边界定视野；没有边界（异常数据）就退化为跳到中心点
        if (shape && shape.kind === 'rect') {
          map.fitBounds([shape.sw, shape.ne], { padding: [30, 30], maxZoom: 17 });
        } else if (shape && shape.kind === 'circle') {
          map.fitBounds(
            L.latLng(shape.center).toBounds(shape.radius * 2.4),
            { padding: [30, 30], maxZoom: 17 });
        } else if (shape && shape.kind === 'polygon') {
          map.fitBounds(L.latLngBounds(shape.points), { padding: [30, 30], maxZoom: 17 });
        } else {
          var la = Number(a.center_lat), lo = Number(a.center_lng);
          if (isValidLatLng(la, lo)) map.setView([la, lo], 17);
        }
        currentForm = subForm;
        setHint('已定位到「' + (a.name || '作业区') +
          '」。分区的每个顶点都必须落在这个范围内。');
        return;
      }
    });
  }

  /** 更新地图下方那行操作提示。 */
  function setHint(text) {
    var el = document.getElementById('mapHint');
    if (el) el.textContent = text;
  }

  /** 更新工具栏里的光标坐标读数。 */
  function setCursor(text) {
    var el = document.getElementById('mapCursor');
    if (el) el.textContent = text;
  }

  // ============================================================
  // GPS 定位：把当前定位写进「当前表单」的中心点（作业区/分区共用）
  // ============================================================
  // 思路与 field-task.js 一致：优先设备桥 window.SenzhiDevice，其次标准 geolocation。
  // 只在当前表单是圆形（圆心=中心点）或矩形/多边形时，把定位作为中心点写入，
  // 随后 redrawFromForm 重画与 setView 定位；不自动生成边界，边界仍由用户画。
  function gpsStatus(el, text, warn) {
    var st = el ? el.querySelector('[data-gps-status]') : null;
    if (!st) return;
    st.hidden = false;
    st.textContent = text;
    st.className = warn ? 'meta notice' : 'meta';
  }

  function applyGps(form, map, statusEl, lat, lng, acc) {
    if (!form) return;
    if (!isValidLatLng(Number(lat), Number(lng))) {
      gpsStatus(statusEl, '定位结果没有有效经纬度，请重新定位，或直接在地图上点选。', true);
      return;
    }
    writeInput(form, 'centerLat', fmt6(lat));
    writeInput(form, 'centerLng', fmt6(lng));
    form._centerAuto = null;   // GPS 定位是用户现场选的中心，后续改边界不覆盖它
    currentForm = form;
    redrawFromForm(form);
    map.setView([Number(lat), Number(lng)], Math.max(map.getZoom(), 17));
    var a = Number(acc);
    if (acc === '' || acc === null || acc === undefined || !isFinite(a) || a <= 0) {
      gpsStatus(statusEl, '已定位（设备未返回精度），已写入中心点；请到开阔处重试或按需要微调。', true);
    } else {
      gpsStatus(statusEl, '已定位（精度 ±' + a.toFixed(0) + ' 米，WGS84），已写入中心点。', a > 80);
    }
  }

  function bindGpsLocate(map, areaForm, subForm) {
    var btns = document.querySelectorAll('[data-gps-locate]');
    for (var i = 0; i < btns.length; i++) {
      btns[i].addEventListener('click', function () {
        var form = currentForm || areaForm;
        var statusEl = document.querySelector('.map-toolbar');
        if (window.SenzhiDevice && window.SenzhiDevice.requestLocation) {
          gpsStatus(statusEl, '正在请求设备定位…', false);
          window.senzhiLocationResult = function (data) {
            if (!data || data.error) {
              gpsStatus(statusEl, '定位失败：' + (data && data.error ? data.error : '设备未返回结果') +
                '。可重新定位，或直接在地图上点选。', true);
              return;
            }
            applyGps(form, map, statusEl, data.lat, data.lng, data.accuracy);
          };
          window.SenzhiDevice.requestLocation();
          return;
        }
        if (!navigator.geolocation) {
          gpsStatus(statusEl, '当前浏览器不支持定位，请直接在地图上点选坐标。', true);
          return;
        }
        if (window.isSecureContext === false) {
          gpsStatus(statusEl, '当前页面不是 HTTPS/localhost，浏览器不允许网页定位：请直接在地图上点选坐标。', true);
          return;
        }
        gpsStatus(statusEl, '正在请求设备定位…', false);
        navigator.geolocation.getCurrentPosition(
          function (pos) {
            applyGps(form, map, statusEl, pos.coords.latitude, pos.coords.longitude,
              pos.coords.accuracy);
          },
          function (err) {
            var reason = '无法获取位置';
            if (err && err.code === 1) reason = '浏览器拒绝了定位权限';
            else if (err && err.code === 2) reason = '设备暂时拿不到位置（无 GPS 或无网络）';
            else if (err && err.code === 3) reason = '定位超时';
            gpsStatus(statusEl, '定位失败：' + reason + '。可重新定位，或直接在地图上点选坐标。', true);
          },
          { enableHighAccuracy: true, timeout: 15000, maximumAge: 0 }
        );
      });
    }
  }

  // 对外暴露两个清零入口（可选调用；页面本身已通过工具栏按钮绑定）。
  // 用 window 上的小对象而不是一堆全局函数，避免名字冲突。
  window.fieldArea = {
    clearDraftOnly: clearDraftOnly,
    resetAll: resetAll,
    redrawFromForm: redrawFromForm,
    redrawPolygonDraft: redrawPolygonDraft
  };

  // DOM 就绪后启动
  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', boot);
  } else {
    boot();
  }
})();
