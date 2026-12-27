<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="知道 · 智能问答"/>
<c:set var="section" value="qa"/>
<%@ include file="common/header.jspf" %>

<style>
  .chat-wrap { display: flex; flex-direction: column; gap: 16px; }
  .chat-container {
    display: flex; flex-direction: column; gap: 18px;
    height: 560px; overflow-y: auto; padding: 18px;
    border: 1px solid var(--line); border-radius: var(--card-radius);
    background: var(--mist);
  }
  .chat-row { display: flex; gap: 10px; max-width: 78%; position: relative; }
  .chat-row.user { align-self: flex-end; flex-direction: row-reverse; }
  .chat-avatar {
    flex-shrink: 0; width: 38px; height: 38px; border-radius: 50%;
    display: flex; align-items: center; justify-content: center;
    font-weight: 700; font-size: 15px; color: #fff;
  }
  .chat-row.assistant .chat-avatar { background: var(--forest-dark); }
  .chat-row.user .chat-avatar { background: var(--forest); }
  .chat-bubble {
    padding: 12px 14px; border-radius: 12px; line-height: 1.6;
    background: var(--white); border: 1px solid var(--line);
  }
  .chat-row.user .chat-bubble { background: var(--forest); color: #fff; border-color: var(--forest); }
  .chat-meta { margin-top: 6px; font-size: .78rem; color: var(--muted); }
  .chat-row.user .chat-meta { color: #d9e9de; }
  .chat-source { margin-top: 6px; font-size: .82rem; color: var(--forest); }
  .expert-form { margin-top: 12px; padding-top: 12px; border-top: 1px dashed var(--line); }
  .expert-form textarea { min-height: 64px; margin: 6px 0 10px; }
  .chat-input-bar { display: flex; gap: 10px; align-items: flex-end; }
  .chat-input-bar textarea { flex: 1; min-height: 48px; resize: none; }
  .chat-toolbar { display: flex; justify-content: space-between; align-items: center; padding: 0 4px; flex-wrap: wrap; gap: 10px; }
  .empty-chat { margin: auto; text-align: center; color: var(--muted); }
  .delete-check { width: 16px; height: 16px; align-self: flex-start; margin-top: 10px; }
</style>

<h1>知道 · 智能问答</h1>

<div class="chat-wrap">
  <!-- 顶部工具栏：批量删除历史，承载所有勾选框与全选按钮 -->
  <c:if test="${not empty history}">
    <div class="chat-toolbar">
      <p class="meta" style="margin:0">系统根据平台知识库关键词匹配回答，找不到答案会提示知识范围，可转专家解答。</p>
      <form class="inline" id="historyDeleteForm" method="post" action="${ctx}/qa/history/batch-delete" data-site-confirm="确认删除已勾选的问答历史？">
        <label style="font-size:.88rem; margin-right:8px"><input type="checkbox" data-select-page> 全选</label>
        <button class="danger" type="submit">删除勾选历史</button>
      </form>
    </div>
  </c:if>
  <c:if test="${empty history}">
    <div class="chat-toolbar">
      <p class="meta" style="margin:0">系统根据平台知识库关键词匹配回答，找不到答案会提示知识范围，可转专家解答。</p>
    </div>
  </c:if>

  <!-- 对话滚动区 -->
  <div class="chat-container" id="chatContainer">
    <c:choose>
      <c:when test="${not empty history}">
        <!-- 历史对话渲染 -->
        <c:forEach var="item" items="${history}">
          <!-- 历史记录删除勾选框，归属到删除表单 -->
          <input type="checkbox" class="delete-check" name="ids" value="${item.id}" form="historyDeleteForm">
          <!-- 用户消息气泡 -->
          <div class="chat-row user">
            <div class="chat-avatar"><c:out value="${fn:toUpperCase(fn:substring(actor.name,0,1))}"/></div>
            <div class="chat-bubble">
              <div><c:out value="${item.question}"/></div>
              <div class="chat-meta">${item.created_at}</div>
            </div>
          </div>
          <!-- 系统回答气泡 -->
          <div class="chat-row assistant">
            <div class="chat-avatar">森</div>
            <div class="chat-bubble">
              <div><c:out value="${item.answer}"/></div>
              <c:if test="${not empty item.ref}"><div class="chat-source">来源：${item.ref}</div></c:if>
              <div class="chat-meta">${item.mode == 'KEYWORD' ? '知识库匹配' : '超出知识范围'}</div>
            </div>
          </div>
        </c:forEach>
      </c:when>
      <c:otherwise>
        <div class="empty-chat">
          <p>还没有对话记录，在下方输入你的问题开始提问吧。</p>
        </div>
      </c:otherwise>
    </c:choose>

    <!-- 刚提交后当前回答的展示 -->
    <c:if test="${not empty answer}">
      <!-- 当前用户问题气泡 -->
      <div class="chat-row user">
        <div class="chat-avatar"><c:out value="${fn:toUpperCase(fn:substring(actor.name,0,1))}"/></div>
        <div class="chat-bubble">
          <div><c:out value="${answer.question}"/></div>
        </div>
      </div>
      <!-- 当前系统回答气泡 -->
      <div class="chat-row assistant">
        <div class="chat-avatar">森</div>
        <div class="chat-bubble">
          <div><c:out value="${answer.answer}"/></div>
          <c:if test="${not empty answer.ref}"><div class="chat-source">来源：${answer.ref}</div></c:if>
          <div class="chat-meta">${answer.mode == 'KEYWORD' ? '知识库匹配' : '超出知识范围'}</div>

          <!-- 转专家表单 -->
          <div class="expert-form">
            <p class="meta">这个问题没得到满意答案？可以转给专家进一步解答。</p>
            <form class="form" method="post" action="${ctx}/qa/to-expert">
              <input type="hidden" name="question" value="${answer.question}">
              <input type="hidden" name="answer" value="${answer.answer}">
              <label>补充说明（可留空）<textarea name="note" maxlength="1000" placeholder="补充观察到的细节、时间地点，方便专家判断"></textarea></label>
              <button class="secondary" type="submit">继续请教专家</button>
            </form>
          </div>
        </div>
      </div>
    </c:if>
  </div>

  <!-- 底部提问输入栏 -->
  <form class="chat-input-bar" method="post" action="${ctx}/qa/ask">
    <textarea name="question" required maxlength="200" placeholder="输入你想了解的物种、功能使用、观察记录相关问题…"></textarea>
    <button type="submit">发送</button>
  </form>
</div>

<%@ include file="common/footer.jspf" %>
