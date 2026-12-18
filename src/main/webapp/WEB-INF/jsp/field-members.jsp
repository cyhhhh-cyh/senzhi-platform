<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%--
  单位成员与管理者授权（任务书 7(1)）
  对应 URL：/field/members（FieldController.members / moveMember / setUnitManager）

  页面分两块：
    ① 管理员：单位一览 + 给单位授权 / 取消管理者（unit.manager_id）
    ② 单位成员：账号、姓名、角色、所属单位、状态 + 调整单位；
       带队人只能在本单位与公共账号池（public）之间调整成员，不能跨单位；
       管理员可把账号调整到任意未删除单位。管理员账号不参与调整。

  权限：仅 MANAGER / ADMIN 可访问（Controller 里 Accounts.require）。
  安全：所有来自数据库的文本用 <c:out> 转义；CSP 禁止内联脚本，提交交互用
  data-submit-on-change / data-site-confirm（site-actions.js 统一绑定）。
--%>
<c:set var="pageTitle" value="单位成员"/>
<c:set var="section" value="field"/>
<%@ include file="common/header.jspf" %>
  <link rel="stylesheet" href="${ctx}/field-area.css"/>
  <h1>单位成员</h1>
  <p class="actions">
    <a class="button secondary" href="${ctx}/field">返回任务列表</a>
    <a class="button secondary" href="${ctx}/field/area">作业区与分区</a>
    <a class="button secondary" href="${ctx}/field/report">统计与导出</a>
  </p>

  <c:if test="${isAdmin}">
    <%-- ==================== 管理员：单位与管理者授权 ==================== --%>
    <h2>单位与管理者授权</h2>
    <section class="card">
      <p class="meta">
        管理员维护单位并给每个单位授权一名管理者；管理者负责本单位的成员关系与作业任务。
        授权对象必须是该单位未停用的带队人或管理员账号，清空即取消授权。
      </p>
      <c:forEach var="u" items="${units}">
        <div class="row">
          <span>
            <strong><c:out value="${u.name}"/></strong>
            <small class="meta">
              单位代码 <c:out value="${u.org_code}"/> ·
              当前管理者 <c:out value="${empty u.manager_name ? '未指定' : u.manager_name}"/>
              <c:if test="${not empty u.intro}"> · <c:out value="${u.intro}"/></c:if>
            </small>
          </span>
          <form method="post" action="${ctx}/field/units/${u.org_code}/manager">
            <select name="managerId" aria-label="授权单位管理者">
              <option value="">未指定（取消授权）</option>
              <c:forEach var="m" items="${managers}">
                <c:if test="${m.org_code == u.org_code}">
                  <option value="${m.id}" ${u.manager_id == m.id ? 'selected' : ''}><c:out value="${m.display_name}"/></option>
                </c:if>
              </c:forEach>
            </select>
            <button type="submit">保存</button>
          </form>
        </div>
      </c:forEach>
      <c:if test="${empty units}"><p class="empty">还没有单位记录。</p></c:if>
    </section>
  </c:if>

  <%-- ==================== 单位成员列表 ==================== --%>
  <h2>单位成员</h2>
  <c:if test="${isAdmin}">
    <form class="form filters" method="get" action="${ctx}/field/members">
      <label>按单位筛选
        <select name="orgCode" data-submit-on-change>
          <option value="">全部单位</option>
          <c:forEach var="u" items="${units}">
            <option value="${u.org_code}" ${orgCode == u.org_code ? 'selected' : ''}><c:out value="${u.name}"/></option>
          </c:forEach>
        </select>
      </label>
      <a class="button secondary" href="${ctx}/field/members">清空筛选</a>
    </form>
  </c:if>
  <section class="card">
    <p class="meta">
      <c:choose>
        <c:when test="${isAdmin}">管理员可把成员调整到任意单位；管理员账号不参与调整。</c:when>
        <c:otherwise>带队人可在本单位与公共账号池之间调整成员；跨单位调整由管理员完成。</c:otherwise>
      </c:choose>
    </p>
    <c:forEach var="m" items="${members}">
      <div class="row">
        <span>
          <strong><c:out value="${m.display_name}"/></strong>
          <small class="meta">
            账号 <c:out value="${m.username}"/> · ${roleName[m.role_code]} ·
            所属单位 <c:out value="${m.unit_name}"/>（<c:out value="${m.org_code}"/>） ·
            加入 ${m.created}
          </small>
        </span>
        <span class="status ${m.disabled ? 'warn' : (m.org_code == 'public' ? 'warn' : 'ok')}">
          ${m.disabled ? '已停用' : (m.org_code == 'public' ? '公共账号池' : '在岗')}
        </span>
        <c:if test="${m.can_move}">
          <form method="post" action="${ctx}/field/members/${m.id}/org"
                data-site-confirm="确认调整该成员的所属单位？历史任务与证据保留。">
            <input type="hidden" name="backOrg" value="${orgCode}">
            <select name="orgCode" required aria-label="调整单位">
              <c:forEach var="u" items="${units}">
                <c:if test="${u.org_code != m.org_code}">
                  <option value="${u.org_code}"><c:out value="${u.name}"/></option>
                </c:if>
              </c:forEach>
            </select>
            <button class="secondary" type="submit">调整</button>
          </form>
        </c:if>
      </div>
    </c:forEach>
    <c:if test="${empty members}"><p class="empty">没有符合条件的成员。</p></c:if>
  </section>
<%@ include file="common/footer.jspf" %>
