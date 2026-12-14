<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="知道 · 智能问答"/>
<c:set var="section" value="qa"/>
<%@ include file="common/header.jspf" %>
  <h1>知道 · 智能问答</h1>
  <div class="two-cols">
    <div>
      <section class="card">
        <h2>有什么可以帮你？</h2>
        <p class="meta">系统根据平台知识库（关键词匹配）为你回答；找不到答案会提示知识范围。</p>
        <form class="form" method="post" action="${ctx}/qa/ask">
          <label>输入问题<textarea name="question" required maxlength="200" placeholder="例如：如何提交有效的野外观察记录？"></textarea></label>
          <button type="submit">提问</button>
        </form>
      </section>
      <c:if test="${not empty answer}">
        <section class="card">
          <h2>回答（${answer.mode}）</h2>
          <p>${answer.answer}</p>
          <c:if test="${not empty answer.ref}"><p class="meta">来源：${answer.ref}</p></c:if>
          <form class="form" method="post" action="${ctx}/qa/to-expert">
            <input type="hidden" name="question" value="${answer.question}">
            <input type="hidden" name="answer" value="${answer.answer}">
            <label>补充说明<textarea name="note" maxlength="1000" placeholder="补充观察到的细节、时间地点，方便专家判断（可留空）。"></textarea></label>
            <button class="secondary" type="submit">继续请教专家</button>
          </form>
        </section>
      </c:if>
    </div>
    <section class="card">
      <h2>最近问答记录</h2>
      <form method="post" action="${ctx}/qa/history/batch-delete"
            onsubmit="return confirm('确认删除已勾选的问答历史？')">
        <c:if test="${not empty history}">
          <p class="actions">
            <button class="danger" type="submit">批量删除</button>
            <label style="margin:0"><input type="checkbox" onclick="toggleAll(this)"> 全选本页</label>
          </p>
        </c:if>
        <c:forEach var="item" items="${history}">
          <div class="cand" style="display:block">
            <label><input type="checkbox" name="ids" value="${item.id}"></label>
            <span class="meta">${item.created_at} · ${item.mode}</span>
            <p><b>${item.question}</b></p>
            <p>${item.answer}</p>
          </div>
        </c:forEach>
      </form>
      <c:if test="${empty history}"><p class="empty">暂无问答历史。</p></c:if>
    </section>
  </div>
<%@ include file="common/footer.jspf" %>
