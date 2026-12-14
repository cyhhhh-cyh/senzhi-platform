<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="${mine ? '我的发布' : '生态社区'}"/>
<c:set var="communitySection" value="${mine ? 'mine' : 'posts'}"/>
<%@ include file="header.jspf" %>
  <div class="community-title">
    <div>
      <p class="eyebrow">${mine ? 'MY POSTS' : 'COMMUNITY'}</p>
      <h1><ui:icon name="${mine ? 'book' : 'community'}"/><c:out value="${pageTitle}"/></h1>
    </div>
    <c:if test="${not empty actor}">
      <a class="button" href="${ctx}/community/posts/new"><ui:icon name="edit"/>发布分享</a>
    </c:if>
  </div>
  <c:choose>
    <c:when test="${mine}">
      <p class="intro">查看自己的草稿、审核进度和已发布的帖子。</p>
      <c:if test="${not empty items}">
        <form class="actions batch" id="post-batch" method="post" action="${ctx}/community/posts/batch-delete"
              data-confirm="确认删除已勾选的帖子？删除后不再显示，历史评论保留。">
          <label><input type="checkbox" class="select-all"> 全选本页</label>
          <button class="danger" type="submit">批量删除</button>
        </form>
      </c:if>
    </c:when>
    <c:otherwise>
      <p class="intro">分享观察笔记和科普知识，和大家一起辨认身边的动植物。</p>
      <form method="get" action="${ctx}/community" role="search">
        <div class="post-search">
          <ui:icon name="search"/>
          <input type="search" name="q" value="<c:out value='${q}'/>" maxlength="100"
                 aria-label="搜索帖子标题或内容" placeholder="搜索帖子标题或内容…">
          <button name="category" value="<c:out value='${category}'/>">搜索</button>
        </div>
        <div class="categories" role="group" aria-label="帖子分类">
          <button name="category" value="" aria-pressed="${empty category}">全部</button>
          <button name="category" value="NOTE" aria-pressed="${category == 'NOTE'}">观察笔记</button>
          <button name="category" value="SCIENCE" aria-pressed="${category == 'SCIENCE'}">科普分享</button>
          <button name="category" value="IDENTIFY" aria-pressed="${category == 'IDENTIFY'}">求鉴定</button>
        </div>
      </form>
    </c:otherwise>
  </c:choose>
  <c:if test="${empty items}">
    <section class="card empty">
      ${mine ? '你还没有发布过内容。' : '没有找到符合条件的公开帖子。'}
      <c:if test="${not mine}"><a href="${ctx}/community">查看全部帖子</a></c:if>
    </section>
  </c:if>
  <c:forEach var="item" items="${items}">
    <section class="card entry">
      <c:if test="${mine}">
        <input type="checkbox" form="post-batch" name="ids" value="${item.id}" aria-labelledby="post-${item.id}">
      </c:if>
      <div class="entry-body">
        <div class="entry-heading">
          <h2><a id="post-${item.id}" href="${ctx}/community/posts/${item.id}${mine ? '' : '?published=true'}"><c:out value="${empty item.title ? '无标题草稿' : item.title}"/></a></h2>
          <c:if test="${mine}"><span class="status"><c:out value="${postStates[item.state_code]}"/></span></c:if>
        </div>
        <c:if test="${not mine}"><p class="excerpt"><c:out value="${item.body}"/></p></c:if>
        <div class="entry-meta">
          <c:if test="${not mine}">
            <span><ui:icon name="user"/><c:out value="${item.author}"/></span>
            <span><ui:icon name="comment"/><span class="sr-only">评论数</span>${item.comments}</span>
            <span><ui:icon name="like"/><span class="sr-only">点赞数</span>${item.likes}</span>
          </c:if>
          <span><ui:icon name="clock"/><c:out value="${item.created}"/></span>
          <span class="topic"><ui:icon name="${item.category == 'NOTE' ? 'leaf' : (item.category == 'SCIENCE' ? 'book' : 'search')}"/><c:out value="${categories[item.category]}"/></span>
        </div>
      </div>
      <c:if test="${not mine and item.has_image}">
        <img loading="lazy" class="cover" alt="帖子配图" src="${ctx}/api/posts/${item.id}/image?published=true">
      </c:if>
    </section>
  </c:forEach>
  <c:if test="${not mine}">
    <nav class="pager" aria-label="帖子分页">
      <c:if test="${listing.offset > 0}">
        <c:url var="previous" value="/community">
          <c:param name="q" value="${q}"/>
          <c:param name="category" value="${category}"/>
          <c:param name="offset" value="${listing.offset - 10}"/>
        </c:url>
        <a href="<c:out value='${previous}'/>">上一页</a>
      </c:if>
      <span>共 ${listing.total} 条</span>
      <c:if test="${listing.total > listing.offset + 10}">
        <c:url var="next" value="/community">
          <c:param name="q" value="${q}"/>
          <c:param name="category" value="${category}"/>
          <c:param name="offset" value="${listing.offset + 10}"/>
        </c:url>
        <a href="<c:out value='${next}'/>">下一页</a>
      </c:if>
    </nav>
  </c:if>
<%@ include file="../common/footer.jspf" %>
