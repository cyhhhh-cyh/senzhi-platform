<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="社区审核"/>
<c:set var="communitySection" value="moderation"/>
<%@ include file="header.jspf" %>
  <div class="community-title">
    <div>
      <p class="eyebrow">MODERATION</p>
      <h1>社区审核</h1>
    </div>
    <a class="button secondary" href="<c:url value='/admin'/>">返回系统概览</a>
  </div>
  <nav class="review-nav" aria-label="审核栏目">
    <a href="#posts">待审帖子 <strong>${fn:length(pendingPosts)}</strong></a><a href="#comments">评论管理 <strong>${fn:length(comments)}</strong></a>
    <a href="#reports">举报处理 <strong>${fn:length(reports)}</strong></a><a href="#questions">问题分派 <strong>${fn:length(questions)}</strong></a>
  </nav>
  <section class="card" id="posts">
    <h2><ui:icon name="book"/>待审帖子</h2>
    <div class="table-wrap">
      <table class="list">
        <thead>
          <tr><th>帖子标题</th><th>作者</th><th>时间</th><th>审核</th></tr>
        </thead>
        <tbody>
          <c:if test="${empty pendingPosts}"><tr><td colspan="4">没有待审核的帖子。</td></tr></c:if>
          <c:forEach var="post" items="${pendingPosts}">
            <tr>
              <td><a href="<c:url value='/community/posts/${post.id}'/>"><c:out value="${post.title}"/></a></td>
              <td><c:out value="${post.author}"/></td>
              <td><c:out value="${post.created}"/></td>
              <td>
                <form method="post" action="<c:url value='/community/moderation/posts/${post.id}'/>">
                  <label>审核意见（退回或下架必填）<input name="note" maxlength="400"></label>
                  <div class="actions">
                    <button name="action" value="APPROVED" type="submit">通过</button>
                    <button class="secondary" name="action" value="REJECTED" type="submit">退回</button>
                    <button class="danger" name="action" value="REMOVE" type="submit">下架</button>
                  </div>
                </form>
              </td>
            </tr>
          </c:forEach>
        </tbody>
      </table>
    </div>
  </section>

  <section class="card" id="comments">
    <h2><ui:icon name="comment"/>评论管理</h2>
    <div class="table-wrap">
      <table class="list">
        <thead>
          <tr><th>帖子标题</th><th>评论人</th><th>评论内容</th><th>时间</th><th>操作</th></tr>
        </thead>
        <tbody>
          <c:if test="${empty comments}"><tr><td colspan="5">没有需要查看的公开评论。</td></tr></c:if>
          <c:forEach var="comment" items="${comments}">
            <tr>
              <td><a href="<c:url value='/community/posts/${comment.post_id}'/>?published=true#comments"><c:out value="${comment.title}"/></a></td>
              <td><c:out value="${comment.author}"/></td>
              <td class="user-text"><c:out value="${comment.body}"/></td>
              <td><c:out value="${comment.created}"/></td>
              <td>
                <form method="post" action="<c:url value='/community/moderation/comments/${comment.id}/hide'/>">
                  <button class="danger" type="submit">隐藏评论</button>
                </form>
              </td>
            </tr>
          </c:forEach>
        </tbody>
      </table>
    </div>
  </section>

  <section class="card" id="reports">
    <h2><ui:icon name="flag"/>举报处理</h2>
    <div class="table-wrap">
      <table class="list">
        <thead>
          <tr><th>帖子标题</th><th>举报人</th><th>举报原因</th><th>时间</th><th>状态</th><th>处理</th></tr>
        </thead>
        <tbody>
          <c:if test="${empty reports}"><tr><td colspan="6">没有举报记录。</td></tr></c:if>
          <c:forEach var="report" items="${reports}">
            <tr>
              <td><a href="<c:url value='/community/posts/${report.post_id}'/>?published=true"><c:out value="${report.title}"/></a></td>
              <td><c:out value="${report.reporter}"/></td>
              <td class="user-text"><c:out value="${report.reason}"/></td>
              <td><c:out value="${report.created}"/></td>
              <td><span class="status" data-state="${report.state_code}">${report.state_code == 'PENDING' ? '待处理' : '已处理'}</span></td>
              <td>
                <c:choose>
                  <c:when test="${report.state_code == 'PENDING'}">
                    <form method="post" action="<c:url value='/community/moderation/reports/${report.id}'/>">
                      <label>处理意见（选填）<input name="note" maxlength="400"></label>
                      <div class="actions">
                        <button name="action" value="KEEP" type="submit">保留帖子</button>
                        <button class="danger" name="action" value="REMOVE" type="submit">下架帖子</button>
                      </div>
                    </form>
                  </c:when>
                  <c:otherwise>处理意见　<c:out value="${empty report.handle_note ? '未填写' : report.handle_note}"/></c:otherwise>
                </c:choose>
              </td>
            </tr>
          </c:forEach>
        </tbody>
      </table>
    </div>
  </section>

  <section class="card" id="questions">
    <h2><ui:icon name="question"/>问题分派</h2>
    <div class="table-wrap">
      <table class="list">
        <thead>
          <tr><th>问题标题</th><th>提问人</th><th>状态</th><th>受理专家</th></tr>
        </thead>
        <tbody>
          <c:if test="${empty questions}"><tr><td colspan="4">没有可分派的问题。</td></tr></c:if>
          <c:forEach var="question" items="${questions}">
            <tr>
              <td><a href="<c:url value='/community/questions/${question.id}'/>"><c:out value="${question.title}"/></a></td>
              <td><c:out value="${question.asker}"/></td>
              <td><span class="status"><c:out value="${questionStates[question.state_code]}"/></span></td>
              <td><c:out value="${empty question.expert ? '未分派' : question.expert}"/></td>
            </tr>
          </c:forEach>
        </tbody>
      </table>
    </div>
  </section>
</div>
<%@ include file="../common/footer.jspf" %>
