<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="社区操作提示"/>
<c:set var="communitySection" value="error"/>
<%@ include file="header.jspf" %>
  <h1><ui:icon name="flag"/>社区操作提示</h1>
  <section class="card">
    <p class="feedback warn" role="alert"><c:out value="${errorMessage}" default="暂时无法完成这次操作。"/></p>
    <c:choose>
      <c:when test="${status == 401}"><a href="<c:url value='/login'/>">前往观察台登录</a></c:when>
      <c:otherwise><a href="<c:url value='/community'/>">返回社区动态</a></c:otherwise>
    </c:choose>
  </section>
<%@ include file="../common/footer.jspf" %>
