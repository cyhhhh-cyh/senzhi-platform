<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%@ taglib prefix="fn" uri="jakarta.tags.functions" %>
<c:set var="pageTitle" value="${post.title}"/>
<c:set var="section" value="posts"/>
<%@ include file="header.jspf" %>
  <article class="paper story">
    <p class="meta"><c:out value="${categories[post.category]}"/> · <c:out value="${post.author}"/>
      · <c:out value="${post.created}"/> · <c:out value="${postStates[post.state_code]}"/></p>
    <h1><c:out value="${post.title}"/></h1>
    <p class="user-text"><c:out value="${post.body}"/></p>
    <c:if test="${post.has_image}">
      <img class="post-photo" src="<c:url value='/api/posts/${post.id}/image'/>" alt="帖子配图">
    </c:if>
    <c:if test="${not empty post.review_note}">
      <p class="meta">审核意见：<c:out value="${post.review_note}"/></p>
    </c:if>
    <c:if test="${post.state_code == 'DRAFT'}">
      <p class="meta">草稿仅自己可见。</p>
      <div class="actions">
        <a class="button" href="<c:url value='/community/posts/new'><c:param name="id" value="${post.id}"/></c:url>">继续编辑</a>
      </div>
    </c:if>
    <c:if test="${post.state_code == 'PUBLISHED'}">
      <div class="post-participation">
        <c:choose>
          <c:when test="${not empty actor}">
            <form method="post" action="<c:url value='/community/posts/${post.id}/like'/>">
              <button type="submit" class="secondary">${post.liked ? '取消点赞' : '点赞'} · <c:out value="${post.likes}"/></button>
            </form>
            <c:if test="${actor.id != post.author_id}">
              <details>
                <summary>举报帖子</summary>
                <form class="editor report-form" method="post" action="<c:url value='/community/posts/${post.id}/report'/>">
                  <label>举报原因<textarea name="reason" rows="3" maxlength="400" required></textarea></label>
                  <button type="submit">提交举报</button>
                </form>
              </details>
            </c:if>
          </c:when>
          <c:otherwise><p class="meta"><c:out value="${post.likes}"/> 赞 · 登录后可参与互动。</p></c:otherwise>
        </c:choose>
      </div>
    </c:if>
  </article>
  <section class="paper discussion" id="comments">
    <h2>评论（${fn:length(post.comments)}）</h2>
    <c:if test="${empty post.comments}"><p class="empty">还没有评论。</p></c:if>
    <c:forEach var="comment" items="${post.comments}">
      <article class="reply">
        <p class="meta"><strong><c:out value="${comment.author}"/></strong> · <c:out value="${comment.created}"/></p>
        <p class="user-text"><c:out value="${comment.body}"/></p>
      </article>
    </c:forEach>
    <c:if test="${not empty actor and post.state_code == 'PUBLISHED'}">
      <form class="editor comment-form" method="post" action="<c:url value='/community/posts/${post.id}/comments'/>">
        <label>写下评论<textarea name="body" rows="3" maxlength="1000" required></textarea></label>
        <button type="submit">发表评论</button>
      </form>
    </c:if>
  </section>
</main>
</body>
</html>
