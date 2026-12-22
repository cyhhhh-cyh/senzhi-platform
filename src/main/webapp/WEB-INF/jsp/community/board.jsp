<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="${mine ? '我的发布' : '生态社区'}"/>
<c:set var="communitySection" value="${mine ? 'mine' : 'posts'}"/>
<c:set var="isBoard" value="true"/>
<c:set var="showCover" value="${not mine and empty q and empty category and listing.offset == 0}"/>
<%@ include file="header.jspf" %>
  <div class="community-title">
    <c:choose>
      <c:when test="${showCover}"><h2>最新观察</h2></c:when>
      <c:when test="${mine}"><div><p class="eyebrow">MY JOURNAL</p><h1>我的发布</h1></div></c:when>
      <c:otherwise>
        <div><a class="back-link" href="${ctx}/community">‹ 全部动态</a>
          <h1>${not empty q ? '搜索结果' : (empty category ? '社区动态' : categories[category])} <span class="status">${listing.total} 篇</span></h1>
        </div>
      </c:otherwise>
    </c:choose>
    <c:if test="${not empty actor}">
      <a class="button primary-action" href="${ctx}/community/posts/new"><span aria-hidden="true">＋</span> 发布分享</a>
    </c:if>
  </div>
  <c:choose>
    <c:when test="${mine}">
      <c:if test="${not empty items}">
        <form class="actions batch" id="post-batch" method="post" action="${ctx}/community/posts/batch-delete"
              data-confirm="确认删除已勾选的帖子？删除后不再显示，历史评论保留。">
          <label><input type="checkbox" class="select-all"> 全选本页</label>
          <button class="danger" type="submit">批量删除</button>
        </form>
      </c:if>
    </c:when>
    <c:otherwise>
      <form class="browse" method="get" action="${ctx}/community" role="search">
        <div class="post-search">
          <ui:icon name="search"/>
          <input id="post-keyword" type="search" name="q" value="<c:out value='${q}'/>" maxlength="100"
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
    <section class="card entry field-entry">
      <c:if test="${mine}">
        <input type="checkbox" form="post-batch" name="ids" value="${item.id}" aria-labelledby="post-${item.id}">
      </c:if>
      <div class="entry-body">
        <div class="entry-meta">
          <span class="topic" data-topic="${item.category}"><c:out value="${categories[item.category]}"/></span>
          <c:if test="${not mine}"><span class="author"><c:out value="${item.author}"/></span></c:if>
          <span><c:out value="${item.created}"/></span>
        </div>
        <div class="entry-heading">
          <h2><a id="post-${item.id}" href="${ctx}/community/posts/${item.id}${mine ? '' : '?published=true'}"><c:out value="${empty item.title ? '无标题草稿' : item.title}"/></a></h2>
          <c:if test="${mine}"><span class="status" data-state="${item.state_code}"><c:out value="${postStates[item.state_code]}"/></span></c:if>
        </div>
        <c:if test="${not mine}"><p class="excerpt"><c:out value="${item.body}"/></p></c:if>
        <c:if test="${not mine}">
          <div class="reactions">
            <span><ui:icon name="comment"/><span class="sr-only">评论数</span>${item.comments}</span>
            <span><ui:icon name="like"/><span class="sr-only">点赞数</span>${item.likes}</span>
          </div>
        </c:if>
      </div>
      <c:if test="${not mine and item.has_image}">
        <div class="cover"><img loading="lazy" alt="帖子配图" src="${ctx}/api/posts/${item.id}/image?published=true"></div>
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
</div>
<%@ include file="../common/footer.jspf" %>
