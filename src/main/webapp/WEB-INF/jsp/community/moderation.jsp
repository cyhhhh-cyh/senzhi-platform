<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="社区审核"/>
<c:set var="section" value="moderation"/>
<%@ include file="header.jspf" %>
  <div class="page-heading">
    <h1>社区审核</h1>
    <a href="<c:url value='/'/>#admin">返回系统概览</a>
  </div>
  <nav class="section-links" aria-label="审核栏目">
    <a href="#posts">待审帖子</a><a href="#comments">评论管理</a>
    <a href="#reports">举报处理</a><a href="#questions">问题分派</a>
  </nav>
  <div class="moderation-grid">
    <section class="paper" id="posts">
      <h2>待审帖子</h2>
      <c:if test="${empty pendingPosts}"><p class="empty">没有待审核的帖子。</p></c:if>
      <c:forEach var="post" items="${pendingPosts}">
        <article class="moderation-item">
          <h3><a href="<c:url value='/community/posts/${post.id}'/>"><c:out value="${post.title}"/></a></h3>
          <p class="meta"><c:out value="${post.author}"/> · <c:out value="${post.created}"/></p>
          <form class="editor" method="post" action="<c:url value='/community/moderation/posts/${post.id}'/>">
            <label>审核意见（选填）<input name="note" maxlength="400"></label>
            <div class="actions">
              <button name="action" value="APPROVED" type="submit">通过</button>
              <button name="action" value="REJECTED" type="submit" class="secondary">退回</button>
              <button name="action" value="REMOVE" type="submit" class="danger">下架</button>
            </div>
          </form>
        </article>
      </c:forEach>
    </section>

    <section class="paper" id="reports">
      <h2>举报处理</h2>
      <c:if test="${empty reports}"><p class="empty">没有举报记录。</p></c:if>
      <c:forEach var="report" items="${reports}">
        <article class="moderation-item">
          <h3><a href="<c:url value='/community/posts/${report.post_id}'/>"><c:out value="${report.title}"/></a></h3>
          <p class="meta"><c:out value="${report.reporter}"/> · <c:out value="${report.created}"/>
            · ${report.state_code == 'PENDING' ? '待处理' : '已处理'}</p>
          <p class="user-text"><c:out value="${report.reason}"/></p>
          <c:choose>
            <c:when test="${report.state_code == 'PENDING'}">
              <form class="editor" method="post" action="<c:url value='/community/moderation/reports/${report.id}'/>">
                <label>处理意见（选填）<input name="note" maxlength="400"></label>
                <div class="actions">
                  <button name="action" value="KEEP" type="submit" class="secondary">保留帖子</button>
                  <button name="action" value="REMOVE" type="submit" class="danger">下架帖子</button>
                </div>
              </form>
            </c:when>
            <c:otherwise><p class="meta">处理意见　<c:out value="${empty report.handle_note ? '未填写' : report.handle_note}"/></p></c:otherwise>
          </c:choose>
        </article>
      </c:forEach>
    </section>

    <section class="paper" id="comments">
      <h2>评论管理</h2>
      <c:if test="${empty comments}"><p class="empty">没有需要查看的公开评论。</p></c:if>
      <c:forEach var="comment" items="${comments}">
        <article class="moderation-item">
          <h3><a href="<c:url value='/community/posts/${comment.post_id}'/>#comments"><c:out value="${comment.title}"/></a></h3>
          <p class="meta"><c:out value="${comment.author}"/> · <c:out value="${comment.created}"/></p>
          <p class="user-text"><c:out value="${comment.body}"/></p>
          <form method="post" action="<c:url value='/community/moderation/comments/${comment.id}/hide'/>">
            <button type="submit" class="danger">隐藏评论</button>
          </form>
        </article>
      </c:forEach>
    </section>

    <section class="paper" id="questions">
      <h2>问题分派</h2>
      <c:if test="${empty questions}"><p class="empty">没有可分派的问题。</p></c:if>
      <c:forEach var="question" items="${questions}">
        <article class="moderation-item">
          <h3><a href="<c:url value='/community/questions/${question.id}'/>"><c:out value="${question.title}"/></a></h3>
          <p class="meta"><c:out value="${question.asker}"/> · <c:out value="${questionStates[question.state_code]}"/>
            <c:if test="${not empty question.expert}"> · <c:out value="${question.expert}"/>受理</c:if>
          </p>
        </article>
      </c:forEach>
    </section>
  </div>
</main>
</body>
</html>
