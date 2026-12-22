<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="${question.title}"/>
<c:set var="communitySection" value="questions"/>
<%@ include file="header.jspf" %>
  <a class="back-link" href="${ctx}/community/questions">‹ 返回专家问答</a>
  <section class="card story">
    <p class="eyebrow">专家问答　/　Q &amp; A</p>
    <h1><c:out value="${pageTitle}"/></h1>
    <p class="meta"><ui:icon name="user"/><c:out value="${question.asker}"/>  · <ui:icon name="clock"/><c:out value="${question.created}"/>
      · <span class="status" data-state="${question.state_code}"><c:out value="${questionStates[question.state_code]}"/></span>
      <c:if test="${question.public_flag}"> · 已公开</c:if>
    </p>
    <p class="user-text"><c:out value="${question.body}"/></p>
    <c:if test="${not empty question.direction}"><p>咨询方向　<c:out value="${question.direction}"/></p></c:if>
    <c:if test="${not empty question.preferred_expert}"><p>意向专家　<c:out value="${question.preferred_expert}"/></p></c:if>
    <c:if test="${question.has_attachment}">
      <c:url var="attachment" value="/community/questions/${question.id}/attachment"/>
      <c:choose>
        <c:when test="${not empty question.attachment_mime and question.attachment_mime.startsWith('audio/')}">
          <audio controls preload="none" src="${attachment}" aria-label="问题录音"></audio>
        </c:when>
        <c:otherwise><img src="${attachment}" alt="问题附件"></c:otherwise>
      </c:choose>
    </c:if>
    <c:if test="${not empty question.observation_id}">
      <p><a href="<c:url value='/observations/${question.observation_id}'/>">关联的观察记录</a>
        <small><c:out value="${question.linked_observation_note}"/></small></p>
    </c:if>
    <c:if test="${not empty question.expert}"><p>受理专家　<c:out value="${question.expert}"/></p></c:if>
  </section>

  <section class="card conversation">
    <h2><ui:icon name="comment"/>专家答复</h2>
    <c:if test="${empty question.replies}"><p class="empty">还没有专家答复。</p></c:if>
    <c:if test="${not empty question.replies}">
      <ol class="timeline">
        <c:forEach var="answer" items="${question.replies}">
          <li class="reply">
            <p class="meta"><ui:icon name="user"/><strong><c:out value="${answer.author}"/></strong> · <c:out value="${answer.created}"/></p>
            <p class="user-text"><c:out value="${answer.body}"/></p>
            <c:if test="${not empty answer.attachment_mime}">
              <c:url var="material" value="/community/questions/${question.id}/replies/${answer.id}/attachment"/>
              <c:choose>
                <c:when test="${answer.attachment_mime.startsWith('audio/')}">
                  <audio controls preload="none" src="${material}" aria-label="补充录音"></audio>
                </c:when>
                <c:otherwise><img src="${material}" alt="补充图片"></c:otherwise>
              </c:choose>
            </c:if>
          </li>
        </c:forEach>
      </ol>
    </c:if>

    <c:if test="${actor.role == 'ADMIN' and (question.state_code == 'OPEN' or question.state_code == 'ASSIGNED')}">
      <c:choose>
        <c:when test="${empty experts}"><p>暂无可受理的专家。</p></c:when>
        <c:otherwise>
          <form class="form" method="post" action="<c:url value='/community/questions/${question.id}/assign'/>">
            <label>受理专家
              <select name="expertId" required>
                <option value="">选择专家</option>
                <c:forEach var="expert" items="${experts}">
                  <option value="<c:out value='${expert.id}'/>" ${expert.id == question.expert_id ? 'selected' : ''}>
                    <c:out value="${expert.display_name}"/>
                    <c:if test="${not empty expert.direction}">（<c:out value="${expert.direction}"/>）</c:if>
                    <c:if test="${expert.id == question.preferred_expert_id}">（提问人意向）</c:if>
                  </option>
                </c:forEach>
              </select>
            </label>
            <button type="submit">分派问题</button>
          </form>
        </c:otherwise>
      </c:choose>
    </c:if>
    <c:if test="${actor.role == 'EXPERT' and actor.id == question.expert_id and question.state_code == 'ASSIGNED'}">
      <div class="actions">
        <form method="post" action="<c:url value='/community/questions/${question.id}/accept'/>">
          <button type="submit">接受分派</button>
        </form>
        <form class="form" method="post" action="<c:url value='/community/questions/${question.id}/reject'/>">
          <label>拒收原因（拒收后回到待分配）<input name="note" maxlength="400" required></label>
          <button type="submit" class="secondary">拒绝分派</button>
        </form>
      </div>
    </c:if>
    <c:if test="${actor.role == 'EXPERT' and actor.id == question.expert_id and question.state_code == 'ACCEPTED'}">
      <form class="form" method="post" action="<c:url value='/community/questions/${question.id}/reply'/>">
        <label>答复内容<textarea name="body" rows="4" maxlength="2000" required></textarea></label>
        <button type="submit">提交答复</button>
      </form>
      <form class="form" method="post" action="<c:url value='/community/questions/${question.id}/more'/>">
        <label>需要补充什么材料<textarea name="body" rows="2" maxlength="2000" required></textarea></label>
        <button type="submit" class="secondary">要求补充材料</button>
      </form>
    </c:if>
    <c:if test="${not empty actor and actor.id == question.asker_id and question.state_code == 'WAIT_SUPP'}">
      <form class="form" method="post" enctype="multipart/form-data"
            action="<c:url value='/community/questions/${question.id}/supplement'/>">
        <label>补充内容（文字和附件至少填写一项）<textarea name="body" rows="3" maxlength="2000"></textarea></label>
        <%@ include file="attachment.jspf" %>
        <button type="submit">提交补充</button>
      </form>
    </c:if>
    <c:if test="${not empty actor and actor.id == question.asker_id and question.state_code == 'REPLIED'}">
      <form class="form" method="post" action="<c:url value='/community/questions/${question.id}/close'/>">
        <label><input type="checkbox" name="publicFlag" value="true">公开这条问答及其附件</label>
        <button type="submit">确认解决并关闭</button>
      </form>
    </c:if>
  </section>
</div>
<%@ include file="../common/footer.jspf" %>
