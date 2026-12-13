<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="我的观察"/>
<c:set var="section" value="records"/>
<%@ include file="common/header.jspf" %>
  <h1>我的观察</h1>
  <p class="meta">共 ${total} 条 · <a href="${ctx}/favorites">我的收藏</a></p>
  <form method="post" action="${ctx}/observations/batch-delete">
    <c:if test="${not empty items}">
      <p class="actions"><button class="danger" type="submit">批量删除</button></p>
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
    <c:if test="${offset > 0}"><a href="${ctx}/observations?offset=${offset - 20}">上一页</a></c:if>
    <c:if test="${hasNext}"><a href="${ctx}/observations?offset=${offset + 20}">下一页</a></c:if>
  </p>
<%@ include file="common/footer.jspf" %>
