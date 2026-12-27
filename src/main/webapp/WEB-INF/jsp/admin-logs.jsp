<%--操作日志--%>
<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="操作日志"/>
<c:set var="section" value="admin"/>
<%@ include file="common/header.jspf" %>
  <h1>操作日志</h1>
  <p class="meta">共 ${total} 条 · <a href="${ctx}/admin">返回概览</a></p>
  <form class="form" method="get" action="${ctx}/admin/logs">
    <p class="actions">
      <label style="margin:0">操作人<input name="who" value="${who}" placeholder="账号或姓名" style="width:200px"></label>
      <label style="margin:0">业务类型<input name="action" value="${action}" placeholder="如 识别 / 审核 / 验收" style="width:220px"></label>
      <button type="submit">查询</button>
    </p>
  </form>
  <section class="card">
    <div class="table-wrap" role="region" aria-label="明细表格" tabindex="0">
      <table class="list">
        <tr><th>操作人</th><th>业务类型</th><th>接口路径</th><th>时间</th></tr>
        <c:forEach var="l" items="${items}">
          <tr>
            <td>${l.who}</td>
            <td>${l.action_name}</td>
            <td>${l.request_path}</td>
            <td>${l.created}</td>
          </tr>
        </c:forEach>
        <c:if test="${empty items}"><tr><td colspan="4">没有匹配的日志。</td></tr></c:if>
      </table>
    </div>
  </section>
  <p class="pager">
    <c:if test="${offset > 0}"><a href="${ctx}/admin/logs?who=${who}&action=${action}&offset=${offset - 20}">上一页</a></c:if>
    <c:if test="${total > offset + 20}"><a href="${ctx}/admin/logs?who=${who}&action=${action}&offset=${offset + 20}">下一页</a></c:if>
  </p>
<%@ include file="common/footer.jspf" %>
