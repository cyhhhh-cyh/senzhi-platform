<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="站内通知"/>
<c:set var="section" value="notices"/>
<%@ include file="header.jspf" %>
  <div class="page-heading">
    <div><h1>站内通知</h1><p class="meta"><c:out value="${unread}"/> 条未读</p></div>
    <c:if test="${unread > 0}">
      <form method="post" action="<c:url value='/community/notices/read-all'/>">
        <button type="submit" class="secondary">全部标记已读</button>
      </form>
    </c:if>
  </div>
  <section class="paper">
    <c:choose>
      <c:when test="${empty notices}"><p class="empty">还没有站内通知。</p></c:when>
      <c:otherwise>
        <form id="notice-batch" class="notice-delete actions" method="post" action="<c:url value='/community/notices/delete'/>">
          <button class="danger" type="submit">删除选中</button>
        </form>
        <div class="table-wrap">
          <table class="inbox">
            <thead>
              <tr><th scope="col">勾选</th><th scope="col">消息</th><th scope="col">时间</th><th scope="col">操作</th></tr>
            </thead>
            <tbody>
              <c:forEach var="notice" items="${notices}">
                <tr class="${notice.is_read ? '' : 'unread'}">
                  <td><input type="checkbox" name="ids" form="notice-batch" value="${notice.id}"
                             aria-label="选中通知 ${notice.id}"></td>
                  <td><span class="status">${notice.is_read ? '已读' : '未读'}</span>
                    <c:out value="${notice.body}"/></td>
                  <td class="meta"><c:out value="${notice.created}"/></td>
                  <td>
                    <div class="actions compact">
                      <form method="post" action="<c:url value='/community/notices/${notice.id}/open'/>">
                        <button type="submit" class="secondary">查看</button>
                      </form>
                      <form class="notice-delete" method="post" action="<c:url value='/community/notices/delete'/>">
                        <input type="hidden" name="ids" value="${notice.id}">
                        <button type="submit" class="danger">删除</button>
                      </form>
                    </div>
                  </td>
                </tr>
              </c:forEach>
            </tbody>
          </table>
        </div>
      </c:otherwise>
    </c:choose>
  </section>
</main>
</body>
</html>
