<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="样本管理"/>
<c:set var="section" value="admin"/>
<%@ include file="common/header.jspf" %>
  <h1>样本管理</h1>
  <p class="meta">样本总数 ${stats.total} 条，待鉴定 ${stats.pending} 条。</p>
  <form class="form" method="get" action="${ctx}/admin/samples">
    <p class="actions">
      <label style="margin:0">物种编号<input name="species" value="${species}" placeholder="留空=全部" style="width:220px"></label>
      <label style="margin:0">介质
        <select name="media">
          <option value="">全部</option>
          <option value="IMAGE" ${media == 'IMAGE' ? 'selected' : ''}>图像</option>
          <option value="AUDIO" ${media == 'AUDIO' ? 'selected' : ''}>音频</option>
        </select>
      </label>
      <button type="submit">筛选</button>
    </p>
  </form>
  <form method="post" action="${ctx}/admin/samples/batch-delete"
        onsubmit="return confirm('确认删除已勾选的样本？删除后样本不再显示，历史引用保留。')">
    <p class="actions">
      <button class="danger" type="submit">批量删除</button>
      <label style="margin:0"><input type="checkbox" onclick="toggleAll(this)"> 全选本页</label>
    </p>
    <section class="card">
      <div class="table-wrap" role="region" aria-label="明细表格" tabindex="0">
        <table class="list">
          <tr><th></th><th>物种</th><th>介质</th><th>来源</th><th>文件</th><th>上传时间</th><th></th></tr>
          <c:forEach var="s" items="${items}">
            <tr>
              <td><input type="checkbox" name="ids" value="${s.id}"></td>
              <td>${empty s.cn ? '待鉴定' : s.cn}</td>
              <td>${s.media_type == 'IMAGE' ? '图像' : '音频'}</td>
              <td>${s.source_type}</td>
              <td>${s.file_name}</td>
              <td>${s.created}</td>
              <td><c:if test="${s.has_file}"><a href="${ctx}/api/samples/${s.id}/file" target="_blank">查看</a></c:if></td>
            </tr>
          </c:forEach>
          <c:if test="${empty items}"><tr><td colspan="7">暂无样本。</td></tr></c:if>
        </table>
      </div>
    </section>
  </form>
<%@ include file="common/footer.jspf" %>
