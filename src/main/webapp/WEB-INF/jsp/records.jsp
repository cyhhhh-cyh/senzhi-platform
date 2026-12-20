<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="我的观察"/>
<c:set var="section" value="records"/>
<%@ include file="common/header.jspf" %>
  <h1>我的观察</h1>
  <c:if test="${actor.role == 'EXPERT'}">
    <p class="notice">专家的待复核观察（包括任务样本中心的样本）请到 <a href="${ctx}/expert">专家复核队列</a> 处理；“我的观察”只列本人上传的记录。</p>
  </c:if>
  <p class="meta">共 ${total} 条 · <a href="${ctx}/favorites">我的收藏</a></p>
  <p class="actions">
    <form class="inline" method="get" action="${ctx}/observations">
      <label style="margin:0">每页条数
        <select name="limit" data-submit-on-change>
          <option value="10" ${limit == 10 ? 'selected' : ''}>10</option>
          <option value="20" ${limit == 20 ? 'selected' : ''}>20</option>
          <option value="50" ${limit == 50 ? 'selected' : ''}>50</option>
        </select>
      </label>
    </form>
  </p>
  <form method="post" action="${ctx}/observations/batch-delete"
        data-site-confirm="确认删除已勾选的观察记录？删除后不再显示，历史复核事件与证据保留。">
    <c:if test="${not empty items}">
      <p class="actions">
        <button class="danger" type="submit">批量删除</button>
        <label style="margin:0"><input type="checkbox" data-select-page> 全选本页</label>
      </p>
    </c:if>
    <section class="card">
      <c:forEach var="o" items="${items}">
        <div class="row">
          <label><input type="checkbox" name="ids" value="${o.id}"></label>
          <span>
            <strong><a href="${ctx}/observations/${o.id}">
              ${empty o.conclusion_name ? (o.uncertain ? '待鉴定 · ' : '候选 · ') : o.conclusion_name}
              <c:if test="${not empty o.first_name}">${o.first_name}</c:if>
            </a></strong>
            <small class="meta">${o.sound_task_id != null ? '声音辨识 · ' : ''}${o.created}</small>
          </span>
          <span class="status ${o.state_code == 'PENDING' ? 'warn' : 'ok'}">${o.state_code}</span>
        </div>
      </c:forEach>
      <c:if test="${empty items}"><p class="empty">还没有观察记录，去识图上传一张照片吧。</p></c:if>
    </section>
  </form>
  <p class="pager">
    <c:if test="${offset > 0}"><a href="${ctx}/observations?offset=${offset - limit}&limit=${limit}">上一页</a></c:if>
    <c:if test="${hasNext}"><a href="${ctx}/observations?offset=${offset + limit}&limit=${limit}">下一页</a></c:if>
  </p>
<%@ include file="common/footer.jspf" %>
