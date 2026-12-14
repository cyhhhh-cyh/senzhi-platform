<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%@ taglib prefix="fmt" uri="jakarta.tags.fmt" %>
<!doctype html>
<html lang="zh-CN">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>辨识结果 · 森知</title>
  <link rel="stylesheet" href="<c:url value='/identify.css'/>">
</head>
<body>
<main>
  <%@ include file="nav.jspf" %>
  <header class="page-heading">
    <div>
      <h1><c:out value="${task.typeName}"/></h1>
      <p class="page-meta"><c:out value="${task.fileName}"/> · <c:out value="${task.created}"/></p>
    </div>
    <span class="status-badge" data-state="${task.statusCode}"><c:out value="${task.statusName}"/></span>
  </header>
  <div class="detail-grid">
    <section>
      <h2>${task.sound ? '录音' : '原始图片'}</h2>
      <%@ include file="task-media.jspf" %>
      <c:if test="${not empty task.note}">
        <h3>观察说明</h3>
        <p><c:out value="${task.note}"/></p>
      </c:if>
    </section>
    <section class="result-panel" aria-label="任务结果">
      <h2>${task.statusCode == 'SUCCEEDED' ? '辨识结果' : '辨识进度'}</h2>
      <%-- 成功后按任务类型展示结果，其余状态显示处理进度和可用操作。 --%>
      <c:choose>
        <c:when test="${task.statusCode == 'SUCCEEDED'}">
          <p class="page-meta"><c:out value="${result.model}"/></p>
          <c:if test="${result.uncertain}">
            <p class="notice result-warning">这次结果不确定，可以保存后申请专家复核。</p>
          </c:if>
          <c:if test="${not empty result.explanation}">
            <p><c:out value="${result.explanation}"/></p>
          </c:if>
          <c:choose>
            <c:when test="${task.taskType == 'INDIVIDUAL'}">
              <p class="result-metric">模拟个体编号 <strong><c:out value="${result.individualId}"/></strong></p>
              <p>参考档案
                <a href="<c:url value='/species/${result.referenceId}'/>"><c:out value="${result.referenceName}"/></a>
              </p>
            </c:when>
            <c:when test="${task.taskType == 'COUNT'}">
              <p class="result-metric">模拟目标数量 <strong><c:out value="${result.count}"/></strong></p>
              <div class="table-wrap">
                <table class="identify-table" aria-label="模拟目标框坐标">
                  <thead><tr><th>框</th><th>距左</th><th>距上</th><th>宽</th><th>高</th></tr></thead>
                  <tbody>
                    <c:forEach var="box" items="${result.boxes}" varStatus="row">
                      <tr><td>${row.count}</td><td>${box.x}%</td><td>${box.y}%</td><td>${box.width}%</td><td>${box.height}%</td></tr>
                    </c:forEach>
                  </tbody>
                </table>
              </div>
            </c:when>
            <c:otherwise>
              <h3>候选物种</h3>
              <ol class="identify-candidates">
                <c:forEach var="candidate" items="${result.candidates}">
                  <li>
                    <div class="candidate-row">
                      <strong class="candidate-name">
                        <c:choose>
                          <c:when test="${not empty candidate.id}">
                            <a href="<c:url value='/species/${candidate.id}'/>"><c:out value="${candidate.name}"/></a>
                          </c:when>
                          <c:otherwise><c:out value="${candidate.name}"/></c:otherwise>
                        </c:choose>
                      </strong>
                      <c:if test="${not empty candidate.score}">
                        <span class="candidate-score">
                          ${task.sound ? '匹配分数' : '相似度'}
                          <fmt:formatNumber value="${candidate.score}" maxFractionDigits="3"/>
                        </span>
                      </c:if>
                    </div>
                    <c:if test="${not empty candidate.latin}">
                      <em class="candidate-meta"><c:out value="${candidate.latin}"/></em>
                    </c:if>
                    <c:if test="${not empty candidate.note}">
                      <p class="candidate-meta"><c:out value="${candidate.note}"/></p>
                    </c:if>
                  </li>
                </c:forEach>
              </ol>
              <c:if test="${empty result.candidates}"><p>当前类别没有可显示的候选。</p></c:if>
            </c:otherwise>
          </c:choose>
          <%-- 已保存的任务有观察详情链接，首次保存由上传者提交。 --%>
          <c:choose>
            <c:when test="${not empty task.observationId}">
              <a class="primary-link" href="<c:url value='/identify/tasks/${task.id}/review'/>">查看观察与复核</a>
            </c:when>
            <c:when test="${owner}">
              <form method="post" action="<c:url value='/identify/tasks/${task.id}/save'/>">
                <button type="submit">保存为观察记录</button>
              </form>
            </c:when>
          </c:choose>
        </c:when>
        <c:otherwise>
          <c:if test="${not empty task.errorMessage}">
            <p class="notice" role="alert"><c:out value="${task.errorMessage}"/></p>
          </c:if>
          <c:if test="${task.statusCode == 'RUNNING'}">
            <p>任务正在处理。<a href="<c:url value='/identify/tasks/${task.id}'/>">刷新状态</a></p>
          </c:if>
          <c:if test="${owner and (task.statusCode == 'PENDING' or task.statusCode == 'FAILED' or task.restartable)}">
            <form method="post" action="<c:url value='/identify/tasks/${task.id}/run'/>">
              <button type="submit">${task.statusCode == 'PENDING' ? '开始辨识' : '重试辨识'}</button>
            </form>
          </c:if>
        </c:otherwise>
      </c:choose>
    </section>
  </div>
</main>
</body>
</html>
