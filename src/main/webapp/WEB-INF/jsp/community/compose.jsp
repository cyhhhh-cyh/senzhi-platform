<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="发布分享"/>
<c:set var="section" value="posts"/>
<%@ include file="header.jspf" %>
  <h1>发布分享</h1>
  <form class="paper editor" method="post" enctype="multipart/form-data" action="<c:url value='/community/posts'/>">
    <label>分类
      <select name="category">
        <option value="NOTE">观察笔记</option>
        <option value="SCIENCE">科普分享</option>
        <option value="IDENTIFY">求鉴定</option>
      </select>
    </label>
    <label>标题<input name="title" maxlength="200" required></label>
    <label>正文<textarea name="body" rows="8" maxlength="4000" required></textarea></label>
    <label>配图（选填，最多 10 MB）<input type="file" name="file" accept="image/jpeg,image/png"></label>
    <div class="actions">
      <button type="submit">提交审核</button>
      <a href="<c:url value='/community'/>">返回社区</a>
    </div>
  </form>
</main>
</body>
</html>
