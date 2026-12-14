// ============================================================
// 新建作业区页面：按所选边界类型，只显示要填的那组输入框
// ============================================================
// 三种边界形状的参数完全不同：
//   矩形   → 需要 4 个数（两个对角点的纬经度）
//   圆形   → 需要 1 个数（半径）
//   多边形 → 需要一串顶点（每行一个纬经度）
// 如果三组输入框同时显示，用户会不知道填哪组，所以按类型动态显隐。
//
// 这里有两个必须一起做的动作，缺一个就会出 bug：
//   ① 控制显示/隐藏（style.display）
//   ② 同步取消/恢复 required 属性
//
// 为什么 ② 必须做：浏览器校验 required 时，对「隐藏但仍带 required」的输入框
// 一样会拦截提交，并提示「请填写此字段」，但用户根本看不到那个框，就会卡死。
// 这就是本项目修过的一个真实缺陷——原版本 centerLat/centerLng 硬编码 required，
// 选了矩形却被要求填圆形半径。
//
// 为什么写成 IIFE（立即执行函数）：避免 HINTS、sync、bt 这些名字污染全局。
// 这个文件被多个页面共用（新建作业区页），用 IIFE 包住就不会和其他脚本撞名。
(function () {
  // 每种边界类型对应一句提示，显示在表单下方的 #areaHint 里，
  // 让用户知道当前类型该填哪些参数。
  var HINTS = {
    rect: '填两个对角点即可，中心点只用于地图定位视图。',
    circle: '填圆心和半径即可，中心点只用于地图定位视图。',
    polygon: '每行一个顶点，首尾须闭合，中心点只用于地图定位视图。'
  };

  // ------------------------------------------------------------
  // sync：核心同步函数。切换类型时调用，页面初始化时也调用一次。
  // 参数：
  //   select —— 类型下拉框（取 value 决定显示哪组）
  //   form   —— 要在其内部查找 data-group 的表单
  //   hint   —— 提示文字容器，传 null 表示这个表单不需要提示
  //
  // 这个函数被主表单和分区表单复用，所以不能写死 getElementById，
  // 必须把 select / form 当参数传进来。
  // ------------------------------------------------------------
  function sync(select, form, hint) {
    var type = select.value;
    // 找表单里所有带 data-group 的容器。约定：
    //   data-group="rect"    → 只在选矩形时显示
    //   data-group="circle"  → 只在选圆形时显示
    //   data-group="polygon" → 只在选多边形时显示
    //   data-group="always"  → 永远显示（中心点那一组）
    var groups = form.querySelectorAll('[data-group]');
    for (var i = 0; i < groups.length; i++) {
      var g = groups[i];
      var kind = g.getAttribute('data-group');
      // always 组永远显示；其余组只有和当前类型相同才显示
      var show = (kind === 'always') || (kind === type);
      // 设为空字符串表示恢复默认（继承 CSS），比设 'block' 更安全，
      // 因为原元素的 display 可能是 flex 或 grid，写死 block 会破坏布局
      g.style.display = show ? '' : 'none';
      // 关键一步：隐藏组里的输入框一律去 required，显示组里恢复业务要求的必填。
      // 遍历组内所有可提交控件，不只 input——textarea 也有 required。
      var fields = g.querySelectorAll('input, textarea, select');
      for (var j = 0; j < fields.length; j++) {
        var f = fields[j];
        if (!show) {
          // 隐藏了就必须取消 required，否则提交时被浏览器拦住却看不到输入框
          f.required = false;
        } else if (f.name === 'centerLat' || f.name === 'centerLng') {
          // 中心点这一组是 always 显示的，它的 required 要恢复成 true。
          // 注意：只恢复 centerLat/centerLng 两个字段，
          // 因为矩形/圆形/多边形各自的参数在服务端是「按类型选一个校验」，
          // 不能一刀切全部设成必填，否则矩形模式下会被要求填半径。
          f.required = true;
        }
      }
    }
    // 更新提示文案。HINTS[type] 取不到时给空字符串，避免显示 undefined
    if (hint) hint.textContent = HINTS[type] || '';
  }

  // ------------------------------------------------------------
  // 主表单绑定：新建作业区
  // ------------------------------------------------------------
  var bt = document.getElementById('boundaryType');
  var af = document.getElementById('areaForm');
  if (bt && af) {
    // 用户切换类型时同步一次
    bt.addEventListener('change', function () {
      sync(bt, af, document.getElementById('areaHint'));
    });
    // 页面刚加载时也要同步一次——否则默认选中的「矩形」虽然对，
    // 但圆形和多边形那两组仍然显示着（HTML 里默认都是可见的）
    sync(bt, af, document.getElementById('areaHint'));
  }

  // ------------------------------------------------------------
  // 分区表单绑定：新建作业区分区
  // ------------------------------------------------------------
  // 分区表单只有矩形和多边形两种（分区不支持圆形），但复用同一段逻辑，
  // 因为它的 HTML 结构一样：也是 data-group 加一个类型下拉框。
  // 这里 hint 传 null，表示分区表单下方不需要提示文字。
  var st = document.getElementById('subType');
  var sf = document.getElementById('subareaForm');
  if (st && sf) {
    st.addEventListener('change', function () { sync(st, sf, null); });
    sync(st, sf, null);
  }
})();
