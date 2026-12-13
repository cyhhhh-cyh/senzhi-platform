<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="出错了"/>
<c:set var="section" value=""/>
<%@ include file="header.jspf" %>
  <section class="card">
    <h1><c:out value="${status}"/></h1>
    <p><c:out value="${errorMessage}"/></p>
    <p class="actions"><a class="button" href="${ctx}/">返回首页</a></p>
  </section>
<%@ include file="footer.jspf" %>
