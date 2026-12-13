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
      <svg viewBox="0 0 620 340" style="width:100%;max-width:680px;background:#fbfdfb;border-radius:4px">
        <c:forEach var="e" items="${edges}">
          <c:forEach var="n" items="${nodes}">
            <c:if test="${n.id == e.to}">
              <line x1="300" y1="170" x2="${n.x}" y2="${n.y}" stroke="#8fb3a2" stroke-width="2"/>
            </c:if>
          </c:forEach>
        </c:forEach>
        <c:forEach var="n" items="${nodes}">
          <g>
            <c:if test="${n.type != 'SPECIES'}">
              <a href="${ctx}/knowledge/entity?id=${n.id}">
                <circle cx="${n.x}" cy="${n.y}" r="24" fill="#e6f0ea" stroke="#305847" stroke-width="2"/>
                <text x="${n.x}" y="${n.y}" text-anchor="middle" dominant-baseline="middle" font-size="13"
                      fill="#202821">${n.name}</text>
              </a>
            </c:if>
            <c:if test="${n.type == 'SPECIES'}">
              <circle cx="${n.x}" cy="${n.y}" r="30" fill="#305847" stroke="#24402f" stroke-width="2"/>
              <text x="${n.x}" y="${n.y}" text-anchor="middle" dominant-baseline="middle" font-size="13"
                    fill="#fff">${n.name}</text>
            </c:if>
          </g>
        </c:forEach>
      </svg>
      <c:forEach var="e" items="${edges}">
        <p class="meta">${e.rel} —— ${e.note}</p>
      </c:forEach>
    </section>
  </c:if>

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
