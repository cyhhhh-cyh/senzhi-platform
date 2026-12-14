// 按边界类型只显示要填的那组字段。
// 隐藏的组同时取消 required，否则浏览器会提示"请填写此字段"却看不到输入框。
(function () {
  var HINTS = {
    rect: '填两个对角点即可，中心点只用于地图定位视图。',
    circle: '填圆心和半径即可，中心点只用于地图定位视图。',
    polygon: '每行一个顶点，首尾须闭合，中心点只用于地图定位视图。'
  };

  function sync(select, form, hint) {
    var type = select.value;
    var groups = form.querySelectorAll('[data-group]');
    for (var i = 0; i < groups.length; i++) {
      var g = groups[i];
      var kind = g.getAttribute('data-group');
      var show = (kind === 'always') || (kind === type);
      g.style.display = show ? '' : 'none';
      // 隐藏组里的输入框一律去 required，显示组里恢复业务要求的必填
      var fields = g.querySelectorAll('input, textarea, select');
      for (var j = 0; j < fields.length; j++) {
        var f = fields[j];
        if (!show) {
          f.required = false;
        } else if (f.name === 'centerLat' || f.name === 'centerLng') {
          f.required = true;
        }
      }
    }
    if (hint) hint.textContent = HINTS[type] || '';
  }

  var bt = document.getElementById('boundaryType');
  var af = document.getElementById('areaForm');
  if (bt && af) {
    bt.addEventListener('change', function () {
      sync(bt, af, document.getElementById('areaHint'));
    });
    sync(bt, af, document.getElementById('areaHint'));
  }

  // 分区表单只有矩形和多边形两种，复用同一段逻辑
  var st = document.getElementById('subType');
  var sf = document.getElementById('subareaForm');
  if (st && sf) {
    st.addEventListener('change', function () { sync(st, sf, null); });
    sync(st, sf, null);
  }
})();
