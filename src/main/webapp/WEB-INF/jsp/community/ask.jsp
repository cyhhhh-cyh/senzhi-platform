<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="向专家提问"/>
<c:set var="section" value="questions"/>
<%@ include file="header.jspf" %>
  <h1>向专家提问</h1>
  <form class="paper editor" method="post" action="<c:url value='/community/questions'/>">
    <label>问题标题<input name="title" maxlength="200" required></label>
    <label>问题背景<textarea name="body" rows="7" maxlength="2000" required></textarea></label>
    <p class="meta">提交后由管理员分派，专家答复会通过站内通知提醒你。</p>
    <div class="actions">
      <button type="submit">提交问题</button>
      <a href="<c:url value='/community/questions'/>">返回问答列表</a>
    </div>
  </form>
</main>
</body>
</html>
