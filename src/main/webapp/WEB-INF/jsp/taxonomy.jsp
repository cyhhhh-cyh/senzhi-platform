<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="分类目录"/>
<c:set var="section" value="species"/>
<%@ include file="common/header.jspf" %>
  <h1>分类目录</h1>
  <p class="meta">点击节点在图鉴中查看该分类下的物种；括号内是分类学名，末尾数字是该分类关联的物种数。</p>
  <section class="card">
    <c:forEach var="row" items="${rows}">
      <p style="margin:4px 0;padding-left:${row.depth * 24}px">
        <c:if test="${row.rank == 'species'}">
          <a href="${ctx}/species?taxon=${row.id}">${row.name}</a>
        </c:if>
        <c:if test="${row.rank != 'species'}">
          <a href="${ctx}/species?taxon=${row.id}"><b>${row.name}</b></a>
          <small class="meta">${row.latin}</small>
        </c:if>
        <span class="status">${row.rank}</span>
        <span class="status">${row.count} 种</span>
      </p>
    </c:forEach>
  </section>
<%@ include file="common/footer.jspf" %>
