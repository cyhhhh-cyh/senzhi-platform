<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<!doctype html>
<html lang="zh-CN">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>操作未完成 · 森知</title>
  <link rel="stylesheet" href="<c:url value='/identify.css'/>">
</head>
<body>
<main>
  <%@ include file="nav.jspf" %>
  <header class="page-heading"><h1>操作未完成</h1></header>
  <section class="error-panel">
    <p class="notice" role="alert"><c:out value="${message}" default="请稍后再试。"/></p>
    <div class="actions">
      <c:choose>
        <c:when test="${status == 401}">
          <a class="primary-link" href="<c:url value='/'/>">返回观察台登录</a>
        </c:when>
        <c:otherwise>
          <a class="primary-link" href="<c:url value='/identify/upload'/>">返回上传页</a>
          <a href="<c:url value='/identify/history'/>">查看辨识历史</a>
        </c:otherwise>
      </c:choose>
    </div>
  </section>
</main>
</body>
</html>
