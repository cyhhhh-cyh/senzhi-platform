<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%--
  任务详情页（现场采集、核验与验收导出的主战场）
  对应 URL：/field/tasks/{id}，由 FieldController.detail() 渲染

  这一页把任务的全生命周期都放上了：
    · 顶部：状态、执行方式、编号、发布人与执行人、项目、目标物种、计划版本、执行范围与边界快照
    · 左侧：计划点与采集情况（核验结果、照片/音频、观察记录、历史版本）、任务事件（审计链）
    · 右侧：按角色与任务状态出现不同的操作卡片 —— 接收、拒收、开始执行、采集、送验、
      核验例外、验收、取消、重新分派、重开计划、发布草稿、无人机架次

  安全（任务书 8(3)：文本输出应转义）：页面里所有来自数据库/用户输入的文本都用 <c:out>
  输出；不能直接写 ${task.title}，否则任务名里塞 script 标签时会被浏览器执行。
  CSP 禁止内联脚本/内联事件：采集表单的 GPS/地图/草稿逻辑由外部 field-task.js 用 data-* 绑定。

  显示条件不是安全边界：真正的权限校验在后端 require()/task()/org_code 条件上；
  前端只是按状态把「此刻能做的事」摆出来，避免点了报错。
--%>
<c:set var="pageTitle" value="${task.title}"/>
<c:set var="section" value="field"/>
<%@ include file="common/header.jspf" %>
  <%-- 外部脚本与本地 Leaflet（断网可用，CSP 禁止内联脚本） --%>
  <link rel="stylesheet" href="${ctx}/lib/leaflet/leaflet.css"/>
  <link rel="stylesheet" href="${ctx}/field-area.css"/>
  <script defer src="${ctx}/lib/leaflet/leaflet.js"></script>
  <script defer src="${ctx}/field-task.js"></script>
  <h1><c:out value="${task.title}"/></h1>
  <p class="meta">
    <%-- 状态中文：states 由 FieldController 塞进 Model（DRAFT/ASSIGNED/PENDING_START/...） --%>
    <span class="status ${task.state_code == 'RETURNED' || task.state_code == 'REJECTED' || task.state_code == 'CANCELLED' ? 'warn' : ''}">${empty states[task.state_code] ? task.state_code : states[task.state_code]}</span>
    <span class="status">${task.task_mode == 'DRONE' ? '无人机巡查' : '地面走查'}</span>
    <c:if test="${not empty task.task_no}"><span class="meta">编号 <c:out value="${task.task_no}"/></span></c:if>
    <c:if test="${not empty task.plan_version}"><span class="meta">计划版本 v${task.plan_version}</span></c:if>
    <c:if test="${not empty task.area_version}"><span class="meta">区域版本 v${task.area_version}</span></c:if>
    <%-- 导出 CSV 只对带队人/管理员开放（后端 FieldApi.export 会拒绝队员）；统计与导出队员看自己的任务 --%>
    <c:if test="${mgr}">
      <a href="${ctx}/field/tasks/${task.id}/export">导出 CSV</a>
    </c:if>
    <a href="${ctx}/field/report?areaId=${task.area_id}">${ranger ? '统计与导出（仅本人任务）' : '统计与导出'}</a>
  </p>
  <%-- 任务概要：作业区、分区、负责人、执行人、优先级、起止日期、项目、目标物种、说明 --%>
  <p class="meta">
    <c:out value="${task.area_name}"/>
    <c:if test="${not empty task.sub_area_name}"> / <c:out value="${task.sub_area_name}"/></c:if>
    （执行范围：${task.exec_scope == 'SUB' ? '分区' : '整个作业区'}）
    · 发布人 <c:out value="${task.manager_name}"/> · 执行人 <c:out value="${task.worker_name}"/>
    · 优先级 ${task.priority}
    <c:if test="${not empty task.start_date}"> · ${task.start_date} ~ ${task.end_date}</c:if>
    <c:if test="${not empty task.project_name}"> · 项目 <c:out value="${task.project_name}"/></c:if>
    <c:if test="${not empty task.target_cn}"> · 目标物种 <c:out value="${task.target_cn}"/></c:if>
    <br><c:out value="${task.brief}"/>
  </p>
  <c:if test="${not empty task.survey_goal}"><p class="meta">调查目标：<c:out value="${task.survey_goal}"/></p></c:if>
  <c:if test="${not empty task.material_req}"><p class="meta">材料要求：<c:out value="${task.material_req}"/></p></c:if>
  <c:if test="${not empty task.sample_req}"><p class="meta">样本采集要求：<c:out value="${task.sample_req}"/></p></c:if>
  <p class="meta">
    边界快照：${task.has_snapshot ? '发布时已锁定（边界与区域版本随任务保存）' : '未锁定（草稿尚未发布）'}
  </p>
  <%-- 任务被退回时给队员的提示。correction_required 是后端算出来的：
       最近一条事件是「退回补正」而不是「提交点位」时才为 true，
       防止已经补交过的任务还一直提示「请补交」。 --%>
  <c:if test="${task.correction_required}"><p class="notice">任务被退回，请按带队人意见补交点位材料。</p></c:if>

  <div class="two-cols">
    <div>
      <%-- 无人机架次：只有 DRONE 模式的任务、队员、且任务进行中才显示（加分项仅保留已有架次记录） --%>
      <c:if test="${task.task_mode == 'DRONE' and ranger and (task.state_code == 'ACTIVE' or task.state_code == 'RETURNED')}">
        <section class="card">
          <h2>记录无人机架次</h2>
          <p class="meta">按架次记录编号、执行人、起止时间、现场说明与异常情况，可上传原始影像（原图单独留存，不以识别结果图覆盖）。</p>
          <form class="form" method="post" action="${ctx}/field/tasks/${task.id}/flights" enctype="multipart/form-data">
            <div class="grid2">
              <label>起飞时间<input name="start" required placeholder="例如 14:30"></label>
              <label>降落时间<input name="end" required placeholder="例如 14:55"></label>
            </div>
            <label>现场说明<textarea name="note" maxlength="400"></textarea></label>
            <label>异常情况（无则留空）<input name="abnormal" maxlength="300" placeholder="如：局部阵风、返航提前"></label>
            <label>航拍影像（选填，原图单独留存）<input type="file" name="file" accept="image/jpeg,image/png"></label>
            <button type="submit">记录架次</button>
          </form>
        </section>
      </c:if>
      <%-- 架次列表：有架次就显示，谁都看得到 --%>
      <c:if test="${not empty task.flights}">
        <section class="card">
          <h2>无人机架次</h2>
          <c:forEach var="f" items="${task.flights}">
            <div class="cand">
              <span><strong><c:out value="${f.pilot}"/></strong><small class="meta"><c:out value="${f.start_time}"/> - <c:out value="${f.end_time}"/> · 计划 v${f.plan_version} · <c:out value="${f.note}"/><c:if test="${not empty f.abnormal}"> · 异常：<c:out value="${f.abnormal}"/></c:if></small></span>
              <c:if test="${f.has_image}">
                <img class="img-frame" style="max-width:110px" src="${ctx}/api/field/tasks/${task.id}/flights/${f.id}/image" alt="航拍">
              </c:if>
            </div>
          </c:forEach>
        </section>
      </c:if>
      <section class="card">
        <h2>计划点与采集情况</h2>
        <%-- 遍历任务的计划点。每个点显示：名称、计划坐标、半径、必到/可选、
             最少照片数、已传照片数；采集过就显示实测坐标、来源、距离、核验结果、观察记录 --%>
        <c:forEach var="p" items="${task.points}">
          <div class="cand" style="align-items:flex-start">
            <span style="flex:1">
              <strong><c:out value="${p.label}"/></strong>
              <%-- 计划坐标注意顺序：前端显示是「经度, 纬度」 --%>
              <small class="meta">计划坐标 ${p.lng}, ${p.lat} · 半径 ${p.radius} 米 ·
                ${p.must_visit ? '必到' : '可选点'} · 要求 ≥ ${p.min_photos} 张 · 已传 ${p.photo_count} 张
                <c:if test="${p.audio_count != null and p.audio_count > 0}"> · 音频 ${p.audio_count} 段</c:if>
              </small>
              <c:if test="${not empty p.note}"><br><small class="meta">现场说明：<c:out value="${p.note}"/></small></c:if>
              <%-- visit_id 不为空 = 这个点已经采集过 --%>
              <c:if test="${p.visit_id != null}">
                <p class="meta">采集坐标 ${p.actual_lng}, ${p.actual_lat} · ${p.source_type} ·
                  <c:if test="${not empty p.crs and p.crs != 'WGS84'}">原始坐标系 ${p.crs}（原始 ${p.raw_lng}, ${p.raw_lat}）· </c:if>
                  距计划点 ${p.distance_m} 米 ·
                  <%-- 核验结果：VERIFIED 定位通过 / EXCEPTION 定位例外待核验 / APPROVED 例外已核验 --%>
                  <span class="status ${p.result_code == 'EXCEPTION' ? 'warn' : ''}">${p.result_code}</span>
                  <%-- check_note 是带队人核验例外时填的依据 --%>
                  ${p.check_note != null ? '·' : ''}<c:out value="${p.check_note}"/>
                  <br>${p.captured} · 定位精度 ${p.accuracy_m != null ? p.accuracy_m : '无'} 米
                  <c:if test="${not empty p.fix_reason}"> · 补位原因：<c:out value="${p.fix_reason}"/></c:if>
                  <br>现场说明：<c:out value="${p.note}"/>
                </p>
                <p class="meta">观察记录：
                  日期 ${p.obs_date != null ? p.obs_date : '-'} ·
                  生境 <c:out value="${empty p.obs_habitat ? '-' : p.obs_habitat}"/> ·
                  数量 ${p.obs_quantity != null ? p.obs_quantity : '-'} ·
                  行为 <c:out value="${empty p.obs_behavior ? '-' : p.obs_behavior}"/> ·
                  暂定物种 <c:out value="${p.obs_pending ? '待鉴定' : (empty p.obs_species ? '-' : p.obs_species)}"/>
                </p>
              </c:if>
            </span>
            <%-- 采集过就显示现场照片/音频。接口是 FieldApi.photo，
                 带 visit 参数指定看哪一版（换过照片时旧版在 visit_archive 里） --%>
            <c:if test="${p.visit_id != null}">
              <c:forEach var="ph" items="${p.photos}">
                <c:if test="${ph.mime == null or ph.mime == '' or (not ph.mime.startsWith('audio'))}">
                  <img class="img-frame" style="max-width:150px" src="${ctx}/api/field/tasks/${task.id}/points/${p.id}/photo?visit=${p.visit_id}&ord=${ph.ord}" alt="现场照片">
                </c:if>
              </c:forEach>
              <c:forEach var="ph" items="${p.photos}">
                <c:if test="${ph.mime != null and ph.mime.startsWith('audio')}">
                  <audio controls style="max-width:220px" src="${ctx}/api/field/tasks/${task.id}/points/${p.id}/photo?visit=${p.visit_id}&ord=${ph.ord}"></audio>
                </c:if>
              </c:forEach>
            </c:if>
          </div>
          <%-- 历史采集版本：重采后旧版本进入 visit_archive，证据不覆盖 --%>
          <c:if test="${not empty p.history}">
            <details>
              <summary>历史版本（${p.history.size()} 条，旧证据保留）</summary>
              <c:forEach var="h" items="${p.history}">
                <p class="meta">
                  版本 ${h.plan_version != null ? 'v' + h.plan_version : '-'} · ${h.source_type} · ${h.captured} ·
                  距计划点 ${h.distance_m} 米 · ${h.result_code}
                  <c:if test="${not empty h.note}"> · <c:out value="${h.note}"/></c:if>
                </p>
              </c:forEach>
            </details>
          </c:if>
          <%--
            提交点位表单。显示条件三合一：
              ranger               当前是队员
              ACTIVE 或 RETURNED    任务进行中或被退回
            已采集的点也可以重采（覆盖当前版本，旧版本归档保留证据）——任务书要求照片可重拍。
          --%>
          <c:if test="${ranger and (task.state_code == 'ACTIVE' or task.state_code == 'RETURNED')}">
            <%-- details/summary：折叠面板，避免一屏堆满表单 --%>
            <details>
              <summary>${p.visit_id == null ? '提交这个点位' : '重采这个点位（旧版本归档保留）'}</summary>
              <%-- multipart/form-data：这个表单要上传照片/音频 --%>
              <form class="form visit-form" method="post" data-point-id="${p.id}"
                    data-plan-lat="${p.lat}" data-plan-lng="${p.lng}" data-plan-radius="${p.radius}"
                    action="${ctx}/field/tasks/${task.id}/points/${p.id}/visit" enctype="multipart/form-data">
                <label>位置来源
                  <%-- 四种来源。只有 GPS 可能通过核验；MAP 地图选点、MANUAL 手工输入、
                       DEMO 教学模拟都必然进 EXCEPTION，必须写清原因并等带队人核验 --%>
                  <select name="source">
                    <option value="GPS">设备定位</option>
                    <option value="MAP">地图选点</option>
                    <option value="MANUAL">手工输入</option>
                    <option value="DEMO">教学模拟</option>
                  </select>
                </label>
                <label>原始坐标系
                  <select name="crs">
                    <option value="WGS84">WGS84（默认）</option>
                    <option value="GCJ02">GCJ02（高德/腾讯）</option>
                    <option value="BD09">BD09（百度）</option>
                  </select>
                </label>
                <p class="actions" style="margin:0 0 10px">
                  <button type="button" class="secondary" data-fill-gps>获取设备位置</button>
                  <button type="button" class="secondary" data-fill-map>在地图上选点</button>
                  <button type="button" class="secondary" data-fill-demo>使用教学坐标</button>
                </p>
                <p class="meta" data-gps-status hidden></p>
                <p class="actions" style="margin:0">
                  <label>纬度<input name="lat" type="number" step="any" required></label>
                  <label>经度<input name="lng" type="number" step="any" required></label>
                  <label>精度(米)<input name="accuracy" type="number" step="any"></label>
                </p>
                <label>定位时间<input name="locatedAt" maxlength="30" placeholder="默认当前时间 yyyy-MM-dd HH:mm"></label>
                <div id="pickMapBox-${p.id}" class="pick-map-box" hidden>
                  <div class="pick-map" id="pickMap-${p.id}" style="height:220px"></div>
                  <p class="meta">点击地图取实测坐标（来源自动设为「地图选点」）；蓝点为计划点，绿点为实测点。</p>
                </div>
                <label>补位原因（非 GPS 来源必填）<textarea name="fixReason" maxlength="300" placeholder="例如：手机无信号，按现场旗标补位"></textarea></label>
                <label>现场照片（1–5 张，可多选）
                  <input type="file" name="files" multiple accept="image/jpeg,image/png">
                </label>
                <label>现场音频（选填，mp3/wav/m4a/ogg）
                  <input type="file" name="audio" accept="audio/*">
                </label>
                <label>现场说明<textarea name="note" required maxlength="500"></textarea></label>
                <fieldset>
                  <legend>观察记录</legend>
                  <label>观察日期<input name="obsDate" type="date"></label>
                  <label>生境<input name="obsHabitat" maxlength="100" placeholder="例如：林缘灌丛"></label>
                  <label>数量<input name="obsQuantity" type="number" min="0" max="100000"></label>
                  <label>行为说明<input name="obsBehavior" maxlength="200" placeholder="例如：觅食、鸣叫"></label>
                  <label>暂定物种<input name="obsSpecies" maxlength="100"></label>
                  <label style="display:flex;align-items:center;gap:6px">
                    <input type="checkbox" name="obsPending" value="true" style="width:auto;margin:0">
                    待鉴定（勾选后暂定物种可留空）
                  </label>
                </fieldset>
                <div class="upload-progress" data-progress hidden><span>上传中…</span><progress max="100" value="0"></progress></div>
                <p class="actions" style="margin:6px 0 0">
                  <button type="submit">提交点位材料</button>
                  <button type="button" class="secondary" data-save-draft>保存本地草稿</button>
                  <button type="button" class="secondary" data-clear-draft>清空草稿</button>
                  <span class="meta" data-draft-status></span>
                </p>
                <p class="notice" data-fail-tip hidden>网络或校验失败：已保留本地草稿，可修正后重试。</p>
              </form>
            </details>
          </c:if>
          <%--
            核验定位例外表单。显示条件：
              mgr                    带队人或管理员
              ACTIVE 或 RETURNED     任务在进行中
              p.result_code == EXCEPTION  这个点定位没通过
            核验通过后 result_code 变成 APPROVED，队员才能送验。
          --%>
          <c:if test="${mgr and (task.state_code == 'ACTIVE' or task.state_code == 'RETURNED') and p.result_code == 'EXCEPTION'}">
            <details>
              <summary class="status warn">核验定位例外</summary>
              <form class="form" method="post" action="${ctx}/field/tasks/${task.id}/points/${p.id}/approve">
                <%-- visitId 隐藏字段：把当前要核验的那一版采集记录 id 传给后端，
                     后端据此定位具体记录，防止队员换过照片后核验到旧版本 --%>
                <input type="hidden" name="visitId" value="${p.visit_id}">
                <label>核验依据<textarea name="note" required maxlength="400"></textarea></label>
                <button type="submit">核验通过</button>
              </form>
            </details>
          </c:if>
        </c:forEach>
        <c:if test="${empty task.points}"><p class="empty">没有计划点。</p></c:if>
      </section>

      <section class="card">
        <h2>任务事件</h2>
        <%-- 任务事件 = 审计链。每次状态变更、每次提交都会往 field_event 插一条。
             时间正序显示，能看到整个任务从发布到验收的完整轨迹。
             history 由 FieldApi.detail() 查询并带上操作人姓名。 --%>
        <ol class="timeline">
          <c:forEach var="e" items="${task.history}">
            <li><p class="meta"><b><c:out value="${e.actor_name}"/></b> · <c:out value="${e.action_name}"/> · ${e.created}</p><p><c:out value="${e.body}"/></p></li>
          </c:forEach>
        </ol>
      </section>

      <%-- 验收记录：每次验收结论与快照（任务书 7(8)：验收完整性复核与归档） --%>
      <c:if test="${not empty task.acceptances}">
        <section class="card">
          <h2>验收记录</h2>
          <c:forEach var="ac" items="${task.acceptances}">
            <div class="cand">
              <span>
                <strong>${ac.result == 'DONE' ? '验收通过' : '退回补正'}</strong>
                <small class="meta"><c:out value="${ac.reviewer_name}"/> · ${ac.created} · <c:out value="${ac.note}"/></small>
              </span>
            </div>
          </c:forEach>
        </section>
      </c:if>
    </div>

    <div>
      <%-- 任务边界与点位对照地图：计划点（蓝）与采集点（绿），由 field-task.js 渲染。
           放在右栏顶部，利用右栏下方空余高度，避免地图独占整行把页面拉长。 --%>
      <section class="card map-card">
        <h2>任务地图</h2>
        <div id="taskMap" class="area-map task-map" data-task="<c:out value='${planJson}'/>"></div>
        <p class="meta">深绿虚线为作业区/分区边界，暖色虚线为任务边界多边形（选填，在所选范围内进一步圈定执行范围），
          蓝点为计划点，绿点为已采点；无人机任务另画普查区域（橙红虚线）、计划样线（紫色）与起降点（红点）；
          底图为本地经纬网格（WGS84，离线可用）。</p>
      </section>

      <%-- 无人机巡查计划（任务书 7(7)）：发布时锁定的普查区域、起降点、计划样线、
           影像要求与执行时间；区域与样线都在所选执行范围内，页面只读展示。 --%>
      <c:if test="${task.task_mode == 'DRONE'}">
        <section class="card">
          <h2>无人机巡查计划</h2>
          <div class="cand">
            <span><strong>普查区域</strong>
              <small class="meta">
                <c:choose>
                  <c:when test="${not empty task.survey_boundary_json}">已设置（多边形顶点见任务地图）</c:when>
                  <c:otherwise>未设置</c:otherwise>
                </c:choose>
              </small>
            </span>
          </div>
          <div class="cand">
            <span><strong>起降点</strong>
              <small class="meta">
                <c:choose>
                  <c:when test="${not empty task.takeoff_lat and not empty task.takeoff_lng}">
                    <c:out value="${task.takeoff_lat}"/>, <c:out value="${task.takeoff_lng}"/>（WGS84，授权作业区内）
                  </c:when>
                  <c:otherwise>未设置</c:otherwise>
                </c:choose>
              </small>
            </span>
          </div>
          <div class="cand">
            <span><strong>计划样线</strong>
              <small class="meta">
                <c:choose>
                  <c:when test="${not empty task.flight_lines}">
                    <c:forEach var="ln" items="${task.flight_lines}" varStatus="st">
                      <c:if test="${st.index > 0}">；</c:if><c:out value="${ln.name}"/>（<c:out value="${fn:length(ln.vertices)}"/> 点）
                    </c:forEach>
                  </c:when>
                  <c:otherwise>未设置</c:otherwise>
                </c:choose>
              </small>
            </span>
          </div>
          <c:if test="${not empty task.image_req}"><p class="meta">影像要求：<c:out value="${task.image_req}"/></p></c:if>
          <c:if test="${not empty task.exec_time}"><p class="meta">执行时间：<c:out value="${task.exec_time}"/></p></c:if>
          <c:if test="${not empty task.sample_req}"><p class="meta">样本采集要求：<c:out value="${task.sample_req}"/></p></c:if>
          <c:if test="${not empty task.summary}"><p class="meta">现场总结：<c:out value="${task.summary}"/></p></c:if>
        </section>
      </c:if>

      <%-- 无人机任务样本中心（任务书 7(7)/(8)）：原图、自动识别候选与计数、专家复核状态；
           原图链接打开原始影像，不以识别结果图覆盖。 --%>
      <c:if test="${task.task_mode == 'DRONE' and not empty task.samples}">
        <section class="card">
          <h2>任务样本中心</h2>
          <c:forEach var="s" items="${task.samples}">
            <div class="cand">
              <span>
                <strong><c:out value="${s.owner_name}"/></strong>
                <small class="meta">
                  <c:choose>
                    <c:when test="${not empty s.flight_time}">架次 ${s.flight_time}</c:when>
                    <c:otherwise>未关联架次</c:otherwise>
                  </c:choose>
                  · ${s.created}
                  · 状态：
                  <c:choose>
                    <c:when test="${s.state_code == 'CONFIRMED'}">专家确认</c:when>
                    <c:when test="${s.state_code == 'PENDING'}">待专家复核</c:when>
                    <c:when test="${s.state_code == 'MORE'}">需补材料</c:when>
                    <c:when test="${s.state_code == 'UNRESOLVED'}">暂不能确定</c:when>
                    <c:otherwise>已保存（自动识别）</c:otherwise>
                  </c:choose>
                  <c:if test="${s.count_est != null}"> · 识图计数 ${s.count_est}（模拟）</c:if>
                  <c:if test="${not empty s.model_name}"> · 模型 <c:out value="${s.model_name}"/></c:if>
                </small>
              </span>
              <c:if test="${s.has_original}">
                <a href="${ctx}/api/field/tasks/${task.id}/samples/${s.id}/original" target="_blank" rel="noopener">查看原图</a>
              </c:if>
              <c:if test="${not empty s.candidates}">
                <small class="meta">
                  候选：
                  <c:forEach var="c" items="${s.candidates}" varStatus="cs">
                    <c:if test="${cs.index > 0}">、</c:if><c:out value="${c.cn}"/><c:if test="${not empty c.latin}">（<c:out value="${c.latin}"/>）</c:if>
                  </c:forEach>
                </small>
              </c:if>
              <c:if test="${not empty s.note}"><small class="meta">说明：<c:out value="${s.note}"/></small></c:if>
              <c:if test="${s.owner_id == actor.id and s.state_code == 'SAVED'}">
                <form class="form" method="post" action="${ctx}/field/tasks/${task.id}/samples/${s.id}/request" style="margin-top:4px">
                  <label>申请专家复核（选填说明）<input name="why" maxlength="300" placeholder="如：候选中两种难以区分"></label>
                  <button type="submit" class="secondary">申请专家复核</button>
                </form>
              </c:if>
            </div>
          </c:forEach>
        </section>
      </c:if>

      <%-- 现场总结：无人机任务执行人在进行中/退回补正时填写（任务书 7(7)/(8)）。 --%>
      <c:if test="${task.task_mode == 'DRONE' and ranger and (task.state_code == 'ACTIVE' or task.state_code == 'RETURNED')}">
        <section class="card">
          <h3>现场总结</h3>
          <p class="meta">填写本次无人机巡查的现场情况、异常与结论；送验前必须填写，验收时核对。</p>
          <form class="form" method="post" action="${ctx}/field/tasks/${task.id}/summary">
            <label>现场总结<textarea name="summary" required maxlength="1000" rows="3"><c:out value="${task.summary}"/></textarea></label>
            <button type="submit">保存现场总结</button>
          </form>
        </section>
      </c:if>
      <%-- ============ 队员侧操作卡片 ============ --%>
      <%-- 接收：ASSIGNED（待接收）→ PENDING_START（待开始）；任务书 7(5) --%>
      <c:if test="${ranger and task.state_code == 'ASSIGNED'}">
        <section class="card">
          <h3>接收任务</h3>
          <p class="meta">接收后任务进入「待开始」，查看计划与边界后再点开始执行。</p>
          <form method="post" action="${ctx}/field/tasks/${task.id}/receive">
            <button type="submit">接收任务</button>
          </form>
        </section>
      </c:if>
      <%-- 开始执行：PENDING_START（待开始）→ ACTIVE（进行中）；兼容直接开始 --%>
      <c:if test="${ranger and (task.state_code == 'PENDING_START' or task.state_code == 'ASSIGNED')}">
        <section class="card">
          <h3>开始执行</h3>
          <form method="post" action="${ctx}/field/tasks/${task.id}/start">
            <button type="submit">开始现场采集</button>
          </form>
        </section>
      </c:if>
      <%-- 送验：ACTIVE 或 RETURNED 状态可送。
           后端会逐个检查必到点、照片数、定位例外是否都处理完 --%>
      <c:if test="${ranger and (task.state_code == 'ACTIVE' or task.state_code == 'RETURNED')}">
        <section class="card">
          <h3>送交验收</h3>
          <p class="meta">必到点都要有照片且张数达标，定位例外须先由带队人核验。</p>
          <form method="post" action="${ctx}/field/tasks/${task.id}/submit">
            <button type="submit">送交验收</button>
          </form>
        </section>
      </c:if>
      <%-- ============ 带队人侧操作卡片 ============ --%>
      <%-- 发布草稿：DRAFT → ASSIGNED，必须已指定执行人 --%>
      <c:if test="${mgr and task.state_code == 'DRAFT'}">
        <section class="card">
          <h3>发布草稿</h3>
          <p class="meta">当前为草稿（计划 v${task.plan_version}）。可直接发布，也可先点「编辑计划」修改执行范围、计划点/巡查样线、时间与要求；发布时锁定边界快照与区域版本，执行人必须为本单位有效队员。</p>
          <p class="actions"><a class="button secondary" href="${ctx}/field/new?editTaskId=${task.id}">编辑计划</a></p>
          <form method="post" action="${ctx}/field/tasks/${task.id}/publish">
            <button type="submit">发布任务</button>
          </form>
        </section>
      </c:if>
      <%-- 验收：只有 SUBMITTED 状态能验收。两个结论都必须写意见 --%>
      <c:if test="${mgr and task.state_code == 'SUBMITTED'}">
        <section class="card">
          <h3>验收</h3>
          <p class="meta">通过前系统复核：必到点已采、核验结果通过、照片数达标；不满足会指出具体点位。</p>
          <form class="form" method="post" action="${ctx}/field/tasks/${task.id}/review">
            <label>结论
              <select name="result"><option value="DONE">通过归档</option><option value="RETURNED">退回补正</option></select>
            </label>
            <label>验收意见<textarea name="note" required maxlength="400"></textarea></label>
            <button type="submit">提交验收</button>
          </form>
        </section>
      </c:if>
      <%-- 重开计划：尚未执行、未被验收的任务回到草稿（计划版本 +1） --%>
      <c:if test="${mgr and (task.state_code == 'ASSIGNED' or task.state_code == 'PENDING_START' or task.state_code == 'REJECTED')}">
        <section class="card">
          <h3>重开计划</h3>
          <p class="meta">把已发布但尚未执行的任务退回草稿，计划版本 +1；点击后会直接进入「编辑计划」页，改完再重新发布。执行人保留，也可重新分派。</p>
          <form method="post" action="${ctx}/field/tasks/${task.id}/reopen"
                data-site-confirm="确认重开计划？计划版本将 +1，任务回到草稿并进入编辑页。">
            <button class="secondary" type="submit">重开计划</button>
          </form>
        </section>
      </c:if>
      <%-- 取消任务：只允许还没开始执行的（DRAFT/ASSIGNED/PENDING_START/REJECTED），要写原因 --%>
      <c:if test="${mgr and (task.state_code == 'DRAFT' or task.state_code == 'ASSIGNED' or task.state_code == 'PENDING_START' or task.state_code == 'REJECTED')}">
        <section class="card">
          <h3>取消任务</h3>
          <p class="meta">任务还没开始执行时，带队人可以取消并记录原因。</p>
          <form class="form" method="post" action="${ctx}/field/tasks/${task.id}/cancel">
            <label>取消原因<textarea name="note" required maxlength="400"></textarea></label>
            <button class="danger" type="submit">取消任务</button>
          </form>
        </section>
      </c:if>
      <%-- 拒收：队员在接单前拒绝，写原因，之后由带队人重新分派 --%>
      <c:if test="${ranger and task.state_code == 'ASSIGNED'}">
        <section class="card">
          <h3>拒收任务</h3>
          <p class="meta">接单前如果无法执行，可以拒收并说明原因，由带队人重新分派。</p>
          <form class="form" method="post" action="${ctx}/field/tasks/${task.id}/reject">
            <label>拒收原因<textarea name="note" required maxlength="400"></textarea></label>
            <button class="danger" type="submit">拒收任务</button>
          </form>
        </section>
      </c:if>
      <%-- 重新分派：任务被拒收或尚未开始时，带队人改派给本单位有效队员。 --%>
      <c:if test="${mgr and (task.state_code == 'REJECTED' or task.state_code == 'ASSIGNED')}">
        <section class="card">
          <h3>重新分派</h3>
          <form class="form" method="post" action="${ctx}/field/tasks/${task.id}/reassign">
            <label>执行队员
              <select name="workerId" required>
                <option value="">选择队员</option>
                <c:forEach var="w" items="${rangers}">
                  <option value="${w.id}"><c:out value="${w.display_name}"/></option>
                </c:forEach>
              </select>
            </label>
            <button type="submit">重新分派</button>
          </form>
        </section>
      </c:if>
    </div>
  </div>
<%@ include file="common/footer.jspf" %>
