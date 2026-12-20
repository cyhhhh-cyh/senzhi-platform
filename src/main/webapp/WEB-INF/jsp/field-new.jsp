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
<c:set var="editing" value="${not empty editTask}"/>
<c:set var="pageTitle" value="${editing ? '编辑任务计划' : '发布走查任务'}"/>
<c:set var="section" value="field"/>
<%@ include file="common/header.jspf" %>
  <h1>${editing ? '编辑任务计划' : '发布走查任务'}</h1>
  <c:if test="${editing}">
    <p class="meta">当前为草稿 · 计划版本 v${editTask.plan_version} · 任务编号 <c:out value="${editTask.task_no}"/>；保存后仍为草稿，确认无误后点「发布任务」重新发布。</p>
  </c:if>
  <c:set var="curTitle" value="${editing ? editTask.title : ''}"/>
  <c:set var="curTaskNo" value="${editing ? editTask.task_no : ''}"/>
  <c:set var="curProjectId" value="${editing ? editTask.project_id : ''}"/>
  <c:set var="curSpeciesId" value="${editing ? editTask.target_species : ''}"/>
  <c:set var="curSurveyGoal" value="${editing ? editTask.survey_goal : ''}"/>
  <c:set var="curMaterialReq" value="${editing ? editTask.material_req : ''}"/>
  <c:set var="curSampleReq" value="${editing ? editTask.sample_req : ''}"/>
  <c:set var="curPriority" value="${editing ? editTask.priority : '中'}"/>
  <c:set var="curStartDate" value="${editing ? editStartDate : ''}"/>
  <c:set var="curEndDate" value="${editing ? editEndDate : ''}"/>
  <c:set var="curAreaId" value="${editing ? editTask.area_id : ''}"/>
  <c:set var="curSubAreaId" value="${editing ? editTask.sub_area_id : ''}"/>
  <c:set var="curWorkerId" value="${editing ? editTask.worker_id : ''}"/>
  <c:set var="curTaskMode" value="${editing ? editTask.task_mode : 'GROUND'}"/>
  <c:set var="curNote" value="${editing ? editTask.brief : ''}"/>
  <c:set var="curPoints" value="${editing ? editPointsText : ''}"/>
  <c:set var="curTaskBoundary" value="${editing ? editTaskBoundaryText : ''}"/>
  <c:set var="curCensus" value="${editing ? editCensusText : ''}"/>
  <c:set var="curFlightLines" value="${editing ? editFlightLinesText : ''}"/>
  <c:set var="curTakeoffLat" value="${(editing and editTask.takeoff_lat != null) ? editTask.takeoff_lat : ''}"/>
  <c:set var="curTakeoffLng" value="${(editing and editTask.takeoff_lng != null) ? editTask.takeoff_lng : ''}"/>
  <c:set var="curImageReq" value="${editing ? editTask.image_req : ''}"/>
  <c:set var="curExecTime" value="${editing ? editTask.exec_time : ''}"/>
  <c:set var="curLineName" value="${editing ? editLineName : 'L1'}"/>
  <link rel="stylesheet" href="${ctx}/lib/leaflet/leaflet.css"/>
  <link rel="stylesheet" href="${ctx}/field-area.css"/>
  <section class="card">
    <form class="form" method="post" action="${ctx}/field/tasks" id="planForm">
      <c:if test="${editing}"><input type="hidden" name="editTaskId" value="<c:out value='${editTask.id}'/>"></c:if>
      <div class="two-panels">
        <div>
          <h2>任务信息</h2>
          <label>任务名称<input name="title" required maxlength="120" placeholder="校园花坛观察" value="<c:out value='${curTitle}'/>"></label>
          <label>任务编号（留空自动生成 T-日期-序号；编辑草稿时保持不变）
            <input name="taskNo" maxlength="40" placeholder="如 T-20261215-0001" value="<c:out value='${curTaskNo}'/>" ${editing ? 'readonly' : ''}>
          </label>
          <label>调查项目
            <select name="projectId">
              <option value="">不关联项目</option>
              <c:forEach var="p" items="${projects}">
                <option value="${p.id}" ${curProjectId == p.id ? 'selected' : ''}><c:out value="${p.name}"/></option>
              </c:forEach>
            </select>
          </label>
          <label>目标物种（空 = 待鉴定）
            <select name="targetSpecies">
              <option value="">待鉴定</option>
              <c:forEach var="sp" items="${speciesList}">
                <option value="${sp.id}" ${curSpeciesId == sp.id ? 'selected' : ''}><c:out value="${sp.cn}"/></option>
              </c:forEach>
            </select>
          </label>
          <label>调查目标<input name="surveyGoal" maxlength="300" placeholder="例如：摸清东山样地鸟类与叶片病害情况" value="<c:out value='${curSurveyGoal}'/>"></label>
          <label>材料要求<input name="materialReq" maxlength="300" placeholder="例如：每点至少 1 张全景照，记录生境与数量" value="<c:out value='${curMaterialReq}'/>"></label>
          <%-- 样本采集要求（任务书 7(6)）：图像、音频及植物样本要求可按任务另行设置；两种执行方式都可填。 --%>
          <label>样本采集要求（选填：图像 / 音频 / 植物样本）
            <input name="sampleReq" maxlength="200" placeholder="例如：每点 1 张全景 + 1 段鸟鸣音频；植物样本另附编号" value="<c:out value='${curSampleReq}'/>">
          </label>
          <label>优先级
            <select name="priority">
              <option value="高" ${curPriority == '高' ? 'selected' : ''}>高</option>
              <option value="中" ${curPriority == '中' ? 'selected' : ''}>中</option>
              <option value="低" ${curPriority == '低' ? 'selected' : ''}>低</option>
            </select>
          </label>
          <label>起止时间（选填，格式 yyyy-MM-dd）
            <input name="startDate" type="date" value="<c:out value='${curStartDate}'/>">
            <input name="endDate" type="date" value="<c:out value='${curEndDate}'/>">
          </label>
        </div>
        <div>
          <h2>执行范围与执行人</h2>
          <label>作业区（任务必须关联作业区）
            <select name="areaId" id="areaSelect" required>
              <option value="">选择作业区</option>
              <c:forEach var="a" items="${areas}">
                <option value="${a.id}" ${curAreaId == a.id ? 'selected' : ''}><c:out value="${a.name}"/>（<c:out value="${a.habitat}"/>）</option>
              </c:forEach>
            </select>
          </label>
          <label>执行范围（分区可选，不选 = 整个作业区）
            <select name="subAreaId" id="subSelect">
              <option value="">整个作业区</option>
              <c:forEach var="s" items="${subs}">
                <option value="${s.id}" data-area="${s.area_id}" ${curSubAreaId == s.id ? 'selected' : ''}><c:out value="${s.area_name}"/> / <c:out value="${s.name}"/></option>
              </c:forEach>
            </select>
          </label>
          <label>执行人（必须指定）
            <select name="workerId" id="workerSelect" required>
              <option value="">选择执行人</option>
              <c:forEach var="r" items="${rangers}">
                <option value="${r.id}" ${curWorkerId == r.id ? 'selected' : ''}><c:out value="${r.display_name}"/></option>
              </c:forEach>
            </select>
          </label>
          <label>执行方式
            <select name="taskMode" id="taskModeSelect">
              <option value="GROUND" ${curTaskMode == 'GROUND' ? 'selected' : ''}>地面走查</option>
              <option value="DRONE" ${curTaskMode == 'DRONE' ? 'selected' : ''}>无人机巡查（加分项）</option>
            </select>
          </label>
          <label>任务说明<textarea name="note" maxlength="400" placeholder="每个点拍一张，记录环境和特征。"><c:out value="${curNote}"/></textarea></label>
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
            <%-- 无人机巡查绘制工具（任务书 7(7)）：只在执行方式为「无人机巡查」时显示 --%>
            <span id="droneTools" hidden>
              <button type="button" class="secondary" id="censusModeBtn">画普查区域（点地图）</button>
              <button type="button" class="secondary" id="takeoffPickBtn">取起降点（点地图）</button>
              <button type="button" class="secondary" id="flightLineModeBtn">画计划样线（点地图）</button>
              <button type="button" class="secondary" id="clearDroneBtn">清空巡查绘制</button>
            </span>
            <button type="button" class="secondary" id="clearPickBtn">清空全部计划点</button>
            <span class="meta coord-tag">坐标系：WGS84</span>
          </span>
        </div>
        <div id="planMap" class="area-map"
             data-areas="<c:out value='${areasJson}'/>"
             data-subs="<c:out value='${subsJson}'/>"></div>
        <p class="meta" id="planMapHint">尚未在地图上取点。</p>
      </section>

      <%-- 地面走查计划点：无人机任务以普查区域、起降点和计划样线为核心，可不填走查点 --%>
      <div id="groundBlock">
        <label>计划点（每行一个：名称,纬度,经度,到达半径米[,是否必到,最少照片数[,现场说明]]）
          <textarea name="points" id="pointsText" required rows="4" placeholder="林缘入口,40.00140,116.33840,80&#10;水岸步道,40.00210,116.33930,80,是,1,水岸巡查"><c:out value="${curPoints}"/></textarea>
        </label>
        <p class="meta">计划点由你自行设计：可以点地图取点、拖动圆点调整，也可以直接按格式手填；本页不预置任何计划点，至少填 1 个。
          每个点默认「必到、至少 1 张照片」。需要调整时追加「是否必到（是/否）,最少照片数」，第 7 列现场说明可再追加。
          发布时锁定空间范围与区域版本；发布后计划不能直接修改，确需调整由带队人「重开计划」生成新版本。</p>
      </div>

      <%-- 无人机巡查计划（任务书 7(7)）：普查多边形、起降点、计划样线、影像要求与执行时间。
           只在执行方式选择「无人机巡查」时显示；所有几何都受所选作业区/分区（及任务边界）约束，后端统一校验。 --%>
      <div id="droneBlock" hidden>
        <h2>无人机巡查计划</h2>
        <div class="two-panels">
          <div>
            <label>普查区域多边形（每行：纬度,经度，首尾须闭合；顶点落在所选作业区/分区与任务边界内）
              <textarea name="censusBoundary" id="censusText" rows="4"
                        placeholder="40.00190,116.33880&#10;40.00190,116.33970&#10;40.00250,116.33970&#10;40.00250,116.33880&#10;40.00190,116.33880"><c:out value="${curCensus}"/></textarea>
            </label>
            <p class="meta">可点上方「画普查区域」后连续点地图追加顶点，也可直接手填；须落在所选执行范围（作业区或分区）与任务边界内。</p>
          </div>
          <div>
            <label>起降点纬度
              <input name="takeoffLat" id="takeoffLat" type="number" step="any" placeholder="点「取起降点」后自动填入" value="<c:out value='${curTakeoffLat}'/>">
            </label>
            <label>起降点经度
              <input name="takeoffLng" id="takeoffLng" type="number" step="any" placeholder="40.00195, 116.33890 等" value="<c:out value='${curTakeoffLng}'/>">
            </label>
            <p class="meta">起降点须在授权作业区（选择了分区时也须在分区）内；可点地图选取或手工填写。</p>
          </div>
        </div>
        <div class="two-panels">
          <div>
            <label>计划样线（每行：样线编号,纬度,经度；同一编号连续行按顺序连成一条，每条至少 2 个点）
              <textarea name="flightLines" id="flightLinesText" rows="4"
                        placeholder="L1,40.00195,116.33895&#10;L1,40.00245,116.33945&#10;L2,40.00240,116.33890&#10;L2,40.00200,116.33960"><c:out value="${curFlightLines}"/></textarea>
            </label>
            <p class="meta">可点「画计划样线」后在地图上连续取点：按下方「当前样线编号」写入文本，改编号后再点即开始下一条样线。</p>
          </div>
          <div>
            <label>当前样线编号（点地图画样线时写入此行编号）
              <input id="lineName" maxlength="30" value="<c:out value='${curLineName}'/>" placeholder="L1">
            </label>
            <label>影像要求（必填）
              <input name="imageReq" id="imageReq" maxlength="300" placeholder="例如：每架次至少 1 张航拍原图，覆盖普查区岸线植被" value="<c:out value='${curImageReq}'/>">
            </label>
            <label>执行时间（必填）
              <input name="execTime" id="execTime" maxlength="200" placeholder="例如：2026-12-12 09:00–11:00" value="<c:out value='${curExecTime}'/>">
            </label>
          </div>
        </div>
      </div>

      <%-- 可选：在所选作业区/分区内再圈一个任务多边形（每行 纬度,经度，首尾闭合）。
           留空表示整个所选范围；填了则计划点必须落在多边形内，服务端会校验。 --%>
      <label>任务边界多边形（选填，每行：纬度,经度，首尾须闭合）
        <textarea name="taskBoundary" id="taskBoundaryText" rows="3"
                  placeholder="40.0008,116.3378&#10;40.0008,116.3394&#10;40.0028,116.3394&#10;40.0008,116.3378"><c:out value="${curTaskBoundary}"/></textarea>
      </label>
      <p class="meta">不填 = 整个所选作业区/分区都是执行范围；填写后任务只在多边形内进行，顶点与计划点都不得越出所选范围。</p>
      <button type="submit">${editing ? '保存计划修改' : '发布任务'}</button>
    </form>
  </section>

  <script defer src="${ctx}/lib/leaflet/leaflet.js"></script>
  <script defer src="${ctx}/field-new.js"></script>
<%@ include file="common/footer.jspf" %>
