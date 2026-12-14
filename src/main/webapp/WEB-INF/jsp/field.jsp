<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="调查任务"/>
<c:set var="section" value="field"/>
<%@ include file="common/header.jspf" %>
  <h1>本单位任务</h1>
  <p class="actions">
    <c:if test="${mgr}"><a class="button" href="${ctx}/field/new">发布走查任务</a></c:if>
  </p>
  <form method="post" action="${ctx}/field/tasks/batch-delete"
        onsubmit="return confirm('确认归档已勾选的任务？归档后任务不再显示，点位、采集证据与事件记录保留。')">
    <c:if test="${mgr and not empty tasks}">
      <p class="actions">
        <button class="danger" type="submit">批量归档任务</button>
        <label style="margin:0"><input type="checkbox" onclick="toggleAll(this)"> 全选本页</label>
      </p>
    </c:if>
    <section class="card">
      <c:forEach var="t" items="${tasks}">
        <div class="row">
          <c:if test="${mgr}"><label><input type="checkbox" name="ids" value="${t.id}"></label></c:if>
          <span>
            <strong><a href="${ctx}/field/tasks/${t.id}">${t.title}</a></strong>
            <small class="meta">${t.area_name} · ${t.points} 个计划点 ·
              项目 ${empty t.project_name ? '未关联' : t.project_name} ·
              目标 ${empty t.target_cn ? '待鉴定' : t.target_cn} · 优先级 ${t.priority}
              <c:if test="${not empty t.start_date}"> · ${t.start_date} ~ ${t.end_date}</c:if>
            </small>
          </span>
          <span class="status ${t.state_code == 'RETURNED' || t.state_code == 'REJECTED' || t.state_code == 'CANCELLED' ? 'warn' : ''}">${empty states[t.state_code] ? t.state_code : states[t.state_code]}</span>
        </div>
      </c:forEach>
      <c:if test="${empty tasks}"><p class="empty">本单位还没有任务。</p></c:if>
    </section>
  </form>

  <h2>调查项目</h2>
  <section class="card">
    <c:if test="${mgr}">
      <form class="form" method="post" action="${ctx}/field/projects" style="margin-bottom:14px">
        <p class="actions">
          <label style="margin:0">项目名称<input name="name" required maxlength="100" placeholder="例如：秋季生物多样性调查" style="width:260px"></label>
          <label style="margin:0">说明<input name="note" maxlength="400" style="width:300px"></label>
          <button type="submit">新建项目</button>
        </p>
      </form>
    </c:if>
    <c:forEach var="p" items="${projects}">
      <div class="cand">
        <span><strong>${p.name}</strong>
          <small class="meta">负责人 ${p.manager_name} · ${p.note} · 关联任务 ${p.task_count} 项 · ${p.created}</small></span>
      </div>
    </c:forEach>
    <c:if test="${empty projects}"><p class="empty">本单位还没有调查项目。</p></c:if>
  </section>

  <h2>作业区</h2>
  <p class="actions">
    <c:if test="${mgr}"><a class="button secondary" href="${ctx}/field/area">新建作业区</a></c:if>
  </p>
  <form method="post" action="${ctx}/field/areas/batch-delete"
        onsubmit="return confirm('确认归档已勾选的作业区？归档后不再显示，边界与历史调查记录保留。')">
    <c:if test="${mgr and not empty areas}">
      <p class="actions">
        <button class="danger" type="submit">批量归档作业区</button>
        <label style="margin:0"><input type="checkbox" onclick="toggleAll(this)"> 全选本页</label>
      </p>
    </c:if>
    <section class="card">
      <c:forEach var="a" items="${areas}">
        <div class="row">
          <c:if test="${mgr}"><label><input type="checkbox" name="ids" value="${a.id}"></label></c:if>
          <span>
            <strong>${a.name}</strong>
            <small class="meta">${a.habitat} · 分区 ${a.sub_count} 个 · 建档人 ${a.manager_name} · ${a.created}</small>
          </span>
          <span class="status">${a.state_code == 'ACTIVE' ? '已建档' : '已归档'}</span>
        </div>
      </c:forEach>
      <c:if test="${empty areas}"><p class="empty">本单位还没有作业区。</p></c:if>
    </section>
  </form>
<%@ include file="common/footer.jspf" %>
