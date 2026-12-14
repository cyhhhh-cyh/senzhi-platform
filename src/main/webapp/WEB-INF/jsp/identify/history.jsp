<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<!doctype html>
<html lang="zh-CN">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>${expertQueue ? '待复核任务' : '辨识历史'} · 森知</title>
  <link rel="stylesheet" href="<c:url value='/identify.css'/>">
  <c:if test="${not expertQueue and not empty tasks}">
    <script src="<c:url value='/identify-history.js'/>" defer></script>
  </c:if>
</head>
<body>
<main>
  <c:set var="activeIdentifyPage" value="${expertQueue ? 'expert' : 'history'}"/>
  <%@ include file="nav.jspf" %>
  <%-- 个人历史和专家的待复核列表共用这张表。 --%>
  <header class="page-heading">
    <h1>${expertQueue ? '待复核任务' : '辨识历史'}</h1>
    <c:choose>
      <c:when test="${expertQueue}">
        <a class="secondary-link" href="<c:url value='/expert'/>">查看全部待复核观察</a>
      </c:when>
      <c:otherwise>
        <a class="primary-link" href="<c:url value='/identify/upload'/>">新建辨识</a>
      </c:otherwise>
    </c:choose>
  </header>
  <section class="history-panel">
    <c:if test="${not empty historyMessage}">
      <p class="history-message" role="status"><c:out value="${historyMessage}"/></p>
    </c:if>
    <c:choose>
      <c:when test="${empty tasks}">
        <p class="empty-state">${expertQueue ? '目前没有分配给你的待复核任务。' : '还没有辨识记录。'}</p>
      </c:when>
      <c:otherwise>
        <form id="identify-history-form" method="post" action="<c:url value='/identify/history/batch-delete'/>">
          <input type="hidden" name="offset" value="${offset}">
          <div class="table-wrap" role="region" aria-label="辨识任务列表" tabindex="0">
            <table class="history-table">
              <thead>
                <tr>
                  <c:if test="${not expertQueue}">
                    <th scope="col">
                      <label class="check-label"><input id="history-select-all" type="checkbox"> 全选本页</label>
                    </th>
                  </c:if>
                  <th scope="col">文件</th>
                  <th scope="col">类型</th>
                  <th scope="col">提交时间</th>
                  <th scope="col">任务状态</th>
                  <th scope="col">复核状态</th>
                </tr>
              </thead>
              <tbody>
                <c:forEach var="task" items="${tasks}">
                  <%-- 新任务打开结果页，专家进入复核页，旧知音保留原结果入口。 --%>
                  <c:url var="detail" value="/identify/tasks/${task.id}"/>
                  <c:choose>
                    <c:when test="${expertQueue}">
                      <c:url var="detail" value="/identify/tasks/${task.id}/review"/>
                    </c:when>
                    <c:when test="${task.legacySound}">
                      <c:url var="detail" value="/observations"/>
                    </c:when>
                  </c:choose>
                  <tr>
                    <c:if test="${not expertQueue}">
                      <td>
                        <input type="checkbox" name="${task.legacySound ? 'soundIds' : 'taskIds'}" value="${task.id}"
                               aria-label="选择 <c:out value='${task.fileName}'/>">
                      </td>
                    </c:if>
                    <td><a href="${detail}"><c:out value="${task.fileName}"/></a></td>
                    <td><c:out value="${task.typeName}"/></td>
                    <td><c:out value="${task.created}"/></td>
                    <td><span class="status-badge" data-state="${task.statusCode}"><c:out value="${task.statusName}"/></span></td>
                    <td>
                      <c:if test="${not empty task.reviewName}">
                        <span class="status-badge" data-state="${task.reviewState}"><c:out value="${task.reviewName}"/></span>
                      </c:if>
                    </td>
                  </tr>
                </c:forEach>
              </tbody>
            </table>
          </div>
          <c:if test="${not expertQueue}">
            <div class="history-actions">
              <button class="delete-button" id="history-delete" type="submit">批量删除</button>
              <span id="history-selected" aria-live="polite">已选 0 条</span>
            </div>
          </c:if>
        </form>
      </c:otherwise>
    </c:choose>
    <c:set var="listPath" value="${expertQueue ? '/identify/expert' : '/identify/history'}"/>
    <div class="actions history-pagination">
      <c:if test="${offset > 0}">
        <c:url var="previous" value="${listPath}"><c:param name="offset" value="${previousOffset}"/></c:url>
        <a href="${previous}">上一页</a>
      </c:if>
      <c:if test="${hasNext}">
        <c:url var="next" value="${listPath}"><c:param name="offset" value="${offset + 20}"/></c:url>
        <a href="${next}">下一页</a>
      </c:if>
    </div>
  </section>
</main>
</body>
</html>
