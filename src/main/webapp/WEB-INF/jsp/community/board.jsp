<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="${mine ? '我的发布' : '社区动态'}"/>
<c:set var="section" value="${mine ? 'mine' : 'posts'}"/>
<%@ include file="header.jspf" %>
  <div class="page-heading">
    <h1><c:out value="${pageTitle}"/></h1>
    <c:if test="${not empty actor}">
      <a class="button" href="<c:url value='/community/posts/new'/>">发布分享</a>
    </c:if>
  </div>
  <c:if test="${not mine}">
    <form class="filter-line" method="get" action="<c:url value='/community'/>">
      <label for="category">帖子分类</label>
      <select id="category" name="category">
        <option value="">全部</option>
        <option value="NOTE" ${category == 'NOTE' ? 'selected' : ''}>观察笔记</option>
        <option value="SCIENCE" ${category == 'SCIENCE' ? 'selected' : ''}>科普分享</option>
        <option value="IDENTIFY" ${category == 'IDENTIFY' ? 'selected' : ''}>求鉴定</option>
      </select>
      <button class="secondary" type="submit">筛选</button>
    </form>
  </c:if>
  <div class="thread-list">
    <c:if test="${empty items}">
      <p class="empty">${mine ? '你还没有发布过内容。' : '当前分类还没有公开帖子。'}</p>
    </c:if>
    <c:forEach var="item" items="${items}">
      <article class="thread-row">
        <div class="thread-copy">
          <div class="meta">
            <span class="category"><c:out value="${categories[item.category]}"/></span>
            <c:if test="${mine}"><c:out value="${postStates[item.state_code]}"/></c:if>
          </div>
          <h2><a href="<c:url value='/community/posts/${item.id}'/>"><c:out value="${item.title}"/></a></h2>
          <c:choose>
            <c:when test="${mine}">
              <c:if test="${not empty item.review_note}">
                <p class="excerpt"><c:out value="${item.review_note}"/></p>
              </c:if>
              <p class="meta"><c:out value="${item.created}"/></p>
            </c:when>
            <c:otherwise>
              <p class="excerpt"><c:out value="${item.body}"/></p>
              <p class="meta"><c:out value="${item.author}"/> · <c:out value="${item.created}"/>
                · <c:out value="${item.likes}"/> 赞 · <c:out value="${item.comments}"/> 条评论</p>
            </c:otherwise>
          </c:choose>
        </div>
        <c:if test="${item.has_image}">
          <img class="thread-image" src="<c:url value='/api/posts/${item.id}/image'/>" alt="帖子配图" loading="lazy">
        </c:if>
      </article>
    </c:forEach>
  </div>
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
</main>
</body>
</html>
