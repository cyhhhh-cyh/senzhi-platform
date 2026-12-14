<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="向专家提问"/>
<c:set var="communitySection" value="questions"/>
<%@ include file="header.jspf" %>
  <section class="card">
    <h1><ui:icon name="question"/>向专家提问</h1>
    <form class="form" method="post" enctype="multipart/form-data" action="<c:url value='/community/questions'/>">
      <label>问题标题<input name="title" maxlength="200" required></label>
      <label>问题背景<textarea name="body" rows="7" maxlength="2000" required></textarea></label>
      <label>咨询方向（选填）<input name="direction" maxlength="60" placeholder="例如植物、鸟类"></label>
      <label>意向专家（选填，最终由管理员分派）
        <select name="preferredExpertId">
          <option value="">由管理员选择</option>
          <c:forEach var="expert" items="${experts}">
            <option value="<c:out value='${expert.id}'/>"><c:out value="${expert.display_name}"/>
              <c:if test="${not empty expert.direction}">（<c:out value="${expert.direction}"/>）</c:if>
            </option>
          </c:forEach>
        </select>
      </label>
      <%@ include file="attachment.jspf" %>
      <label>关联观察记录ID（选填，只能关联自己的）<input name="observationId" maxlength="50" placeholder="在“我的观察”里复制记录ID"></label>
      <p>提交后由管理员分派，专家答复会通过站内通知提醒你。</p>
      <div class="actions">
        <button type="submit">提交问题</button>
        <a href="<c:url value='/community/questions'/>">返回问答列表</a>
      </div>
    </form>
  </section>
<%@ include file="../common/footer.jspf" %>
