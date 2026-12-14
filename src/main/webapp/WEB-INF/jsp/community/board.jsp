<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="${mine ? '我的发布' : '社区动态'}"/>
<c:set var="communitySection" value="${mine ? 'mine' : 'posts'}"/>
<%@ include file="header.jspf" %>
  <section class="card">
    <div class="actions heading">
      <h1><c:out value="${pageTitle}"/></h1>
      <c:if test="${not empty actor}">
        <a class="button" href="<c:url value='/community/posts/new'/>">发布分享</a>
      </c:if>
    </div>
    <c:if test="${not mine}">
      <form class="actions" method="get" action="<c:url value='/community'/>">
        <label for="category">帖子分类</label>
        <select id="category" name="category">
          <option value="">全部</option>
          <option value="NOTE" ${category == 'NOTE' ? 'selected' : ''}>观察笔记</option>
          <option value="SCIENCE" ${category == 'SCIENCE' ? 'selected' : ''}>科普分享</option>
          <option value="IDENTIFY" ${category == 'IDENTIFY' ? 'selected' : ''}>求鉴定</option>
        </select>
        <button type="submit">筛选</button>
      </form>
    </c:if>
    <%-- 社区动态显示作者，我的发布显示审核状态并支持复选批量删除。 --%>
    <c:choose>
      <c:when test="${mine and not empty items}">
        <form method="post" action="<c:url value='/community/posts/batch-delete'/>"
              data-confirm="确认删除已勾选的帖子？删除后不再显示，历史评论保留。">
          <p class="actions">
            <button class="danger" type="submit">批量删除</button>
            <label><input type="checkbox" class="select-all"> 全选本页</label>
          </p>
          <div class="table-wrap">
            <table class="list">
              <thead>
                <tr><th></th><th>标题</th><th>分类</th><th>状态</th><th>时间</th></tr>
              </thead>
              <tbody>
                <c:forEach var="item" items="${items}">
                  <tr>
                    <td><input type="checkbox" name="ids" value="${item.id}"></td>
                    <td><a href="<c:url value='/community/posts/${item.id}'/>"><c:out value="${empty item.title ? '无标题草稿' : item.title}"/></a></td>
                    <td><c:out value="${categories[item.category]}"/></td>
                    <td><span class="status"><c:out value="${postStates[item.state_code]}"/></span></td>
                    <td><c:out value="${item.created}"/></td>
                  </tr>
                </c:forEach>
              </tbody>
            </table>
          </div>
        </form>
      </c:when>
      <c:otherwise>
        <div class="table-wrap">
          <table class="list">
            <thead>
              <tr>
                <th>标题</th>
                <c:if test="${not mine}"><th>作者</th></c:if>
                <th>分类</th>
                <c:if test="${mine}"><th>状态</th></c:if>
                <th>时间</th>
              </tr>
            </thead>
            <tbody>
              <c:if test="${empty items}">
                <tr><td colspan="4">${mine ? '你还没有发布过内容。' : '当前分类还没有公开帖子。'}</td></tr>
              </c:if>
              <c:forEach var="item" items="${items}">
                <tr>
                  <td><a href="<c:url value='/community/posts/${item.id}'/>"><c:out value="${empty item.title ? '无标题草稿' : item.title}"/></a></td>
                  <c:if test="${not mine}"><td><c:out value="${item.author}"/></td></c:if>
                  <td><c:out value="${categories[item.category]}"/></td>
                  <c:if test="${mine}"><td><span class="status"><c:out value="${postStates[item.state_code]}"/></span></td></c:if>
                  <td><c:out value="${item.created}"/></td>
                </tr>
              </c:forEach>
            </tbody>
          </table>
        </div>
      </c:otherwise>
    </c:choose>
    <c:if test="${not mine}">
      <nav class="pager" aria-label="帖子分页">
        <c:if test="${listing.offset > 0}">
          <c:url var="previous" value="/community">
            <c:param name="category" value="${category}"/>
            <c:param name="offset" value="${listing.offset - 10}"/>
          </c:url>
          <a href="${previous}">上一页</a>
        </c:if>
        <span>共 <c:out value="${listing.total}"/> 条</span>
        <c:if test="${listing.total > listing.offset + 10}">
          <c:url var="next" value="/community">
            <c:param name="category" value="${category}"/>
            <c:param name="offset" value="${listing.offset + 10}"/>
          </c:url>
          <a href="${next}">下一页</a>
        </c:if>
      </nav>
    </c:if>
  </section>
<%@ include file="../common/footer.jspf" %>
