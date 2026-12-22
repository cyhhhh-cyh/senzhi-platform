<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="${not empty draft ? '编辑草稿' : '发布分享'}"/>
<c:set var="communitySection" value="posts"/>
<%@ include file="header.jspf" %>
  <a class="back-link" href="${ctx}/community">‹ 返回社区动态</a>
  <section class="card editor post-editor">
    <div class="editor-head">
      <p class="eyebrow">FIELD NOTES</p>
      <h1><c:out value="${pageTitle}"/></h1>
    </div>
    <form class="form" method="post" enctype="multipart/form-data" action="<c:url value='/community/posts'/>">
      <c:if test="${not empty draft}"><input type="hidden" name="id" value="<c:out value='${draft.id}'/>"></c:if>
      <div class="editor-main">
        <label>标题<input name="title" placeholder="给这次观察起个标题" maxlength="200" required value="<c:out value='${draft.title}'/>"></label>
        <label class="editor-body">正文<textarea name="body" rows="6" placeholder="在哪里发现了它？有哪些细节值得分享？" maxlength="4000" required><c:out value="${draft.body}"/></textarea></label>
      </div>
      <div class="editor-options">
        <label>分类
          <select name="category">
            <option value="NOTE" ${draft.category == 'NOTE' ? 'selected' : ''}>观察笔记</option>
            <option value="SCIENCE" ${draft.category == 'SCIENCE' ? 'selected' : ''}>科普分享</option>
            <option value="IDENTIFY" ${draft.category == 'IDENTIFY' ? 'selected' : ''}>求鉴定</option>
          </select>
        </label>
        <label>配图 <span class="field-note">选填 · JPG、PNG，最大 10 MB</span><input type="file" name="file" accept="image/jpeg,image/png"></label>
        <c:if test="${draft.has_image}"><p>已保存配图。选择新图片可替换。</p></c:if>
        <div class="actions">
          <button type="submit">${empty draft ? '提交审核' : (draft.state_code == 'DRAFT' ? '提交审核' : '保存并重新提交审核')}</button>
          <c:if test="${empty draft or draft.state_code == 'DRAFT'}">
            <button class="secondary" type="submit" name="draft" value="true" formnovalidate>存为草稿</button>
          </c:if>
          <a href="<c:url value='/community'/>">取消</a>
        </div>
        <c:if test="${not empty draft and draft.state_code != 'DRAFT'}">
          <p class="meta">修改后需重新审核。已公开的原文和配图会保留到修改稿通过审核。</p>
        </c:if>
        <c:if test="${not empty draft.review_note}"><p class="meta">上次审核意见：<c:out value="${draft.review_note}"/></p></c:if>
      </div>
    </form>
  </section>
</div>
<%@ include file="../common/footer.jspf" %>
