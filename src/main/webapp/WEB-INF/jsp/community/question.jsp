<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="${question.title}"/>
<c:set var="section" value="questions"/>
<%@ include file="header.jspf" %>
  <article class="paper story">
    <p class="meta"><c:out value="${question.asker}"/> · <c:out value="${question.created}"/>
      · <c:out value="${questionStates[question.state_code]}"/>
      <c:if test="${question.public_flag}"> · 已公开</c:if>
    </p>
    <h1><c:out value="${question.title}"/></h1>
    <p class="user-text"><c:out value="${question.body}"/></p>
    <c:if test="${not empty question.expert}"><p class="meta">受理专家　<c:out value="${question.expert}"/></p></c:if>
  </article>

  <section class="paper discussion">
    <h2>专家答复</h2>
    <c:if test="${empty question.replies}"><p class="empty">还没有专家答复。</p></c:if>
    <c:if test="${not empty question.replies}">
      <ol class="answer-timeline">
        <c:forEach var="answer" items="${question.replies}">
          <li>
            <p class="meta"><strong><c:out value="${answer.author}"/></strong> · <c:out value="${answer.created}"/></p>
            <p class="user-text"><c:out value="${answer.body}"/></p>
          </li>
        </c:forEach>
      </ol>
    </c:if>

    <c:if test="${actor.role == 'ADMIN' and (question.state_code == 'OPEN' or question.state_code == 'ASSIGNED')}">
      <c:choose>
        <c:when test="${empty experts}"><p class="empty">暂无可受理的专家。</p></c:when>
        <c:otherwise>
          <form class="editor" method="post" action="<c:url value='/community/questions/${question.id}/assign'/>">
            <label>受理专家
              <select name="expertId" required>
                <option value="">选择专家</option>
                <c:forEach var="expert" items="${experts}">
                  <option value="<c:out value='${expert.id}'/>" ${expert.id == question.expert_id ? 'selected' : ''}>
                    <c:out value="${expert.display_name}"/>
                  </option>
                </c:forEach>
              </select>
            </label>
            <button type="submit">分派问题</button>
          </form>
        </c:otherwise>
      </c:choose>
    </c:if>
    <c:if test="${actor.role == 'EXPERT' and actor.id == question.expert_id and (question.state_code == 'ASSIGNED' or question.state_code == 'REPLIED')}">
      <form class="editor" method="post" action="<c:url value='/community/questions/${question.id}/reply'/>">
        <label>答复内容<textarea name="body" rows="4" maxlength="2000" required></textarea></label>
        <button type="submit">提交答复</button>
      </form>
    </c:if>
    <c:if test="${not empty actor and actor.id == question.asker_id and question.state_code == 'REPLIED'}">
      <form class="editor" method="post" action="<c:url value='/community/questions/${question.id}/close'/>">
        <label class="checkline"><input type="checkbox" name="publicFlag" value="true">公开这条问答</label>
        <button type="submit">确认解决并关闭</button>
      </form>
    </c:if>
  </section>
</main>
</body>
</html>
