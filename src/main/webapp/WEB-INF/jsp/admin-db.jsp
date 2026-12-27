<%--数据库浏览--%>
<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="数据库浏览"/>
<c:set var="section" value="admin"/>
<%@ include file="common/header.jspf" %>
  <h1>数据库浏览</h1>
  <p class="meta">查询时间：${data.time}</p>
  <form class="form" method="get" action="${ctx}/admin/db">
    <p class="actions">
      <label style="margin:0">数据表
        <select name="table" style="width:260px">
          <c:forEach var="t" items="${data.tables}">
            <option value="${t}" ${t == data.name ? 'selected' : ''}>${t}</option>
          </c:forEach>
        </select>
      </label>
      <button type="submit">查看</button>
    </p>
  </form>
  <p class="meta">表 <b>${data.name}</b> 共 <b>${data.total}</b> 行，每页 50 行（BLOB 显示字节数，请用 IDEA 数据库工具/命令行查看二进制）。</p>
  <section class="card" style="overflow:auto">
    <div class="table-wrap" role="region" aria-label="明细表格" tabindex="0">
      <table class="list">
        <tr>
          <c:forEach var="col" items="${data.rows[0]}"><th>${col.key}</th></c:forEach>
        </tr>
        <c:forEach var="row" items="${data.rows}">
          <tr><c:forEach var="col" items="${row}"><td>${col.value}</td></c:forEach></tr>
        </c:forEach>
        <c:if test="${empty data.rows}"><tr><td>表是空的。</td></tr></c:if>
      </table>
    </div>
  </section>
  <p class="pager">
    <c:if test="${data.offset > 0}">
      <a href="${ctx}/admin/db?table=${data.name}&offset=${data.offset - 50}">上一页</a>
    </c:if>
    <c:if test="${data.total > data.offset + 50}">
      <a href="${ctx}/admin/db?table=${data.name}&offset=${data.offset + 50}">下一页</a>
    </c:if>
  </p>
<%@ include file="common/footer.jspf" %>
