<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="专家复核"/>
<c:set var="section" value="expert"/>
<%@ include file="common/header.jspf" %>
  <h1>专家复核队列</h1>
  <p class="meta">分派给我的观察（含任务样本中心的样本） · 共 ${total} 条 · 点「复核」进入观察详情给出结论</p>
  <section class="card">
    <c:forEach var="o" items="${items}">
      <div class="row">
        <span>
          <strong>${empty o.conclusion_name ? (o.uncertain ? '待鉴定' : '候选') : o.conclusion_name}</strong>
          <c:if test="${not empty o.first_name}"> · ${o.first_name}</c:if>
        </span>
        <small class="meta">${o.owner_name} · ${o.created}</small>
        <span class="status ${o.state_code == 'PENDING' ? 'warn' : ''}">${o.state_code}</span>
        <a href="${ctx}/observations/${o.id}">复核</a>
      </div>
    </c:forEach>
    <c:if test="${empty items}"><p class="empty">队列里没有待处理的观察。</p></c:if>
  </section>
  <p class="pager">
    <c:if test="${offset > 0}"><a href="${ctx}/expert?offset=${offset - 20}">上一页</a></c:if>
    <c:if test="${hasNext}"><a href="${ctx}/expert?offset=${offset + 20}">下一页</a></c:if>
  </p>
<%@ include file="common/footer.jspf" %>
