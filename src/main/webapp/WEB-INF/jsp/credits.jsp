<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="数据来源"/>
<c:set var="section" value=""/>
<%@ include file="common/header.jspf" %>
  <h1>数据来源</h1>
  <section class="card">
    <div class="table-wrap" role="region" aria-label="明细表格" tabindex="0">
      <table class="list">
        <tr><th style="width:150px">内容</th><th>说明</th></tr>
        <c:forEach var="c" items="${credits}">
          <tr><td><b>${c.name}</b></td><td>${c.source}</td></tr>
        </c:forEach>
      </table>
    </div>
  </section>
<%@ include file="common/footer.jspf" %>
