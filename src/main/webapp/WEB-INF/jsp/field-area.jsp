<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%--
  作业区与分区（新建 / 编辑作业区 + 新建分区，单页双栏，一屏完成）
  对应 URL：/field/area（FieldController.newArea / editArea 重定向带 ?editId=）

  页面布局（任务书 7(3) 作业区与 7(4) 分区）：
    ① 上方共用地图：点地图取经纬度、矩形两点定框、多边形连续点顶点；
       已有作业区画出参考轮廓，编辑时把该作业区边界画出来并可拖拽顶点。
    ② 左栏：作业区表单 —— 名称、生境、重点动植物、行政区划、边界类型与参数、中心点。
       带 ?editId= 进入编辑模式（版本 +1；已发布任务锁定的边界快照不受影响）。
    ③ 右栏：分区表单 —— 父作业区、分区编号、名称、生境、负责人、边界参数、确认重叠。

  地图方案：Leaflet 1.9.4 本地加载（static/lib/leaflet，断网可用），底图是自绘经纬网格 +
  已有作业区轮廓，不依赖在线瓦片（任务书 7(2) 统一 WGS84，在线瓦片多为 GCJ02 会偏移）。
  CSP script-src 'self'：不能内联脚本/onclick，全部交互写在外部 field-area.js。

  坐标约定：Leaflet L.latLng(lat, lng) 纬度在前；boundary_json 里 rect 用
  lat1/lng1/lat2/lng2，circle 用 radius（圆心在 center_lat/center_lng），
  polygon 用 vertices[{lat,lng}] 且首尾闭合。field-area.js 统一按 lat,lng 处理。

  表单分组：每组输入框用 data-group="类型" 标注（rect/circle/polygon/always），
  field-area.js 按边界类型切显隐并同步取消/恢复 required —— 隐藏但带 required 的输入框
  会拦住提交又看不到，必须一起处理。
--%>
<c:set var="pageTitle" value="作业区与分区"/>
<c:set var="section" value="field"/>
<%@ include file="common/header.jspf" %>

<%-- Leaflet 本地样式与页面专用样式（都不走 CDN，断网可用） --%>
<link rel="stylesheet" href="${ctx}/lib/leaflet/leaflet.css"/>
<link rel="stylesheet" href="${ctx}/field-area.css"/>

