<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="专家问答"/>
<c:set var="communitySection" value="questions"/>
<%@ include file="header.jspf" %>
  <div class="community-title">
    <div>
      <p class="eyebrow">EXPERT Q&amp;A</p>
      <h1><ui:icon name="question"/>专家问答</h1>
    </div>
    <c:if test="${not empty actor}">
      <a class="button" href="${ctx}/community/questions/new"><ui:icon name="edit"/>我要提问</a>
    </c:if>
  </div>
  <p class="intro">带上现场照片或录音，向专家请教观察中遇到的问题。</p>
  <c:if test="${not empty actor and not empty questions}">
    <form id="question-batch" class="actions batch" method="post" action="${ctx}/community/questions/batch-delete"
          data-confirm="确认删除已勾选的问题？只能删除自己提出的问题。">
      <label><input type="checkbox" class="select-all"> 全选本页</label>
      <button class="danger" type="submit">批量删除</button>
    </form>
  </c:if>
  <c:if test="${empty questions}"><section class="card empty">还没有可查看的问答。</section></c:if>
  <c:forEach var="question" items="${questions}">
    <section class="card entry">
      <c:if test="${not empty actor}">
        <input type="checkbox" form="question-batch" name="ids" value="${question.id}" aria-labelledby="question-${question.id}">
      </c:if>
      <div class="entry-body">
        <div class="entry-heading">
          <h2><a id="question-${question.id}" href="${ctx}/community/questions/${question.id}"><c:out value="${question.title}"/></a></h2>
          <span class="status"><c:out value="${questionStates[question.state_code]}"/></span>
        </div>
        <div class="entry-meta">
          <span><ui:icon name="user"/><c:out value="${question.asker}"/></span>
          <span><ui:icon name="clock"/><c:out value="${question.created}"/></span>
        </div>
      </div>
    </section>
  </c:forEach>
<%@ include file="../common/footer.jspf" %>
