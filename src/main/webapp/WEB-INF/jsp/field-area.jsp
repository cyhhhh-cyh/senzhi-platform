<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="新建作业区"/>
<c:set var="section" value="field"/>
<%@ include file="common/header.jspf" %>
  <h1>新建作业区</h1>
  <section class="card">
    <form class="form" method="post" action="${ctx}/field/areas" id="areaForm">
      <label>作业区名称<input name="name" required maxlength="100" placeholder="水岸湿地样地"></label>
      <label>生境描述<input name="habitat" maxlength="200" placeholder="例如：浅水湿地，芦苇与香蒲"></label>
      <label>边界类型
        <select name="type" id="boundaryType">
          <option value="rect">矩形（两个对角点）</option>
          <option value="circle">圆形（圆心半径）</option>
          <option value="polygon">多边形（顶点列表）</option>
        </select>
      </label>
      <div data-group="rect">
        <label>对角点1 纬度<input name="lat1" type="number" step="any" placeholder="矩形必填"></label>
        <label>对角点1 经度<input name="lng1" type="number" step="any"></label>
        <label>对角点2 纬度<input name="lat2" type="number" step="any"></label>
        <label>对角点2 经度<input name="lng2" type="number" step="any"></label>
      </div>
      <div data-group="circle">
        <label>圆形半径（米，10-5000）<input name="radius" type="number" step="any"></label>
      </div>
      <div data-group="polygon">
        <label>多边形顶点（每行一个：纬度,经度，首尾须闭合）<textarea name="vertices" rows="4"></textarea></label>
      </div>
      <div data-group="always">
        <label>中心点纬度<input name="centerLat" type="number" step="any" required></label>
        <label>中心点经度<input name="centerLng" type="number" step="any" required></label>
      </div>
      <p class="meta" id="areaHint">按所选边界类型填写对应参数即可，中心点只用于地图定位视图。</p>
      <button type="submit">建档</button>
    </form>
  </section>

  <h2>新建作业区分区</h2>
  <section class="card">
    <p class="meta">分区用于把作业区再划分（例如西区/东区），分区顶点必须全部落在父作业区边界内。</p>
    <form class="form" method="post" action="${ctx}/field/subareas" id="subareaForm">
      <label>父作业区
        <select name="areaId" required>
          <option value="">选择作业区</option>
          <c:forEach var="a" items="${areas}">
            <option value="${a.id}">${a.name}</option>
          </c:forEach>
        </select>
      </label>
      <label>分区名称<input name="name" required maxlength="100" placeholder="西区林缘"></label>
      <label>边界类型
        <select name="type" id="subType">
          <option value="rect">矩形（两个对角点）</option>
          <option value="polygon">多边形（顶点列表）</option>
        </select>
      </label>
      <div data-group="rect">
        <label>对角点1 纬度<input name="lat1" type="number" step="any"></label>
        <label>对角点1 经度<input name="lng1" type="number" step="any"></label>
        <label>对角点2 纬度<input name="lat2" type="number" step="any"></label>
        <label>对角点2 经度<input name="lng2" type="number" step="any"></label>
      </div>
      <div data-group="polygon">
        <label>多边形顶点（每行一个：纬度,经度，首尾须闭合）<textarea name="vertices" rows="4"></textarea></label>
      </div>
      <button type="submit">建档分区</button>
    </form>
  </section>

  <script>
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
  </script>
<%@ include file="common/footer.jspf" %>
