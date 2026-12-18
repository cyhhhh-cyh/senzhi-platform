<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%--
  发布走查任务（任务书 7(5)：先选作业区与执行范围，再设计走查点；发布时锁定空间范围、要求与区域版本）

  页面组成：
    ① 任务基本信息（编号、名称、项目、目标物种、调查目标、优先级、起止时间）
    ② 执行范围与执行人（作业区 → 分区 → 执行人，必须显式指定执行人）
    ③ 地图选点（本地 Leaflet + 已选作业区/分区边界；点击地图把点追加到计划点文本框）
    ④ 计划点文本（每行：名称,纬度,经度,半径米[,是否必到,最少照片数[,现场说明]]）

  安全：所有来自数据库的名称用 <c:out> 输出；地图交互在外部 field-new.js（CSP 禁止内联脚本）。
  说明：发布后任务进入「待接收」，执行人接收 → 待开始 → 开始执行 → 进行中。
--%>
<c:set var="pageTitle" value="发布走查任务"/>
<c:set var="section" value="field"/>
<%@ include file="common/header.jspf" %>
  <h1>发布走查任务</h1>
  <link rel="stylesheet" href="${ctx}/lib/leaflet/leaflet.css"/>
  <link rel="stylesheet" href="${ctx}/field-area.css"/>
  <section class="card">
    <form class="form" method="post" action="${ctx}/field/tasks" id="planForm">
      <div class="two-panels">
        <div>
          <h2>任务信息</h2>
          <label>任务名称<input name="title" required maxlength="120" placeholder="校园花坛观察"></label>
          <label>任务编号（留空自动生成 T-日期-序号）
            <input name="taskNo" maxlength="40" placeholder="如 T-20261215-0001">
          </label>
          <label>调查项目
            <select name="projectId">
              <option value="">不关联项目</option>
              <c:forEach var="p" items="${projects}">
                <option value="${p.id}"><c:out value="${p.name}"/></option>
              </c:forEach>
            </select>
          </label>
          <label>目标物种（空 = 待鉴定）
            <select name="targetSpecies">
              <option value="">待鉴定</option>
              <c:forEach var="sp" items="${speciesList}">
                <option value="${sp.id}"><c:out value="${sp.cn}"/></option>
              </c:forEach>
            </select>
          </label>
          <label>调查目标<input name="surveyGoal" maxlength="300" placeholder="例如：摸清东山样地鸟类与叶片病害情况"></label>
          <label>材料要求<input name="materialReq" maxlength="300" placeholder="例如：每点至少 1 张全景照，记录生境与数量"></label>
          <label>优先级
            <select name="priority">
              <option value="高">高</option>
              <option value="中" selected>中</option>
              <option value="低">低</option>
            </select>
          </label>
          <label>起止时间（选填，格式 yyyy-MM-dd）
            <input name="startDate" type="date">
            <input name="endDate" type="date">
          </label>
        </div>
        <div>
          <h2>执行范围与执行人</h2>
          <label>作业区（任务必须关联作业区）
            <select name="areaId" id="areaSelect" required>
              <option value="">选择作业区</option>
              <c:forEach var="a" items="${areas}">
                <option value="${a.id}"><c:out value="${a.name}"/>（<c:out value="${a.habitat}"/>）</option>
              </c:forEach>
            </select>
          </label>
          <label>执行范围（分区可选，不选 = 整个作业区）
            <select name="subAreaId" id="subSelect">
              <option value="">整个作业区</option>
              <c:forEach var="s" items="${subs}">
                <option value="${s.id}" data-area="${s.area_id}"><c:out value="${s.area_name}"/> / <c:out value="${s.name}"/></option>
              </c:forEach>
            </select>
          </label>
          <label>执行人（必须指定）
            <select name="workerId" id="workerSelect" required>
              <option value="">选择执行人</option>
              <c:forEach var="r" items="${rangers}">
                <option value="${r.id}"><c:out value="${r.display_name}"/></option>
              </c:forEach>
            </select>
          </label>
          <label>执行方式
            <select name="taskMode">
              <option value="GROUND">地面走查</option>
              <option value="DRONE">无人机巡查（加分项）</option>
            </select>
          </label>
          <label>任务说明<textarea name="note" maxlength="400" placeholder="每个点拍一张，记录环境和特征。"></textarea></label>
          <p class="meta">发布后任务状态为「待接收」，执行人接收后进入「待开始」，点击开始执行才进入「进行中」。</p>
        </div>
      </div>

      <h2>地图选点</h2>
      <section class="card map-card">
        <div class="map-toolbar">
          <strong>地图选点与拖拽调整</strong>
          <span class="meta">先选作业区/分区，地图会画出对应边界；点地图新增计划点，拖动地图上的圆点可微调坐标，变化会同步写回下方文本框。</span>
          <span class="map-actions">
            <button type="button" class="secondary" id="taskBoundaryModeBtn">画任务边界（点地图）</button>
            <button type="button" class="secondary" id="clearTaskBoundaryBtn">清空任务边界</button>
            <button type="button" class="secondary" id="clearPickBtn">清空全部计划点</button>
            <span class="meta coord-tag">坐标系：WGS84</span>
          </span>
        </div>
        <div id="planMap" class="area-map"
             data-areas="<c:out value='${areasJson}'/>"
             data-subs="<c:out value='${subsJson}'/>"></div>
        <p class="meta" id="planMapHint">尚未在地图上取点。</p>
      </section>

      <label>计划点（每行一个：名称,纬度,经度,到达半径米[,是否必到,最少照片数[,现场说明]]）
        <textarea name="points" id="pointsText" required rows="4" placeholder="林缘入口,40.00140,116.33840,80&#10;水岸步道,40.00210,116.33930,80,是,1,水岸巡查"></textarea>
      </label>
      <p class="meta">计划点由你自行设计：可以点地图取点、拖动圆点调整，也可以直接按格式手填；本页不预置任何计划点，至少填 1 个。
        每个点默认「必到、至少 1 张照片」。需要调整时追加「是否必到（是/否）,最少照片数」，第 7 列现场说明可再追加。
        发布时锁定空间范围与区域版本；发布后计划不能直接修改，确需调整由带队人「重开计划」生成新版本。</p>

      <%-- 可选：在所选作业区/分区内再圈一个任务多边形（每行 纬度,经度，首尾闭合）。
           留空表示整个所选范围；填了则计划点必须落在多边形内，服务端会校验。 --%>
      <label>任务边界多边形（选填，每行：纬度,经度，首尾须闭合）
        <textarea name="taskBoundary" id="taskBoundaryText" rows="3"
                  placeholder="40.0008,116.3378&#10;40.0008,116.3394&#10;40.0028,116.3394&#10;40.0008,116.3378"></textarea>
      </label>
      <p class="meta">不填 = 整个所选作业区/分区都是执行范围；填写后任务只在多边形内进行，顶点与计划点都不得越出所选范围。</p>
      <button type="submit">发布任务</button>
    </form>
  </section>

  <script defer src="${ctx}/lib/leaflet/leaflet.js"></script>
  <script defer src="${ctx}/field-new.js"></script>
<%@ include file="common/footer.jspf" %>
