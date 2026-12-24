<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="分类目录"/>
<c:set var="section" value="species"/>
<%@ include file="common/header.jspf" %>
  <h1>分类目录</h1>
  <p class="meta">点击分类名在图鉴中查看该分类下的物种；括号内是分类学名，末尾数字是该分类关联的物种数。点击 ▾ / ▸ 可折叠或展开下级分类。</p>
  <p class="actions">
    <button type="button" id="taxonomy-expand">全部展开</button>
    <button type="button" id="taxonomy-collapse">全部折叠</button>
  </p>
  <section class="card">
    <c:forEach var="row" items="${rows}">
      <p class="taxon-row" data-id="${row.id}" data-depth="${row.depth}" style="margin:4px 0">
        <c:forEach begin="1" end="${row.depth}"><span aria-hidden="true">&nbsp;&nbsp;&nbsp;</span></c:forEach>
        <c:choose>
          <c:when test="${row.hasChildren}">
            <button type="button" class="taxon-toggle" aria-expanded="true" aria-label="展开或折叠 ${row.name}">▾</button>
          </c:when>
          <c:otherwise><span class="taxon-toggle taxon-leaf" aria-hidden="true"></span></c:otherwise>
        </c:choose>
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
  <script defer src="${ctx}/taxonomy.js"></script>
<%@ include file="common/footer.jspf" %>
