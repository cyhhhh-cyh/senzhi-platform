<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="站内通知"/>
<c:set var="communitySection" value="notices"/>
<%@ include file="header.jspf" %>
  <div class="community-title">
    <div>
      <p class="eyebrow">NOTIFICATIONS</p>
      <h1><ui:icon name="bell"/>站内通知 <span class="status">${unread} 条未读</span></h1>
    </div>
    <c:if test="${unread > 0}">
      <form method="post" action="${ctx}/community/notices/read-all">
        <button type="submit">全部标记已读</button>
      </form>
    </c:if>
  </div>
  <c:choose>
    <c:when test="${empty notices}"><section class="card empty">还没有站内通知。</section></c:when>
    <c:otherwise>
      <form id="notice-batch" class="actions batch notice-delete" method="post" action="${ctx}/community/notices/delete">
        <label><input type="checkbox" class="select-all"> 全选本页</label>
        <button class="danger" type="submit">删除选中</button>
      </form>
      <section class="card inbox">
        <c:forEach var="notice" items="${notices}">
          <article class="entry ${notice.is_read ? 'read' : 'unread'}">
            <input type="checkbox" name="ids" form="notice-batch" value="${notice.id}" aria-label="选中通知 ${notice.id}">
            <div class="entry-body">
              <p><c:out value="${notice.body}"/></p>
              <div class="entry-meta">
                <span><ui:icon name="mail"/>${notice.is_read ? '已读' : '未读'}</span>
                <span><ui:icon name="clock"/><c:out value="${notice.created}"/></span>
              </div>
            </div>
            <div class="actions">
              <form method="post" action="${ctx}/community/notices/${notice.id}/open">
                <button type="submit" class="secondary">查看</button>
              </form>
              <form class="notice-delete" method="post" action="${ctx}/community/notices/delete">
                <input type="hidden" name="ids" value="${notice.id}">
                <button type="submit" class="danger">删除</button>
              </form>
            </div>
          </article>
        </c:forEach>
      </section>
    </c:otherwise>
  </c:choose>
<%@ include file="../common/footer.jspf" %>
