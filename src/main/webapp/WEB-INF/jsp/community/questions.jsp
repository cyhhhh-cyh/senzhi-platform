<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="专家问答"/>
<c:set var="section" value="questions"/>
<%@ include file="header.jspf" %>
  <div class="actions">
    <h1>专家问答</h1>
    <c:if test="${not empty actor}">
      <a href="<c:url value='/community/questions/new'/>">我要提问</a>
    </c:if>
  </div>
  <c:if test="${not empty actor and not empty questions}">
    <form method="post" action="<c:url value='/community/questions/batch-delete'/>"
          onsubmit="return confirm('确认删除已勾选的问题？只能删除自己提出的问题。')">
      <p class="actions">
        <button type="submit">批量删除</button>
        <label><input type="checkbox" onclick="toggleAll(this)"> 全选本页</label>
      </p>
  </c:if>
  <div class="table-wrap">
    <table>
      <thead>
        <tr><c:if test="${not empty actor}"><th></th></c:if><th>问题标题</th><th>提问人</th><th>状态</th><th>时间</th></tr>
      </thead>
      <tbody>
        <c:if test="${empty questions}"><tr><td colspan="5">还没有可查看的问答。</td></tr></c:if>
        <c:forEach var="question" items="${questions}">
          <tr>
            <c:if test="${not empty actor}"><td><input type="checkbox" name="ids" value="${question.id}"></td></c:if>
            <td><a href="<c:url value='/community/questions/${question.id}'/>"><c:out value="${question.title}"/></a></td>
            <td><c:out value="${question.asker}"/></td>
            <td><c:out value="${questionStates[question.state_code]}"/></td>
            <td><c:out value="${question.created}"/></td>
          </tr>
        </c:forEach>
      </tbody>
    </table>
  </div>
  <c:if test="${not empty actor and not empty questions}">
    </form>
  </c:if>
</main>
</body>
</html>
