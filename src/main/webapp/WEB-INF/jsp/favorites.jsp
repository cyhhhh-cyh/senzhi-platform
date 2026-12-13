<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="我的收藏"/>
<c:set var="section" value="species"/>
<%@ include file="common/header.jspf" %>
  <h1>我的收藏</h1>
  <c:choose>
    <c:when test="${empty items}"><p class="empty">还没有收藏任何物种，去图鉴逛逛吧。</p></c:when>
    <c:otherwise>
      <div class="grid">
        <c:forEach var="s" items="${items}">
          <div class="species-card">
            <a href="${ctx}/species/${s.id}">
              <img src="${s.photo}" alt="${s.cn}">
              <div class="cap">
                <strong>${s.cn}</strong>
                <small class="latin">${s.latin} · 收藏于 ${s.created}</small>
              </div>
            </a>
            <div class="cap">
              <form class="inline" method="post" action="${ctx}/species/${s.id}/favorite">
                <button class="logout" type="submit">取消收藏</button>
              </form>
            </div>
          </div>
        </c:forEach>
      </div>
    </c:otherwise>
  </c:choose>
<%@ include file="common/footer.jspf" %>
