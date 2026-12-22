<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="社区操作提示"/>
<c:set var="communitySection" value="error"/>
<%@ include file="header.jspf" %>
  <section class="card message-panel">
    <div class="error-image"></div>
    <p class="eyebrow">森知社区　/　<c:out value="${status}"/></p>
    <h1>${status == 401 ? '请先登录' : '社区操作提示'}</h1>
    <p class="feedback warn" role="alert"><c:out value="${errorMessage}" default="暂时无法完成这次操作。"/></p>
    <c:choose>
      <c:when test="${status == 401}"><a class="button" href="<c:url value='/login'/>">前往观察台登录</a></c:when>
      <c:otherwise><a class="button" href="<c:url value='/community'/>">返回社区动态</a></c:otherwise>
    </c:choose>
  </section>
</div>
<%@ include file="../common/footer.jspf" %>
