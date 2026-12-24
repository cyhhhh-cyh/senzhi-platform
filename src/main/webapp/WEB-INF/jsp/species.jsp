<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="物种图鉴"/>
<c:set var="section" value="species"/>
<%@ include file="common/header.jspf" %>
  <h1>物种图鉴</h1>
  <p class="meta">共收录教学演示物种，可按类别与关键词筛选。<a href="${ctx}/taxonomy">分类目录</a></p>
  <c:if test="${not empty taxon}"><p class="meta">当前只显示该分类节点下的物种；<a href="${ctx}/species">查看全部物种</a></p></c:if>
  <form class="form card filter-panel" method="get" action="${ctx}/species">
    <input type="hidden" name="taxon" value="${taxon}">
    <div class="actions">
      <label style="margin:0">关键词<input name="q" value="${q}" placeholder="中文名 / 学名 / 科名" style="width:260px"></label>
      <label style="margin:0">类别
        <select name="kind">
          <option value="">全部</option>
          <option value="植物" ${kind == '植物' ? 'selected' : ''}>植物</option>
          <option value="动物" ${kind == '动物' ? 'selected' : ''}>动物</option>
        </select>
      </label>
      <button type="submit">搜索</button>
    </div>
  </form>
  <c:choose>
    <c:when test="${empty items}"><p class="empty">没有匹配的物种。</p></c:when>
    <c:otherwise>
      <div class="grid">
        <c:forEach var="s" items="${items}">
          <a class="species-card" href="${ctx}/species/${s.id}">
            <img src="${s.photo}" alt="${s.cn}">
            <div class="cap"><strong>${s.cn}</strong><small class="latin">${s.latin} · ${s.kind}</small></div>
          </a>
        </c:forEach>
      </div>
      <p class="pager">
        <c:if test="${offset > 0}"><a href="${ctx}/species?q=${q}&kind=${kind}&taxon=${taxon}&offset=${offset - 20}">上一页</a></c:if>
        <c:if test="${hasNext}"><a href="${ctx}/species?q=${q}&kind=${kind}&taxon=${taxon}&offset=${offset + 20}">下一页</a></c:if>
      </p>
    </c:otherwise>
  </c:choose>
<%@ include file="common/footer.jspf" %>
