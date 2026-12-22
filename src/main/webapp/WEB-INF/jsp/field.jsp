<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%--
  本单位任务页（走查模块首页）
  对应 URL：/field，由 FieldController.list() 渲染

  页面分四块：
    ① 本单位任务（分页 + 搜索 + 状态/方式/作业区筛选，复选批量归档）
    ② 调查项目（业务分组）
    ③ 作业区名录视图（分页 + 搜索 + 状态筛选、任务数可点击进入该区任务列表）
    ④ 作业区地图视图（?view=map 时显示，与名录使用同一份数据）

  安全说明（任务书 8(3)：文本输出应转义，避免脚本注入）：
    所有来自数据库的用户可填内容（任务名/作业区名/项目名/生境/重点动植物等）
    一律用 <c:out> 输出，不能直接写 ${...}——用户把名称填成 script 标签时直接写会被浏览器执行。
    EL 表达式在属性里用 c:out 不方便时（如 URL 参数），只拼服务端生成的 id，不拼用户文本。

  交互约定：CSP 禁止内联脚本与内联事件，批量/确认交给 site-actions.js（data-site-confirm、
  data-select-page），其它交互全在本页外链 JS。
--%>
<c:set var="pageTitle" value="调查任务"/>
<c:set var="section" value="field"/>
<%@ include file="common/header.jspf" %>
  <h1>本单位任务</h1>
  <p class="actions">
    <%-- 只有带队人/管理员能发布任务；队员看不到这个按钮 --%>
    <c:if test="${mgr}"><a class="button" href="${ctx}/field/new">发布走查任务</a></c:if>
    <%-- 统计与导出对带队人/管理员/队员都开放；数据范围由后端按单位/区域/任务权限收紧
         （队员只能统计与导出自己的任务，带队人为本单位，管理员全域），链接文案标出当前角色口径 --%>
    <a class="button secondary" href="${ctx}/field/report">${actor.role == 'RANGER' ? '统计与导出（仅本人任务）' : (actor.role == 'ADMIN' ? '统计与导出（全域）' : '统计与导出（本单位）')}</a>
    <%-- 作业区与分区管理页只对带队人/管理员开放；队员看作业区用下面的名录/地图视图即可 --%>
    <c:if test="${mgr}"><a class="button secondary" href="${ctx}/field/area">作业区与分区</a></c:if>
    <c:if test="${mgr}"><a class="button secondary" href="${ctx}/field/members">单位成员</a></c:if>
  </p>

  <%-- 任务查询：关键词搜任务名/编号/作业区，按状态、执行方式、作业区筛选 --%>
  <form class="form filters" method="get" action="${ctx}/field">
    <input type="hidden" name="view" value="${filters.view}">
    <label>关键词
      <input name="keyword" value="<c:out value='${filters.keyword}'/>" placeholder="任务名 / 编号 / 作业区" maxlength="60">
    </label>
    <label>状态
      <select name="state">
        <option value="">全部状态</option>
        <c:forEach var="s" items="${states}">
          <option value="${s.key}" ${filters.state == s.key ? 'selected' : ''}>${s.value}</option>
        </c:forEach>
      </select>
    </label>
    <label>方式
      <select name="mode">
        <option value="">全部方式</option>
        <option value="GROUND" ${filters.mode == 'GROUND' ? 'selected' : ''}>地面走查</option>
        <option value="DRONE" ${filters.mode == 'DRONE' ? 'selected' : ''}>无人机巡查</option>
      </select>
    </label>
    <label>作业区
      <select name="areaId">
        <option value="">全部作业区</option>
        <c:forEach var="a" items="${areas}">
          <option value="${a.id}" ${filters.areaId == a.id ? 'selected' : ''}><c:out value="${a.name}"/></option>
        </c:forEach>
      </select>
    </label>
    <button type="submit">查询</button>
    <a class="button secondary" href="${ctx}/field">清空筛选</a>
  </form>

  <%-- 当前筛选摘要 + 批量归档 --%>
  <p class="meta">
    共 ${taskPage.total} 项任务，第 ${taskPage.page} / ${taskPage.pages} 页
    <c:if test="${not empty filters.state or not empty filters.keyword or not empty filters.mode or not empty filters.areaId}">
      （已筛选<c:if test="${not empty filters.keyword}">：关键词「<c:out value="${filters.keyword}"/>」</c:if>）
    </c:if>
  </p>
  <%--
    批量归档任务表单。
    data-site-confirm：提交前弹确认框（由 site-actions.js 统一绑定，
    不能写 onsubmit="return confirm(...)"，CSP 会拦内联事件）。
    归档是逻辑删除：tasks.deleted 置 1，点位、采集证据、事件记录都保留。
  --%>
  <form method="post" action="${ctx}/field/tasks/batch-delete" data-batch-form
        data-site-confirm="确认归档已勾选的任务？归档后任务不再显示，点位、采集证据与事件记录保留。">
    <c:if test="${mgr and not empty tasks}">
      <p class="actions">
        <button class="danger" type="submit" disabled>批量归档任务</button>
        <label style="margin:0"><input type="checkbox" data-select-page> 全选本页</label>
        <span class="meta" data-selected-count>已选 0 项</span><span class="meta">归档=逻辑删除，不删除历史数据。</span>
      </p>
    </c:if>
    <section class="card">
      <%-- 遍历当前页任务。c:forEach 相当于 Java 的 for-each --%>
      <c:forEach var="t" items="${tasks}">
        <div class="row">
          <%-- 复选框只在带队人视角显示，value 是任务 id，提交给批量归档 --%>
          <c:if test="${mgr}"><label><input type="checkbox" name="ids" value="${t.id}"></label></c:if>
          <span>
            <strong><a href="${ctx}/field/tasks/${t.id}"><c:out value="${t.title}"/></a></strong>
            <%-- 一行显示：编号、作业区、计划点数、项目、目标物种、优先级、计划版本、执行人、日期 --%>
            <small class="meta">
              <c:if test="${not empty t.task_no}">编号 <c:out value="${t.task_no}"/> · </c:if>
              <c:out value="${t.area_name}"/> · ${t.points} 个计划点 ·
              项目 ${empty t.project_name ? '未关联' : t.project_name} ·
              目标 ${empty t.target_cn ? '待鉴定' : t.target_cn} · 优先级 ${t.priority} ·
              计划 v${t.plan_version}
              <c:if test="${not empty t.worker_name}"> · 执行人 <c:out value="${t.worker_name}"/></c:if>
              <c:if test="${not empty t.start_date}"> · ${t.start_date} ~ ${t.end_date}</c:if>
            </small>
          </span>
          <%--
            状态显示。state_code 存的是英文枚举，用 states 映射成中文：
              DRAFT→草稿 ASSIGNED→待接收 PENDING_START→待开始 ACTIVE→进行中
              SUBMITTED→待验收 DONE→已完成 RETURNED→需补正 REJECTED→已拒收 CANCELLED→已取消
            兜底写法：映射不到就显示原始英文，避免出现空白。
            异常状态加 warn 样式（红色），让带队人一眼看到要处理的任务。
          --%>
          <span class="status ${t.state_code == 'RETURNED' || t.state_code == 'REJECTED' || t.state_code == 'CANCELLED' ? 'warn' : ''}">${empty states[t.state_code] ? t.state_code : states[t.state_code]}</span>
          <c:if test="${mgr}">
            <button class="danger" type="submit" form="archiveTask-${t.id}" title="归档=逻辑删除，不删除历史数据">归档</button>
          </c:if>
        </div>
      </c:forEach>
      <c:if test="${empty tasks}"><p class="empty">没有符合条件的任务。</p></c:if>
    </section>
  </form>
  <%-- 单条归档：独立表单 + 按钮的 form 属性，避免嵌套在批量表单里 --%>
  <c:if test="${mgr}">
    <c:forEach var="t" items="${tasks}">
      <form id="archiveTask-${t.id}" method="post" action="${ctx}/field/tasks/batch-delete"
            data-site-confirm="确认归档该任务？归档后不再显示，点位、采集证据与事件记录保留。" style="display:none">
        <input type="hidden" name="ids" value="${t.id}">
      </form>
    </c:forEach>
  </c:if>
  <%-- 分页：保留筛选条件；每页固定 10 条 --%>
  <p class="actions pager">
    <c:if test="${taskPage.page > 1}">
      <a class="button secondary" href="${ctx}/field?page=${taskPage.page - 1}&areaPage=${areaPage.page}&keyword=${filters.keywordU}&state=${filters.stateU}&mode=${filters.modeU}&areaId=${filters.areaIdU}&view=${filters.viewU}">上一页</a>
    </c:if>
    <span class="meta">第 ${taskPage.page} / ${taskPage.pages} 页（每页 ${taskPage.size} 条）</span>
    <c:if test="${taskPage.page < taskPage.pages}">
      <a class="button secondary" href="${ctx}/field?page=${taskPage.page + 1}&areaPage=${areaPage.page}&keyword=${filters.keywordU}&state=${filters.stateU}&mode=${filters.modeU}&areaId=${filters.areaIdU}&view=${filters.viewU}">下一页</a>
    </c:if>
  </p>

  <%-- 调查项目只对带队人/管理员展示：队员的任务归属项目只读展示在任务行里，不需要项目维护入口 --%>
  <c:if test="${mgr}">
  <h2>调查项目</h2>
  <section class="card">
    <%-- 新建项目表单，只有带队人看得到。 --%>
    <form class="form" method="post" action="${ctx}/field/projects" style="margin-bottom:14px">
      <p class="actions">
        <label style="margin:0">项目名称<input name="name" required maxlength="100" placeholder="例如：秋季生物多样性调查" style="width:260px"></label>
        <label style="margin:0">说明<input name="note" maxlength="400" style="width:300px"></label>
        <button type="submit">新建项目</button>
      </p>
    </form>
    <c:if test="${not empty projects}">
      <form method="post" action="${ctx}/field/projects/batch-delete" id="projectBatchForm" data-batch-form
            data-site-confirm="确认归档已勾选的项目？归档后不再出现在项目列表；项目下还有未归档任务时会被拒绝。">
        <p class="actions">
          <button class="danger" type="submit" disabled>批量归档项目</button>
          <label style="margin:0"><input type="checkbox" data-select-page> 全选本页</label>
          <span class="meta" data-selected-count>已选 0 项</span><span class="meta">归档=逻辑删除，不删除历史数据。</span>
        </p>
      </form>
    </c:if>
    <%-- 项目列表：显示负责人、说明、关联任务数、创建时间；点击项目名进入项目详情（成员/关联作业区） --%>
    <c:forEach var="p" items="${projects}">
      <div class="cand">
        <label><input type="checkbox" name="ids" value="${p.id}" form="projectBatchForm"></label>
        <span><strong><a href="${ctx}/field/projects/${p.id}"><c:out value="${p.name}"/></a></strong>
          <small class="meta">负责人 <c:out value="${p.manager_name}"/> · <c:out value="${p.note}"/> · 关联任务 ${p.task_count} 项 · ${p.created}</small></span>
        <form class="inline" method="post" action="${ctx}/field/projects/${p.id}/archive"
              data-site-confirm="确认归档该项目？归档后不再出现在项目列表；项目下还有未归档任务时会被拒绝。">
          <button class="danger" type="submit" title="归档=逻辑删除，不删除历史数据">归档项目</button>
        </form>
      </div>
    </c:forEach>
    <c:if test="${empty projects}"><p class="empty">本单位还没有调查项目。</p></c:if>
    <p class="meta">项目归档为软删除，不删除历史数据；项目下还有未归档任务时会被拒绝，请先归档任务。</p>
  </section>
  </c:if>

  <h2>作业区</h2>
  <p class="actions">
    <c:if test="${mgr}"><a class="button secondary" href="${ctx}/field/area">新建作业区</a></c:if>
    <a class="button ${filters.view == 'map' ? 'secondary' : ''}" href="${ctx}/field?view=list&keyword=${filters.keywordU}&state=${filters.stateU}&mode=${filters.modeU}&areaId=${filters.areaIdU}&areaKeyword=${filters.areaKeywordU}&areaState=${filters.areaStateU}">名录视图</a>
    <a class="button ${filters.view == 'map' ? '' : 'secondary'}" href="${ctx}/field?view=map&keyword=${filters.keywordU}&state=${filters.stateU}&mode=${filters.modeU}&areaId=${filters.areaIdU}&areaKeyword=${filters.areaKeywordU}&areaState=${filters.areaStateU}">地图视图</a>
  </p>
  <%-- 作业区查询：关键词 + 状态（任务书 7(3) 要求支持查询、分页） --%>
  <form class="form filters" method="get" action="${ctx}/field">
    <input type="hidden" name="view" value="${filters.view}">
    <input type="hidden" name="page" value="${taskPage.page}">
    <input type="hidden" name="keyword" value="<c:out value='${filters.keyword}'/>">
    <input type="hidden" name="state" value="${filters.state}">
    <input type="hidden" name="mode" value="${filters.mode}">
    <input type="hidden" name="areaId" value="${filters.areaId}">
    <label>作业区关键词
      <input name="areaKeyword" value="<c:out value='${filters.areaKeyword}'/>" placeholder="名称 / 行政区划 / 重点动植物 / 生境" maxlength="60">
    </label>
    <label>作业区状态
      <select name="areaState">
        <option value="">全部</option>
        <option value="ACTIVE" ${filters.areaState == 'ACTIVE' ? 'selected' : ''}>启用</option>
        <option value="INACTIVE" ${filters.areaState == 'INACTIVE' ? 'selected' : ''}>停用</option>
      </select>
    </label>
    <button type="submit">查询</button>
    <a class="button secondary" href="${ctx}/field?view=${filters.viewU}">清空</a>
  </form>

  <c:choose>
    <c:when test="${filters.view == 'map'}">
      <%-- 地图视图：作业区边界轮廓 + 点击进入名录/详情。数据与名录同源（areasJson），口径一致。 --%>
      <link rel="stylesheet" href="${ctx}/lib/leaflet/leaflet.css"/>
      <link rel="stylesheet" href="${ctx}/field-area.css"/>
      <section class="card map-card">
        <div id="areaListMap" class="area-map" data-areas="<c:out value='${areasJson}'/>"></div>
        <p class="meta">
          地图展示当前筛选结果的作业区边界（粗线）、分区边界（细虚线）、计划点位（按任务状态着色）与任务进度
          （点击轮廓或分区/点位可看详情）；本地 WGS84，无需联网瓦片。
          图例：<span class="legend-dot" style="background:#1f5c99"></span>待接收
          <span class="legend-dot" style="background:#2f6f4f"></span>待开始
          <span class="legend-dot" style="background:#b07d2b"></span>进行中
          <span class="legend-dot" style="background:#7b5ea7"></span>待验收
          <span class="legend-dot" style="background:#2a5c3d"></span>已完成
          <span class="legend-dot" style="background:#c0392b"></span>异常
        </p>
      </section>
      <script defer src="${ctx}/lib/leaflet/leaflet.js"></script>
      <script defer src="${ctx}/field-map.js"></script>
    </c:when>
    <c:otherwise>
      <%-- 名录视图：批量归档 + 每行状态/版本/任务数/空间边界类型；点击任务数进入该区任务列表 --%>
      <form method="post" action="${ctx}/field/areas/batch-delete" data-batch-form
            data-site-confirm="确认归档已勾选的作业区？归档后不再显示，边界与历史调查记录保留。">
        <c:if test="${mgr and not empty areas}">
          <p class="actions">
            <button class="danger" type="submit" disabled>批量归档作业区</button>
            <label style="margin:0"><input type="checkbox" data-select-page> 全选本页</label>
            <span class="meta" data-selected-count>已选 0 项</span><span class="meta">归档=逻辑删除，不删除历史数据。</span>
          </p>
        </c:if>
        <section class="card">
          <c:forEach var="a" items="${areas}">
            <div class="row">
              <c:if test="${mgr}"><label><input type="checkbox" name="ids" value="${a.id}"></label></c:if>
              <span>
                <strong><c:out value="${a.name}"/></strong>
                <small class="meta">
                  <c:out value="${a.habitat}"/> · 分区 ${a.sub_count} 个 ·
                  <a href="${ctx}/field?areaId=${a.id}&keyword=${filters.keywordU}&state=${filters.stateU}&mode=${filters.modeU}">任务 ${a.task_count} 项</a>
                  <c:if test="${not empty a.key_species}"> · 重点动植物 <c:out value="${a.key_species}"/></c:if>
                  <c:if test="${not empty a.admin_region}"> · <c:out value="${a.admin_region}"/></c:if>
                  · 负责人 <c:out value="${a.manager_name}"/> · 版本 v${a.version} · ${a.created}
                </small>
              </span>
              <span class="status ${a.state_code == 'ACTIVE' ? '' : 'warn'}">${a.state_code == 'ACTIVE' ? '启用' : '停用'}</span>
              <c:if test="${mgr}">
                <a class="button secondary" href="${ctx}/field/area?editId=${a.id}">编辑</a>
                <button class="secondary" type="submit" form="stateForm-${a.id}">${a.state_code == 'ACTIVE' ? '停用' : '启用'}</button>
                <button class="danger" type="submit" form="archiveArea-${a.id}" title="归档=逻辑删除，不删除历史数据">归档</button>
              </c:if>
            </div>
          </c:forEach>
          <c:if test="${empty areas}"><p class="empty">没有符合条件的作业区。</p></c:if>
        </section>
      </form>
      <%-- 独立表单放在批量归档表单之外，避免 form 嵌套；按钮用 form="stateForm-id" 关联 --%>
      <c:if test="${mgr}">
        <c:forEach var="a" items="${areas}">
          <form id="stateForm-${a.id}" method="post" action="${ctx}/field/areas/${a.id}/state" style="display:none">
            <input type="hidden" name="state" value="${a.state_code == 'ACTIVE' ? 'INACTIVE' : 'ACTIVE'}">
          </form>
          <form id="archiveArea-${a.id}" method="post" action="${ctx}/field/areas/batch-delete"
                data-site-confirm="确认归档该作业区？归档后不再显示，边界与历史调查记录保留。" style="display:none">
            <input type="hidden" name="ids" value="${a.id}">
          </form>
        </c:forEach>
      </c:if>
      <p class="actions pager">
        <c:if test="${areaPage.page > 1}">
          <a class="button secondary" href="${ctx}/field?areaPage=${areaPage.page - 1}&page=${taskPage.page}&keyword=${filters.keywordU}&state=${filters.stateU}&mode=${filters.modeU}&areaId=${filters.areaIdU}&areaKeyword=${filters.areaKeywordU}&areaState=${filters.areaStateU}&view=list">上一页</a>
        </c:if>
        <span class="meta">第 ${areaPage.page} / ${areaPage.pages} 页（共 ${areaPage.total} 个作业区）</span>
        <c:if test="${areaPage.page < areaPage.pages}">
          <a class="button secondary" href="${ctx}/field?areaPage=${areaPage.page + 1}&page=${taskPage.page}&keyword=${filters.keywordU}&state=${filters.stateU}&mode=${filters.modeU}&areaId=${filters.areaIdU}&areaKeyword=${filters.areaKeywordU}&areaState=${filters.areaStateU}&view=list">下一页</a>
        </c:if>
      </p>
    </c:otherwise>
  </c:choose>
<%@ include file="common/footer.jspf" %>
