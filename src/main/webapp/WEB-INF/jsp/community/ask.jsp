<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="向专家提问"/>
<c:set var="communitySection" value="questions"/>
<%@ include file="header.jspf" %>
  <a class="back-link" href="${ctx}/community/questions">‹ 返回专家问答</a>
  <section class="card editor ask-editor">
    <div class="editor-head">
      <p class="eyebrow">ASK AN EXPERT</p>
      <h1>向专家提问</h1>
    </div>
    <form class="form" method="post" enctype="multipart/form-data" action="<c:url value='/community/questions'/>">
      <div class="editor-main">
        <label>问题标题<input name="title" placeholder="一句话描述你的疑问" maxlength="200" required></label>
        <label class="editor-body">问题背景<textarea name="body" rows="5" placeholder="补充时间、地点、外形或声音等观察细节" maxlength="2000" required></textarea></label>
      </div>
      <div class="editor-options">
        <label>咨询方向 <span class="field-note">选填</span><input name="direction" maxlength="60" placeholder="例如植物、鸟类"></label>
        <label>意向专家 <span class="field-note">选填 · 最终由管理员分派</span>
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
        <label>关联观察记录 ID <span class="field-note">选填 · 仅限自己的记录</span><input name="observationId" maxlength="50" placeholder="复制观察详情网址最后一段 ID"></label>
        <p>提交后由管理员分派，专家答复会通过站内通知提醒你。</p>
        <div class="actions">
          <button type="submit">提交问题</button>
          <a href="<c:url value='/community/questions'/>">返回问答列表</a>
        </div>
      </div>
    </form>
  </section>
</div>
<%@ include file="../common/footer.jspf" %>