<div class="area-page">
  <h1>作业区与分区</h1>
  <p class="actions">
    <a class="button secondary" href="${ctx}/field">返回任务列表</a>
    <c:if test="${not empty editArea}">
      <a class="button secondary" href="${ctx}/field/area">退出编辑，改为新建</a>
    </c:if>
  </p>

  <%-- 编辑模式数据：把当前作业区整份 JSON 交给 JS 还原到表单与地图（不存在 = 新建） --%>
  <div id="areaEditData" hidden
       data-edit-area="<c:out value='${editAreaJson}'/>"></div>
  <%-- 分区编辑数据：编辑分区时交给 JS 回填边界类型与坐标（不存在 = 新建分区） --%>
  <c:if test="${not empty editSubJson}">
    <div id="subEditData" hidden data-edit-sub="<c:out value='${editSubJson}'/>"></div>
  </c:if>

  <%-- ============================================================
       共用地图区
       ------------------------------------------------------------
       id="areaMap" 是 field-area.js 的挂载点；data-areas 是已有作业区 JSON，
       JS 解析后在底图上画参考轮廓，并在编辑模式画可拖拽的边界。
       ============================================================ --%>
  <section class="card map-card">
    <div class="map-toolbar">
      <strong>地图选点</strong>
      <span class="meta">
        点地图取坐标；切到「矩形」点两次取对角点；切到「多边形」连续点取顶点；编辑已有作业区时可直接拖拽角点。
      </span>
      <span class="map-actions">
        <button type="button" class="secondary" data-map-mode="free">自由选点</button>
        <button type="button" class="secondary" data-map-mode="reset">清空绘制</button>
        <%-- GPS 定位（任务书 7(2)：手持设备可刷新定位，现场快速定位到当前作业区/分区中心） --%>
        <button type="button" class="secondary" data-gps-locate>定位到现场</button>
        <span class="meta" data-gps-status hidden></span>
        <span class="meta coord-tag" title="全系统统一使用 WGS84 十进制度">坐标系：WGS84</span>
        <span class="map-cursor meta" id="mapCursor"></span>
      </span>
    </div>
    <div id="areaMap" class="area-map"
         data-areas="<c:out value='${areasJson}'/>"></div>
    <p class="meta map-hint" id="mapHint">
      还没在地图上取点。也可以直接在下方表单里手工填写经纬度。
    </p>
  </section>

  <%-- 双栏：左 = 作业区（新建/编辑），右 = 新建分区 --%>
  <div class="two-panels">

    <%-- ---------------- 左栏：作业区表单 ---------------- --%>
    <section class="card">
      <h2>${not empty editArea ? '编辑作业区' : '新建作业区'}</h2>
      <c:if test="${not empty editArea}">
        <p class="meta">
          正在编辑「<c:out value="${editArea.name}"/>」，保存后边界版本由 v${editArea.version} 升为 v${editArea.version + 1}；
          已发布任务锁定的边界快照不受影响。
        </p>
      </c:if>
      <form class="form" method="post" action="${ctx}/field/areas" id="areaForm"
            data-map-target="area">
        <%-- 编辑时带 id：Controller 据此走 updateArea（版本 +1）而不是新建 --%>
        <input type="hidden" name="id" value="${not empty editArea ? editArea.id : ''}">
        <label>作业区名称
          <input name="name" required maxlength="100" placeholder="水岸湿地样地"
                 value="<c:out value='${editArea.name}'/>">
        </label>
        <label>生境描述
          <input name="habitat" maxlength="200" placeholder="例如：浅水湿地，芦苇与香蒲"
                 value="<c:out value='${editArea.habitat}'/>">
        </label>
        <label>重点动植物
          <input name="keySpecies" maxlength="200" placeholder="例如：白鹭、芦苇、香蒲"
                 value="<c:out value='${editArea.key_species}'/>">
        </label>
        <label>行政区划
          <input name="adminRegion" maxlength="100" placeholder="例如：北京市海淀区"
                 value="<c:out value='${editArea.admin_region}'/>">
        </label>
        <label>作业区负责人
          <select name="managerId">
            <option value="">${not empty editArea ? '保留原负责人' : '默认当前操作者'}</option>
            <c:forEach var="m" items="${managers}">
              <option value="${m.id}" ${editArea.manager_id == m.id ? 'selected' : ''}><c:out value="${m.display_name}"/></option>
            </c:forEach>
          </select>
        </label>
        <label>边界类型
          <%-- id="boundaryType" 是 field-area.js 的挂载点：变化时 sync() 切显隐 --%>
          <select name="type" id="boundaryType">
            <option value="rect">矩形（两个对角点）</option>
            <option value="circle">圆形（圆心半径）</option>
            <option value="polygon">多边形（顶点列表）</option>
          </select>
        </label>

        <%-- 矩形组：两个对角点 --%>
        <div data-group="rect" class="grid2">
          <label>对角点1 纬度
            <input name="lat1" type="number" step="any" placeholder="40.0005" required>
          </label>
          <label>对角点1 经度
            <input name="lng1" type="number" step="any" placeholder="116.3375" required>
          </label>
          <label>对角点2 纬度
            <input name="lat2" type="number" step="any" placeholder="40.0035" required>
          </label>
          <label>对角点2 经度
            <input name="lng2" type="number" step="any" placeholder="116.3400" required>
          </label>
        </div>

        <%-- 圆形组：半径（圆心复用下面「中心点」） --%>
        <div data-group="circle">
          <label>圆形半径（米，10-5000）
            <input name="radius" type="number" step="any" min="10" max="5000" placeholder="300">
          </label>
        </div>

        <%-- 多边形组：顶点文本，每行「纬度,经度」，首尾闭合 --%>
        <div data-group="polygon">
          <label>多边形顶点（每行一个：纬度,经度，首尾须闭合）
            <textarea name="vertices" rows="3" placeholder="40.0005,116.3375&#10;40.0005,116.3400&#10;40.0035,116.3400&#10;40.0005,116.3375"></textarea>
          </label>
        </div>

        <%-- 中心点永远显示：地图定位、圆形圆心都用它 --%>
        <div data-group="always" class="grid2">
          <label>中心点纬度
            <input name="centerLat" type="number" step="any" required placeholder="40.0020"
                   value="${not empty editArea ? editArea.center_lat : ''}">
          </label>
          <label>中心点经度
            <input name="centerLng" type="number" step="any" required placeholder="116.3388"
                   value="${not empty editArea ? editArea.center_lng : ''}">
          </label>
        </div>

        <p class="meta" id="areaHint">
          按所选边界类型填写对应参数；点地图也可以自动填进去。矩形/多边形的中心点会按边界自动计算，也可手动修改；圆形的中心点就是圆心。
        </p>
        <button type="submit">${not empty editArea ? '保存修改' : '建档'}</button>
      </form>
    </section>

    <%-- ---------------- 右栏：新建/编辑分区 ---------------- --%>
    <section class="card">
      <h2>${not empty editSub ? '编辑作业区分区' : '新建作业区分区'}</h2>
      <c:choose>
        <c:when test="${not empty editSub}">
          <p class="meta">
            正在编辑「<c:out value="${editSub.area_name}"/> / <c:out value="${editSub.name}"/>」，
            保存后分区版本由 v${editSub.version} 升为 v${editSub.version + 1}；已发布任务的计划快照不受影响。
          </p>
        </c:when>
        <c:otherwise>
          <p class="meta">
            分区编号在作业区内唯一；顶点须落在父作业区边界内；与同区其它分区重叠时须勾选「确认重叠」。
          </p>
          <p class="meta">提示：父作业区下拉里只有已保存的作业区；新建的作业区请先点左栏「建档」保存，再回来建分区，
            未保存的作业区在地图上不会作为可选的父区出现。</p>
        </c:otherwise>
      </c:choose>
      <c:set var="subAction" value="${empty editSub ? ctx.concat('/field/subareas') : ctx.concat('/field/subareas/').concat(editSub.id).concat('/update')}"/>
      <form class="form" method="post" id="subareaForm" action="${subAction}"
            data-map-target="sub">
        <c:if test="${not empty editSub}">
          <input type="hidden" name="id" value="${editSub.id}">
          <%-- 编辑时父作业区固定为原属作业区：只读展示 + hidden 提交 --%>
          <label>父作业区
            <span class="readonly-field"><c:out value="${editSub.area_name}"/></span>
          </label>
          <input type="hidden" name="areaId" value="${editSub.area_id}">
        </c:if>
        <c:if test="${empty editSub}">
          <label>父作业区
            <select name="areaId" id="subAreaParent" required>
              <option value="">选择作业区</option>
              <c:forEach var="a" items="${areas}">
                <option value="${a.id}"
                        data-center-lat="${a.center_lat}"
                        data-center-lng="${a.center_lng}"
                        data-boundary="<c:out value='${a.boundary_json}'/>"><c:out value="${a.name}"/></option>
              </c:forEach>
            </select>
          </label>
        </c:if>
        <label>分区编号
          <input name="code" required maxlength="30" placeholder="例如：B-01"
                 value="<c:out value='${editSub.code}'/>">
        </label>
        <label>分区名称
          <input name="name" required maxlength="100" placeholder="西区林缘"
                 value="<c:out value='${editSub.name}'/>">
        </label>
        <label>生境描述
          <input name="habitat" maxlength="100" placeholder="例如：林缘灌丛"
                 value="<c:out value='${editSub.habitat}'/>">
        </label>
        <label>分区负责人
          <select name="managerId">
            <option value="">默认同父作业区负责人</option>
            <c:forEach var="m" items="${managers}">
              <option value="${m.id}" ${editSub.manager_id == m.id ? 'selected' : ''}><c:out value="${m.display_name}"/></option>
            </c:forEach>
          </select>
        </label>
        <label>边界类型
          <select name="type" id="subType">
            <option value="rect">矩形（两个对角点）</option>
            <option value="polygon">多边形（顶点列表）</option>
          </select>
        </label>

        <div data-group="rect" class="grid2">
          <label>对角点1 纬度
            <input name="lat1" type="number" step="any" placeholder="40.0010" required>
          </label>
          <label>对角点1 经度
            <input name="lng1" type="number" step="any" placeholder="116.3378" required>
          </label>
          <label>对角点2 纬度
            <input name="lat2" type="number" step="any" placeholder="40.0018" required>
          </label>
          <label>对角点2 经度
            <input name="lng2" type="number" step="any" placeholder="116.3390" required>
          </label>
        </div>

        <div data-group="polygon">
          <label>多边形顶点（每行一个：纬度,经度，首尾须闭合）
            <textarea name="vertices" rows="3"></textarea>
          </label>
        </div>

        <label style="display:flex;align-items:center;gap:6px">
          <input type="checkbox" name="confirmOverlap" value="true" style="width:auto;margin:0">
          确认与同作业区已有分区重叠（不勾则后端拒绝）
        </label>
        <p class="meta" id="subHint">
          分区用矩形最快：点地图两次分别取两个对角点即可。
        </p>
        <button type="submit">${not empty editSub ? '保存分区修改' : '建档分区'}</button>
      </form>

      <%-- 已有分区：一行一个，紧凑展示编号/父区/负责人/状态/版本，并提供编辑与停用入口 --%>
      <div class="sub-list">
        <h3>已有分区 <span class="meta">（${subAreaScoped ? '当前作业区' : '本单位'} · 共 ${subList.size()} 个）</span></h3>
        <c:forEach var="s" items="${subList}">
          <div class="row">
            <span>
              <strong><c:out value="${s.name}"/></strong>
              <small class="meta">
                编号 <c:out value="${s.code}"/> · 父区 <c:out value="${s.area_name}"/> ·
                负责人 <c:out value="${empty s.manager_name ? '默认同父区' : s.manager_name}"/> · 版本 v${s.version}
              </small>
            </span>
            <span class="status ${s.state_code == 'ACTIVE' ? '' : 'warn'}">${s.state_code == 'ACTIVE' ? '启用' : '停用'}</span>
            <a class="button secondary" href="${ctx}/field/area?editSubId=${s.id}">编辑</a>
            <form method="post" action="${ctx}/field/subareas/${s.id}/state"
                  data-site-confirm="确认${s.state_code == 'ACTIVE' ? '停用' : '启用'}该分区？历史任务与证据保留。">
              <input type="hidden" name="state" value="${s.state_code == 'ACTIVE' ? 'INACTIVE' : 'ACTIVE'}">
              <button class="secondary" type="submit">${s.state_code == 'ACTIVE' ? '停用' : '启用'}</button>
            </form>
          </div>
        </c:forEach>
        <c:if test="${empty subList}"><p class="empty">还没有分区，可在上方建档。</p></c:if>
      </div>
    </section>
  </div>
</div>

<%-- defer：解析完 DOM 再执行；先 Leaflet 再业务脚本（业务脚本依赖全局 L） --%>
<script defer src="${ctx}/lib/leaflet/leaflet.js"></script>
<script defer src="${ctx}/field-area.js"></script>
<%@ include file="common/footer.jspf" %>
