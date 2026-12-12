<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="专家问答"/>
<c:set var="section" value="questions"/>
<%@ include file="header.jspf" %>
  <div class="page-heading">
    <h1>专家问答</h1>
    <c:if test="${not empty actor}">
      <a class="button" href="<c:url value='/community/questions/new'/>">我要提问</a>
    </c:if>
  </div>
  <div class="thread-list">
    <c:if test="${empty questions}"><p class="empty">还没有可查看的问答。</p></c:if>
    <c:forEach var="question" items="${questions}">
      <article class="thread-row question-row">
        <div class="thread-copy">
          <h2><a href="<c:url value='/community/questions/${question.id}'/>"><c:out value="${question.title}"/></a></h2>
          <p class="meta"><c:out value="${question.asker}"/> · <c:out value="${question.created}"/>
            <c:if test="${not empty question.expert}"> · <c:out value="${question.expert}"/>受理</c:if>
            <c:if test="${empty actor or question.public_flag}"> · 已公开</c:if>
          </p>
        </div>
        <span class="status"><c:out value="${questionStates[question.state_code]}"/></span>
      </article>
    </c:forEach>
  </div>
</main>
</body>
</html>
