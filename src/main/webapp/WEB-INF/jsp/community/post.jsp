<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%@ taglib prefix="fn" uri="jakarta.tags.functions" %>
<c:set var="pageTitle" value="${empty post.title ? '无标题草稿' : post.title}"/>
<c:set var="communitySection" value="posts"/>
<%@ include file="header.jspf" %>
  <a class="back-link" href="${ctx}/community">‹ 返回社区动态</a>
  <section class="card story">
    <p class="eyebrow"><c:out value="${categories[post.category]}"/>　/　FIELD NOTES</p>
    <h1><c:out value="${pageTitle}"/></h1>
    <p class="meta"><ui:icon name="user"/><c:out value="${post.author}"/>
       · <ui:icon name="clock"/><c:out value="${post.created}"/> · <span class="status" data-state="${post.state_code}"><c:out value="${postStates[post.state_code]}"/></span></p>
    <c:if test="${post.revision}">
      <p class="notice">正在查看修改稿，社区仍展示上次通过审核的版本。<a href="?published=true">查看公开版</a></p>
    </c:if>
    <c:if test="${post.original}">
      <p class="notice">正在查看公开版。<a href="?published=false">查看修改稿</a></p>
    </c:if>
    <p class="user-text"><c:out value="${post.body}"/></p>
    <c:if test="${post.has_image}">
      <img src="<c:url value='/api/posts/${post.id}/image'/>?published=${not empty post.original}" alt="帖子配图">
    </c:if>
    <c:if test="${not empty post.review_note}">
      <p class="notice">审核意见：<c:out value="${post.review_note}"/></p>
    </c:if>
    <c:if test="${post.state_code == 'DRAFT'}">
      <p>草稿仅自己可见。</p>
      <a class="button secondary" href="<c:url value='/community/posts/new'><c:param name="id" value="${post.id}"/></c:url>">继续编辑</a>
    </c:if>
    <c:if test="${not post.original and actor.id == post.author_id and (post.state_code == 'PUBLISHED' or post.state_code == 'REJECTED')}">
      <p><a class="button secondary" href="<c:url value='/community/posts/new'><c:param name="id" value="${post.id}"/></c:url>">修改内容（保存后重新进入审核）</a></p>
    </c:if>
    <c:if test="${post.state_code == 'PUBLISHED'}">
      <c:choose>
        <c:when test="${not empty actor}">
          <form method="post" action="<c:url value='/community/posts/${post.id}/like'/>">
            <button aria-pressed="${post.liked}" type="submit"><ui:icon name="like"/>${post.liked ? '取消点赞' : '点赞'} · <c:out value="${post.likes}"/></button>
          </form>
          <c:if test="${actor.id != post.author_id}">
            <details>
              <summary><ui:icon name="flag"/>举报帖子</summary>
              <form class="form" method="post" action="<c:url value='/community/posts/${post.id}/report'/>">
                <label>举报原因<textarea name="reason" rows="3" maxlength="400" required></textarea></label>
                <button type="submit">提交举报</button>
              </form>
            </details>
          </c:if>
        </c:when>
        <c:otherwise><p><c:out value="${post.likes}"/> 赞 · 登录后可参与互动。</p></c:otherwise>
      </c:choose>
    </c:if>
    <c:if test="${not empty post.history}">
      <details>
        <summary><ui:icon name="clock"/>提交与审核记录</summary>
        <ol class="timeline">
          <c:forEach var="entry" items="${post.history}">
            <li>
              <c:out value="${entry.created}"/> · <c:out value="${entry.actor}"/> · <c:out value="${entry.action_name}"/>
              （<c:out value="${empty entry.old_state ? '新建' : postStates[entry.old_state]}"/>
              → <c:out value="${postStates[entry.new_state]}"/>）
              <c:if test="${not empty entry.reason}">意见：<c:out value="${entry.reason}"/></c:if>
            </li>
          </c:forEach>
        </ol>
      </details>
    </c:if>
  </section>
  <c:if test="${post.state_code == 'PUBLISHED' or not empty post.comments}">
    <section class="card conversation" id="comments">
      <h2><ui:icon name="comment"/>评论（${fn:length(post.comments)}）</h2>
      <c:if test="${empty post.comments}"><p class="empty">还没有评论。</p></c:if>
      <c:forEach var="comment" items="${post.comments}">
        <article class="reply">
          <p class="meta"><ui:icon name="user"/><strong><c:out value="${comment.author}"/></strong> · <c:out value="${comment.created}"/></p>
          <p class="user-text"><c:out value="${comment.body}"/></p>
        </article>
      </c:forEach>
      <c:if test="${not empty actor and post.state_code == 'PUBLISHED'}">
        <form class="form" method="post" action="<c:url value='/community/posts/${post.id}/comments'/>">
          <label>写下评论<textarea name="body" rows="3" maxlength="1000" required></textarea></label>
          <button type="submit">发表评论</button>
        </form>
      </c:if>
    </section>
  </c:if>
</div>
<%@ include file="../common/footer.jspf" %>
