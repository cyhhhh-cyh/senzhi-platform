<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="我的收藏"/>
<c:set var="section" value="species"/>
<%@ include file="common/header.jspf" %>
  <h1>我的收藏</h1>
  <c:choose>
    <c:when test="${empty items}"><p class="empty">还没有收藏任何物种，去图鉴逛逛吧。</p></c:when>
    <c:otherwise>
      <form method="post" action="${ctx}/favorites/batch-delete"
            onsubmit="return confirm('确认取消已勾选的收藏？')">
        <p class="actions">
          <button class="danger" type="submit">批量取消收藏</button>
          <label style="margin:0"><input type="checkbox" onclick="toggleAll(this)"> 全选本页</label>
        </p>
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
                <label><input type="checkbox" name="ids" value="${s.id}"> 选择</label>
              </div>
            </div>
          </c:forEach>
        </div>
      </form>
    </c:otherwise>
  </c:choose>
<%@ include file="common/footer.jspf" %>
