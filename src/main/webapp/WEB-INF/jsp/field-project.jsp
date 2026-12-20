<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%--
  调查项目详情（任务书 7(1)：单位按项目组织作业任务）
  对应 URL：/field/projects/{id}，由 FieldController.projectDetail() 渲染。

  这一页展示三件事，正好回答任务书「将作业人员加入项目、同一项目关联多个作业区、
  访问另一单位的项目详情时拒绝非授权操作」：
    ① 项目基本信息：名称、所属单位、负责人、说明
    ② 项目成员：把本单位有效账号加入/移出项目（project_member 表）
    ③ 关联作业区：同一项目可关联多个作业区（project_area 表）；
       列出了该区内任务数，方便点击进入任务列表
    ④ 项目下任务：按状态显示，点击进任务详情

  权限：外单位访问时 FieldApi.project() 直接抛 403（由 SitePageAdvice 渲染错误页），
  页面上的「可管理」标记只是隐藏按钮，不是安全边界；真正的校验在 SQL 的 org_code 条件上。
  安全：所有用户文本用 <c:out> 转义；CSP 禁止内联脚本，本页只有普通表单。
--%>
<c:set var="pageTitle" value="调查项目"/>
<c:set var="section" value="field"/>
<%@ include file="common/header.jspf" %>
  <link rel="stylesheet" href="${ctx}/field-area.css"/>
  <h1><c:out value="${project.name}"/></h1>
  <p class="actions">
    <a class="button secondary" href="${ctx}/field">返回任务列表</a>
    <a class="button secondary" href="${ctx}/field/report">统计与导出</a>
  </p>
  <p class="meta">
    所属单位 <c:out value="${project.org_name}"/> · 负责人 <c:out value="${project.manager_name}"/> ·
    创建时间 ${project.created}
    <c:if test="${not empty project.note}"><br>说明：<c:out value="${project.note}"/></c:if>
    <c:if test="${not projectData.canManage}"> · （只读：只有带队人/管理员能维护成员与关联作业区）</c:if>
  </p>

  <div class="two-panels">
    <section class="card">
      <h2>项目成员</h2>
      <p class="meta">成员必须是本项目所属单位的有效账号（停用、删除账号会被拒绝）。</p>
      <c:if test="${mgr and not empty candidateMembers}">
        <form class="form" method="post" action="${ctx}/field/projects/${project.id}/members" style="margin-bottom:10px">
          <p class="actions">
            <label style="margin:0">加入成员
              <select name="accountId" required>
                <option value="">选择本单位成员</option>
                <c:forEach var="m" items="${candidateMembers}">
                  <option value="${m.id}"><c:out value="${m.display_name}"/>（${m.role_code}）</option>
                </c:forEach>
              </select>
            </label>
            <button type="submit">加入项目</button>
          </p>
        </form>
      </c:if>
      <c:forEach var="m" items="${members}">
        <div class="row">
          <span>
            <strong><c:out value="${m.display_name}"/></strong>
            <small class="meta">账号 <c:out value="${m.username}"/> · 角色 ${m.role_code} · 加入时间 ${m.joined}</small>
          </span>
          <c:if test="${mgr}">
            <form method="post" action="${ctx}/field/projects/${project.id}/members/${m.id}/remove"
                  data-site-confirm="确认把该成员移出项目？不影响其账号与已有任务。">
              <button class="secondary" type="submit">移出</button>
            </form>
          </c:if>
        </div>
      </c:forEach>
      <c:if test="${empty members}"><p class="empty">还没有项目成员。</p></c:if>
    </section>

    <section class="card">
      <h2>关联作业区</h2>
      <p class="meta">同一项目可关联多个作业区；只能关联本单位、启用中的作业区。</p>
      <c:if test="${mgr and not empty candidateAreas}">
        <form class="form" method="post" action="${ctx}/field/projects/${project.id}/areas" style="margin-bottom:10px">
          <p class="actions">
            <label style="margin:0">关联作业区
              <select name="areaId" required>
                <option value="">选择本单位作业区</option>
                <c:forEach var="a" items="${candidateAreas}">
                  <option value="${a.id}"><c:out value="${a.name}"/></option>
                </c:forEach>
              </select>
            </label>
            <button type="submit">关联</button>
          </p>
        </form>
      </c:if>
      <c:forEach var="a" items="${linkedAreas}">
        <div class="row">
          <span>
            <strong><c:out value="${a.name}"/></strong>
            <small class="meta">分区 ${a.sub_count} 个 ·
              <a href="${ctx}/field?areaId=${a.id}">任务 ${a.task_count} 项</a> ·
              版本 v${a.version} · ${a.state_code == 'ACTIVE' ? '启用' : '停用'} · 关联时间 ${a.linked}</small>
          </span>
          <c:if test="${mgr}">
            <form method="post" action="${ctx}/field/projects/${project.id}/areas/${a.id}/remove"
                  data-site-confirm="确认解除该作业区与项目的关联？作业区本身不受影响。">
              <button class="secondary" type="submit">解除</button>
            </form>
          </c:if>
        </div>
      </c:forEach>
      <c:if test="${empty linkedAreas}"><p class="empty">还没有关联作业区。</p></c:if>
    </section>
  </div>

  <h2>项目下任务</h2>
  <section class="card">
    <div class="table-scroll">
    <table class="grid">
      <thead>
        <tr><th>编号</th><th>任务</th><th>作业区</th><th>执行人</th><th>方式</th><th>状态</th></tr>
      </thead>
      <tbody>
        <c:forEach var="t" items="${projectTasks}">
          <tr>
            <td><c:out value="${t.task_no}"/></td>
            <td><a href="${ctx}/field/tasks/${t.id}"><c:out value="${t.title}"/></a></td>
            <td><c:out value="${t.area_name}"/></td>
            <td><c:out value="${t.worker_name}"/></td>
            <td>${t.task_mode == 'DRONE' ? '无人机巡查' : '地面走查'}</td>
            <td><span class="status">${empty states[t.state_code] ? t.state_code : states[t.state_code]}</span></td>
          </tr>
        </c:forEach>
        <c:if test="${empty projectTasks}">
          <tr><td colspan="6" class="empty">项目下还没有任务。</td></tr>
        </c:if>
      </tbody>
    </table>
    </div>
  </section>

  <c:if test="${mgr}">
    <h2>项目归档</h2>
    <section class="card">
      <p class="meta">归档只把项目标记为已归档（软删除），不删除历史数据；归档后不再出现在项目列表。
        项目下还有未归档任务时会被拒绝，请先归档任务。</p>
      <form method="post" action="${ctx}/field/projects/${project.id}/archive"
            data-site-confirm="确认归档该项目？归档后不再出现在项目列表；项目下还有未归档任务时会被拒绝。">
        <button class="danger" type="submit">归档项目</button>
      </form>
    </section>
  </c:if>
<%@ include file="common/footer.jspf" %>
