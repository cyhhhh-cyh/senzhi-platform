<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="${not empty draft ? '编辑草稿' : '发布分享'}"/>
<c:set var="section" value="posts"/>
<%@ include file="header.jspf" %>
  <h1><c:out value="${pageTitle}"/></h1>
  <form class="paper editor" method="post" enctype="multipart/form-data" action="<c:url value='/community/posts'/>">
    <c:if test="${not empty draft}"><input type="hidden" name="id" value="<c:out value='${draft.id}'/>"></c:if>
    <label>分类
      <select name="category">
        <option value="NOTE" ${draft.category == 'NOTE' ? 'selected' : ''}>观察笔记</option>
        <option value="SCIENCE" ${draft.category == 'SCIENCE' ? 'selected' : ''}>科普分享</option>
        <option value="IDENTIFY" ${draft.category == 'IDENTIFY' ? 'selected' : ''}>求鉴定</option>
      </select>
    </label>
    <label>标题<input name="title" maxlength="200" required value="<c:out value='${draft.title}'/>"></label>
    <label>正文<textarea name="body" rows="8" maxlength="4000" required><c:out value="${draft.body}"/></textarea></label>
    <label>配图（选填，最大 10 MB）<input type="file" name="file" accept="image/jpeg,image/png"></label>
    <c:if test="${draft.has_image}"><p class="meta">已保存配图。选择新图片可替换。</p></c:if>
    <div class="actions">
      <button type="submit">提交审核</button>
      <button type="submit" name="draft" value="true" formnovalidate>存为草稿</button>
      <a href="<c:url value='/community'/>">取消</a>
    </div>
  </form>
</main>
</body>
</html>
