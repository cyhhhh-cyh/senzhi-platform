<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="物种档案管理"/>
<c:set var="section" value="admin"/>
<%@ include file="common/header.jspf" %>
  <h1>物种档案管理</h1>
  <p class="meta">逻辑删除：物种不再出现在图鉴与分类目录，已产生的识别候选与观察记录保留。</p>
  <form method="post" action="${ctx}/admin/species/batch-delete"
        onsubmit="return confirm('确认删除已勾选的物种档案？删除后不再出现在图鉴与分类目录，历史候选与观察保留。')">
    <p class="actions">
      <button class="danger" type="submit">批量删除</button>
      <label style="margin:0"><input type="checkbox" onclick="toggleAll(this)"> 全选本页</label>
    </p>
    <section class="card">
      <div class="table-wrap" role="region" aria-label="明细表格" tabindex="0">
        <table class="list">
          <tr><th></th><th>中文名</th><th>学名</th><th>类别</th><th>科</th><th></th></tr>
          <c:forEach var="s" items="${items}">
            <tr>
              <td><input type="checkbox" name="ids" value="${s.id}"></td>
              <td>${s.cn}</td>
              <td>${s.latin}</td>
              <td>${s.kind}</td>
              <td>${s.family}</td>
              <td><a href="${ctx}/species/${s.id}">查看档案</a></td>
            </tr>
          </c:forEach>
        </table>
      </div>
    </section>
  </form>
<%@ include file="common/footer.jspf" %>
