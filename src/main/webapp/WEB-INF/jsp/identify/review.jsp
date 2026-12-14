<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<!doctype html>
<html lang="zh-CN">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>观察与专家复核 · 森知</title>
  <link rel="stylesheet" href="<c:url value='/identify.css'/>">
</head>
<body>
<main>
  <%@ include file="nav.jspf" %>
  <header class="page-heading">
    <div>
      <h1>观察与专家复核</h1>
      <p class="page-meta">观察编号 <c:out value="${task.observationId}"/></p>
    </div>
    <span class="status-badge" data-state="${task.reviewState}"><c:out value="${task.reviewName}"/></span>
  </header>
  <div class="detail-grid">
    <section>
      <h2>原始材料</h2>
      <%@ include file="task-media.jspf" %>
      <p><c:out value="${observation.note}"/></p>
      <div class="actions">
        <a href="<c:url value='/identify/tasks/${task.id}'/>">查看原辨识结果</a>
        <a href="<c:url value='/observations/${task.observationId}'/>">打开观察详情</a>
      </div>
    </section>
    <section>
      <h2>复核意见</h2>
      <c:if test="${not empty observation.conclusion_name}">
        <p class="result-metric">专家确认的物种 <strong><c:out value="${observation.conclusion_name}"/></strong></p>
      </c:if>
      <ol class="identify-log">
        <c:forEach var="event" items="${observation.events}">
          <li>
            <div class="review-event-heading">
              <strong><c:out value="${event.actor_name}"/></strong>
              <span><c:out value="${event.created}"/></span>
            </div>
            <p><c:out value="${event.body}"/></p>
            <c:if test="${event.has_photo}">
              <c:url var="extraPhoto" value="/api/observations/${task.observationId}/photo">
                <c:param name="event" value="${event.id}"/>
              </c:url>
              <a href="${extraPhoto}">查看补充照片</a>
            </c:if>
          </li>
        </c:forEach>
      </ol>
      <%-- 观察者保存结果后，可以申请专家复核。 --%>
      <c:if test="${owner and task.reviewState == 'SAVED'}">
        <form class="review-form" method="post" action="<c:url value='/identify/tasks/${task.id}/review/request'/>">
          <label>想请专家核对什么？<textarea name="note" rows="3" maxlength="1000"></textarea></label>
          <button type="submit">申请专家复核</button>
        </form>
      </c:if>
      <%-- 专家要求补材料后，观察者可以补说明和照片。 --%>
      <c:if test="${owner and task.reviewState == 'MORE'}">
        <form class="review-form" method="post" enctype="multipart/form-data"
              action="<c:url value='/identify/tasks/${task.id}/review/supplement'/>">
          <label>补充说明<textarea name="note" rows="3" required maxlength="1000"></textarea></label>
          <label>补充照片（选填）<input type="file" name="file" accept="image/jpeg,image/png"></label>
          <button type="submit">提交补充材料</button>
        </form>
      </c:if>
      <%-- 分到这条待复核观察的专家可以提交处理意见。 --%>
      <c:if test="${assignedExpert and task.reviewState == 'PENDING'}">
        <form class="review-form" method="post" action="<c:url value='/identify/tasks/${task.id}/review/reply'/>">
          <label>处理结论
            <select name="action">
              <option value="CONFIRMED">确认物种</option>
              <option value="MORE">需要补充材料</option>
              <option value="UNRESOLVED">暂无法确定</option>
            </select>
          </label>
          <label>确认的物种（选择「确认物种」时填写）
            <select name="species">
              <option value="">请选择</option>
              <c:forEach var="item" items="${species}">
                <option value="<c:out value='${item.id}'/>"><c:out value="${item.cn}"/></option>
              </c:forEach>
            </select>
          </label>
          <label>专家意见<textarea name="opinion" rows="3" required maxlength="1000"></textarea></label>
          <button type="submit">提交专家意见</button>
        </form>
      </c:if>
    </section>
  </div>
</main>
</body>
</html>
