<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="知识关系图谱"/>
<c:set var="section" value="qa"/>
<%@ include file="common/header.jspf" %>
  <h1>知识关系图谱</h1>
  <p class="meta">关系库里的“实体表 + 关系表”存三元组；选择一个物种，看它与生境、食物、观察地点的关系。</p>
  <form class="form" method="get" action="${ctx}/knowledge">
    <p class="actions">
      <label style="margin:0">物种
        <select name="speciesId" style="width:260px">
          <option value="">选择物种</option>
          <c:forEach var="s" items="${speciesList}">
            <option value="${s.id}" ${s.id == speciesId ? 'selected' : ''}>${s.cn}</option>
          </c:forEach>
        </select>
      </label>
      <button type="submit">查看关系图</button>
    </p>
  </form>

  <c:if test="${not empty nodes}">
    <section class="card">
      <h2>关系图</h2>
      <div id="kgraph" class="kgraph-box" data-species-id="<c:out value='${speciesId}'/>" data-ctx="${ctx}"></div>
      <p class="meta">可拖拽节点调整布局、滚轮缩放；点击实体节点可查看与它关联的物种。鼠标悬停边可看关系说明。</p>
      <c:forEach var="e" items="${edges}">
        <p class="meta">${e.rel} —— ${e.note}</p>
      </c:forEach>
    </section>
  </c:if>
  <script defer src="${ctx}/echarts.min.js"></script>
  <script defer src="${ctx}/knowledge-graph.js"></script>

  <c:if test="${not empty related}">
    <section class="card">
      <h2>与这个实体关联的物种</h2>
      <div class="grid">
        <c:forEach var="s" items="${related}">
          <a class="species-card" href="${ctx}/species/${s.id}">
            <img src="${s.photo}" alt="${s.cn}">
            <div class="cap"><strong>${s.cn}</strong><small>${s.rel_type} · ${s.note}</small></div>
          </a>
        </c:forEach>
      </div>
    </section>
  </c:if>
<%@ include file="common/footer.jspf" %>
