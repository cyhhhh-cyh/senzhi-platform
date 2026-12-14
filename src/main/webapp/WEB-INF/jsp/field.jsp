<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%--
  本单位任务页（走查模块首页）
  对应 URL：/field，由 FieldController.list() 渲染

  页面分三块，正好对应三个概念：
    ① 本单位任务   —— 走查任务列表（执行单位，挂在作业区和项目上）
    ② 调查项目     —— 业务分组（为什么干这件事）
    ③ 作业区       —— 空间单元（在哪儿干，有边界）

  数据全部由后端查询后塞进 Model：
    tasks    —— 本单位任务（按角色过滤，见 FieldApi.list）
    projects —— 本单位调查项目
    areas    —— 本单位作业区
    states   —— 状态码到中文的映射（FieldController.list 里塞的）
    mgr      —— 当前用户是不是带队人/管理员，决定按钮和复选框显不显示

  注意：mgr 只控制「显示」，不构成安全边界。
  真正的权限校验在后端 require() 和 SQL 的 org_code 条件上。
--%>
<c:set var="pageTitle" value="调查任务"/>
<c:set var="section" value="field"/>
<%@ include file="common/header.jspf" %>
  <h1>本单位任务</h1>
  <p class="actions">
    <%-- 只有带队人/管理员能发布任务；队员看不到这个按钮 --%>
    <c:if test="${mgr}"><a class="button" href="${ctx}/field/new">发布走查任务</a></c:if>
  </p>
  <%--
    批量归档任务表单。
    data-site-confirm：提交前弹确认框（由 site-actions.js 统一绑定，
    不能写 onsubmit="return confirm(...)"，CSP 会拦内联事件）。
    归档是逻辑删除：tasks.deleted 置 1，点位、采集证据、事件记录都保留。
  --%>
  <form method="post" action="${ctx}/field/tasks/batch-delete"
        data-site-confirm="确认归档已勾选的任务？归档后任务不再显示，点位、采集证据与事件记录保留。">
    <c:if test="${mgr and not empty tasks}">
      <p class="actions">
        <button class="danger" type="submit">批量归档任务</button>
        <%-- data-select-page：勾上这个，本表单内所有 name="ids" 的复选框全被勾选 --%>
        <label style="margin:0"><input type="checkbox" data-select-page> 全选本页</label>
      </p>
    </c:if>
    <section class="card">
      <%-- 遍历任务列表。c:forEach 相当于 Java 的 for-each --%>
      <c:forEach var="t" items="${tasks}">
        <div class="row">
          <%-- 复选框只在带队人视角显示，value 是任务 id，提交给批量归档 --%>
          <c:if test="${mgr}"><label><input type="checkbox" name="ids" value="${t.id}"></label></c:if>
          <span>
            <%-- 任务名可点击进详情页 --%>
            <strong><a href="${ctx}/field/tasks/${t.id}">${t.title}</a></strong>
            <%-- 一行显示五类信息：
                 作业区名（area_name 是发布时的快照）、计划点数、关联项目、
                 目标物种、优先级，有起止日期才显示 --%>
            <small class="meta">${t.area_name} · ${t.points} 个计划点 ·
              <%-- empty 判断：项目没关联就显示「未关联」，目标没填就显示「待鉴定」 --%>
              项目 ${empty t.project_name ? '未关联' : t.project_name} ·
              目标 ${empty t.target_cn ? '待鉴定' : t.target_cn} · 优先级 ${t.priority}
              <c:if test="${not empty t.start_date}"> · ${t.start_date} ~ ${t.end_date}</c:if>
            </small>
          </span>
          <%--
            状态显示。state_code 存的是英文枚举，用 states 映射成中文。
            states 由 FieldController.list() 塞进 Model，是 Map：
              ASSIGNED→待接单 ACTIVE→进行中 SUBMITTED→待验收
              DONE→已验收 RETURNED→已退回 REJECTED→已拒收 CANCELLED→已取消
            兜底写法 ${empty states[...] ? t.state_code : states[...]}：
            映射不到就显示原始英文，避免出现空白。
            三个「异常」状态加 warn 样式（红色），让带队人一眼看到要处理的任务。
          --%>
          <span class="status ${t.state_code == 'RETURNED' || t.state_code == 'REJECTED' || t.state_code == 'CANCELLED' ? 'warn' : ''}">${empty states[t.state_code] ? t.state_code : states[t.state_code]}</span>
        </div>
      </c:forEach>
      <%-- 空列表提示 --%>
      <c:if test="${empty tasks}"><p class="empty">本单位还没有任务。</p></c:if>
    </section>
  </form>

  <h2>调查项目</h2>
  <section class="card">
    <%-- 新建项目表单，只有带队人看得到。
         提交到 /field/projects，由 FieldApi.createProject 处理。
         项目的 org_code 取当前登录人的单位，不让前端传。 --%>
    <c:if test="${mgr}">
      <form class="form" method="post" action="${ctx}/field/projects" style="margin-bottom:14px">
        <p class="actions">
          <label style="margin:0">项目名称<input name="name" required maxlength="100" placeholder="例如：秋季生物多样性调查" style="width:260px"></label>
          <label style="margin:0">说明<input name="note" maxlength="400" style="width:300px"></label>
          <button type="submit">新建项目</button>
        </p>
      </form>
    </c:if>
    <%-- 项目列表：显示负责人、说明、关联任务数、创建时间 --%>
    <c:forEach var="p" items="${projects}">
      <div class="cand">
        <span><strong>${p.name}</strong>
          <%-- task_count 是子查询算出来的：该项目下有多少个未删除的任务 --%>
          <small class="meta">负责人 ${p.manager_name} · ${p.note} · 关联任务 ${p.task_count} 项 · ${p.created}</small></span>
      </div>
    </c:forEach>
    <c:if test="${empty projects}"><p class="empty">本单位还没有调查项目。</p></c:if>
  </section>

  <h2>作业区</h2>
  <p class="actions">
    <c:if test="${mgr}"><a class="button secondary" href="${ctx}/field/area">新建作业区</a></c:if>
  </p>
  <%-- 批量归档作业区，同样是逻辑删除：deleted 置 1，边界和历史记录都保留 --%>
  <form method="post" action="${ctx}/field/areas/batch-delete"
        data-site-confirm="确认归档已勾选的作业区？归档后不再显示，边界与历史调查记录保留。">
    <c:if test="${mgr and not empty areas}">
      <p class="actions">
        <button class="danger" type="submit">批量归档作业区</button>
        <label style="margin:0"><input type="checkbox" data-select-page> 全选本页</label>
      </p>
    </c:if>
    <section class="card">
      <%-- 遍历作业区列表 --%>
      <c:forEach var="a" items="${areas}">
        <div class="row">
          <c:if test="${mgr}"><label><input type="checkbox" name="ids" value="${a.id}"></label></c:if>
          <span>
            <strong>${a.name}</strong>
            <%-- 作业区显示：生境描述、分区数量、建档人、创建时间 --%>
            <small class="meta">${a.habitat} · 分区 ${a.sub_count} 个 · 建档人 ${a.manager_name} · ${a.created}</small>
          </span>
          <%-- 作业区状态只有两种：ACTIVE 显示「已建档」，其余显示「已归档」 --%>
          <span class="status">${a.state_code == 'ACTIVE' ? '已建档' : '已归档'}</span>
        </div>
      </c:forEach>
      <c:if test="${empty areas}"><p class="empty">本单位还没有作业区。</p></c:if>
    </section>
  </form>
<%@ include file="common/footer.jspf" %>
