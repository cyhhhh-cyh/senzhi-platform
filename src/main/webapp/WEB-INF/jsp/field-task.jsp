<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%--
  任务详情页（GPS 采集与验收导出的主战场）
  对应 URL：/field/tasks/{id}，由 FieldController.task() 渲染

  这一页把任务的全生命周期都放上了：
    · 左上：计划点与采集情况（每个点的核验结果、照片）
    · 左下：任务事件（审计链，谁在什么时候做了什么）
    · 右侧：按当前角色和任务状态，出现不同的操作卡片
        ranger  接单 / 提交点位材料 / 送交验收 / 拒收 / 记无人机架次
        manager 核验定位例外 / 验收 / 取消 / 重新分派

  关键点：所有操作卡片的显示条件都写成
  「角色 + 状态」两个条件同时满足。
  这不是为了安全（安全在后端 require + task 校验），
  而是为了让当前用户只看到此刻能做的事，避免点了报错。
--%>
<c:set var="pageTitle" value="${task.title}"/>
<c:set var="section" value="field"/>
<%@ include file="common/header.jspf" %>
  <%-- 外部脚本：GPS 填充按钮的绑定逻辑（data-fill-gps / data-fill-demo）。
       不用内联 onclick，因为 CSP 会拦内联事件。 --%>
  <script defer src="${ctx}/field-task.js"></script>
  <h1>${task.title}</h1>
  <p class="meta">
    <%-- 状态中文：states 是 FieldController 塞进 Model 的映射表 --%>
    <span class="status ${task.state_code == 'RETURNED' ? 'warn' : ''}">${states[task.state_code]}</span>
    <%-- 任务执行方式：无人机或地面 --%>
    <span class="status">${task.task_mode == 'DRONE' ? '无人机巡查' : '地面走查'}</span>
    <%-- 导出 CSV 链接：点击直接下载，接口是 FieldApi.export，带 UTF-8 BOM --%>
    <a href="${ctx}/field/tasks/${task.id}/export">导出 CSV</a>
  </p>
  <%-- 任务概要：作业区、发布人、执行人、优先级、起止日期、说明 --%>
  <p class="meta">${task.area_name} · 发布人 ${task.manager_name} · 执行人 ${task.worker_name} ·
    优先级 ${task.priority}
    <c:if test="${not empty task.start_date}"> · ${task.start_date} ~ ${task.end_date}</c:if>
    <br>${task.brief}</p>
  <%-- 任务被退回时给队员的提示。correction_required 是后端算出来的：
       最近一条事件是「退回补正」而不是「提交点位」时才为 true，
       防止已经补交过的任务还一直提示「请补交」。 --%>
  <c:if test="${task.correction_required}"><p class="notice">任务被退回，请按带队人意见补交点位材料。</p></c:if>

  <div class="two-cols">
    <div>
      <section class="card">
        <h2>计划点与采集情况</h2>
        <%-- 遍历任务的计划点。每个点显示：名称、计划坐标、半径、必到/可选、
             最少照片数、已传照片数；采集过就再显示实测坐标、来源、距离、核验结果 --%>
        <c:forEach var="p" items="${task.points}">
          <div class="cand" style="align-items:flex-start">
            <span style="flex:1">
              <strong>${p.label}</strong>
              <%-- 计划坐标注意顺序：前端显示是「经度, 纬度」 --%>
              <small class="meta">计划坐标 ${p.lng}, ${p.lat} · 半径 ${p.radius} 米 ·
                ${p.must_visit ? '必到' : '可选点'} · 要求 ≥ ${p.min_photos} 张 · 已传 ${p.photo_count} 张</small>
              <%-- visit_id 不为空 = 这个点已经采集过 --%>
              <c:if test="${p.visit_id != null}">
                <p class="meta">采集坐标 ${p.actual_lng}, ${p.actual_lat} · ${p.source_type} ·
                  距计划点 ${p.distance_m} 米 ·
                  <%-- 核验结果：VERIFIED 定位通过 / EXCEPTION 定位例外待核验 / APPROVED 例外已核验 --%>
                  <span class="status ${p.result_code == 'EXCEPTION' ? 'warn' : ''}">${p.result_code}</span>
                  <%-- check_note 是带队人核验例外时填的依据 --%>
                  ${p.check_note != null ? '·' : ''}${p.check_note}
                  <br>${p.note}
                </p>
              </c:if>
            </span>
            <%-- 采集过就显示现场照片。接口是 FieldApi.photo，
                 带 visit 参数指定看哪一版（换过照片时旧版在 visit_archive 里） --%>
            <c:if test="${p.visit_id != null}">
              <img class="img-frame" style="max-width:150px" src="${ctx}/api/field/tasks/${task.id}/points/${p.id}/photo?visit=${p.visit_id}" alt="现场照片">
            </c:if>
          </div>
          <%--
            提交点位表单。显示条件三合一：
              ranger               当前是队员
              ACTIVE 或 RETURNED    任务进行中或被退回
              p.result_code == null 这个点还没采集过
            注意最后一条：已采集的点不显示提交表单，
            但队员仍可通过（先归档再重采）的接口覆盖——本页只给首次采集入口。
          --%>
          <c:if test="${ranger and (task.state_code == 'ACTIVE' or task.state_code == 'RETURNED') and p.result_code == null}">
            <%-- details/summary：折叠面板，避免一屏堆满表单 --%>
            <details>
              <summary>提交这个点位</summary>
              <%-- multipart/form-data：这个表单要上传照片文件 --%>
              <form class="form" method="post" action="${ctx}/field/tasks/${task.id}/points/${p.id}/visit" enctype="multipart/form-data">
                <label>位置来源
                  <%-- 三种位置来源。只有 GPS 可能通过核验；
                       MANUAL 手工补位、DEMO 教学模拟都必然进 EXCEPTION，
                       必须写清原因并等带队人核验 --%>
                  <select name="source"><option value="GPS">设备定位</option><option value="MANUAL">手工补位</option><option value="DEMO">教学模拟</option></select>
                </label>
                <p class="actions" style="margin:0 0 10px">
                  <%-- data-fill-gps / data-fill-demo：由 field-task.js 绑定的事件，
                       点了会调用 gpsFill/demoFill 往下面三个输入框填值 --%>
                  <button type="button" class="secondary" data-fill-gps>获取设备位置</button>
                  <button type="button" class="secondary" data-fill-demo>使用教学坐标</button>
                </p>
                <p class="actions" style="margin:0">
                  <label>纬度<input name="lat" type="number" step="any" required></label>
                  <label>经度<input name="lng" type="number" step="any" required></label>
                  <label>精度(米)<input name="accuracy" type="number" step="any"></label>
                </p>
                <label>现场照片<input type="file" name="file" accept="image/jpeg,image/png"></label>
                <%-- 观察说明必填：即使没有照片，也必须写清为什么来不了/怎么补位 --%>
                <label>观察说明／补位原因<textarea name="note" required maxlength="500"></textarea></label>
                <button type="submit">提交点位材料</button>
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
            <li><p class="meta"><b>${e.actor_name}</b> · ${e.action_name} · ${e.created}</p><p>${e.body}</p></li>
          </c:forEach>
        </ol>
      </section>
    </div>

    <div>
      <%-- ============ 队员侧操作卡片 ============ --%>
      <%-- 接单：只有 ASSIGNED 状态能接 --%>
      <c:if test="${ranger and task.state_code == 'ASSIGNED'}">
        <section class="card">
          <h3>接单开始</h3>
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
      <%-- 验收：只有 SUBMITTED 状态能验收。两个结论都必须写意见 --%>
      <c:if test="${mgr and task.state_code == 'SUBMITTED'}">
        <section class="card">
          <h3>验收</h3>
          <form class="form" method="post" action="${ctx}/field/tasks/${task.id}/review">
            <label>结论
              <select name="result"><option value="DONE">通过归档</option><option value="RETURNED">退回补正</option></select>
            </label>
            <label>验收意见<textarea name="note" required maxlength="400"></textarea></label>
            <button type="submit">提交验收</button>
          </form>
        </section>
      </c:if>
      <%-- 取消任务：只允许还没开始执行的（ASSIGNED/REJECTED），要写原因 --%>
      <c:if test="${mgr and (task.state_code == 'ASSIGNED' or task.state_code == 'REJECTED')}">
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
      <%-- 重新分派：任务被拒收后，带队人选另一个队员。
           rangers 列表由 FieldController 查出（限本单位队员） --%>
      <c:if test="${mgr and task.state_code == 'REJECTED'}">
        <section class="card">
          <h3>重新分派</h3>
          <form class="form" method="post" action="${ctx}/field/tasks/${task.id}/reassign">
            <label>执行队员
              <select name="workerId" required>
                <option value="">选择队员</option>
                <c:forEach var="w" items="${rangers}">
                  <option value="${w.id}">${w.display_name}</option>
                </c:forEach>
              </select>
            </label>
            <button type="submit">重新分派</button>
          </form>
        </section>
      </c:if>
      <%-- 无人机架次：只有 DRONE 模式的任务、队员、且任务进行中才显示 --%>
      <c:if test="${task.task_mode == 'DRONE' and ranger and (task.state_code == 'ACTIVE' or task.state_code == 'RETURNED')}">
        <section class="card">
          <h3>记录无人机架次</h3>
          <form class="form" method="post" action="${ctx}/field/tasks/${task.id}/flights" enctype="multipart/form-data">
            <label>起飞时间<input name="start" required placeholder="例如 14:30"></label>
            <label>降落时间<input name="end" required placeholder="例如 14:55"></label>
            <label>现场说明<textarea name="note" maxlength="400"></textarea></label>
            <label>航拍影像（选填）<input type="file" name="file" accept="image/jpeg,image/png"></label>
            <button type="submit">记录架次</button>
          </form>
        </section>
      </c:if>
      <%-- 架次列表：有架次就显示，谁都看得到 --%>
      <c:if test="${not empty task.flights}">
        <section class="card">
          <h3>无人机架次</h3>
          <c:forEach var="f" items="${task.flights}">
            <div class="cand">
              <span><strong>${f.pilot}</strong><small class="meta">${f.start_time} - ${f.end_time} · ${f.note}</small></span>
              <c:if test="${f.has_image}">
                <img class="img-frame" style="max-width:110px" src="${ctx}/api/field/tasks/${task.id}/flights/${f.id}/image" alt="航拍">
              </c:if>
            </div>
          </c:forEach>
        </section>
      </c:if>
    </div>
  </div>
<%@ include file="common/footer.jspf" %>
