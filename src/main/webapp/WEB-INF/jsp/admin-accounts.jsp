<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="账号管理"/>
<c:set var="section" value="admin"/>
<%@ include file="common/header.jspf" %>
  <h1>账号管理</h1>
  <script>
    // 全选本页：勾选表单里通过 form="acc-batch" 关联的行复选框
    function toggleBatch(cb) {
      var boxes = document.querySelectorAll('input[name="ids"][form="acc-batch"]');
      for (var i = 0; i < boxes.length; i++) { boxes[i].checked = cb.checked; }
    }
  </script>
  <form class="form" method="get" action="${ctx}/admin/accounts">
    <p class="actions">
      <label style="margin:0">关键词<input name="q" value="${q}" placeholder="搜索账号或姓名" style="width:260px"></label>
      <button type="submit">搜索</button>
    </p>
  </form>
  <form id="acc-batch" method="post" action="${ctx}/admin/accounts/batch-delete"
        onsubmit="return confirm('确认删除已勾选的账号？删除后账号无法登录，其历史记录保留。')">
    <p class="actions">
      <button class="danger" type="submit">批量删除</button>
      <label style="margin:0"><input type="checkbox" onclick="toggleBatch(this)"> 全选本页</label>
    </p>
  </form>
    <section class="card">
      <table class="list">
        <tr><th></th><th>账号</th><th>姓名</th><th>角色</th><th>单位</th><th>状态</th><th>操作</th></tr>
        <c:forEach var="a" items="${acc.items}">
          <tr>
            <td><input type="checkbox" name="ids" form="acc-batch" value="${a.id}"></td>
            <td>${a.username}</td>
            <td>${a.display_name}</td>
            <td>${roleName[a.role_code]}</td>
            <td>${a.org_code}</td>
            <td>
              <c:if test="${a.deleted}"><span class="status warn">已删除</span></c:if>
              <c:if test="${a.disabled}"><span class="status warn">已停用</span></c:if>
              <c:if test="${not a.deleted and not a.disabled}"><span class="status ok">正常</span></c:if>
            </td>
            <td>
              <c:if test="${not a.deleted}">
                <form class="inline" method="post" action="${ctx}/admin/accounts/${a.id}/role">
                  <select name="roleCode" onchange="this.form.submit()" title="角色授权">
                    <option value="OBSERVER" ${a.role_code == 'OBSERVER' ? 'selected' : ''}>观察者</option>
                    <option value="EXPERT" ${a.role_code == 'EXPERT' ? 'selected' : ''}>鉴定专家</option>
                    <option value="RANGER" ${a.role_code == 'RANGER' ? 'selected' : ''}>调查队员</option>
                    <option value="MANAGER" ${a.role_code == 'MANAGER' ? 'selected' : ''}>带队人</option>
                    <option value="ADMIN" ${a.role_code == 'ADMIN' ? 'selected' : ''}>管理员</option>
                  </select>
                </form>
                <form class="inline" method="post" action="${ctx}/admin/accounts/${a.id}/toggle">
                  <input type="hidden" name="disable" value="${not a.disabled}">
                  <button class="logout" type="submit">${a.disabled ? '恢复' : '停用'}</button>
                </form>
                <form class="inline" method="post" action="${ctx}/admin/accounts/${a.id}/reset"
                      onsubmit="var p=prompt('新密码：');if(!p)return false;this.querySelector('input[name=password]').value=p">
                  <input type="hidden" name="password" value="">
                  <button class="logout" type="submit">重置密码</button>
                </form>
              </c:if>
            </td>
          </tr>
        </c:forEach>
      </table>
    </section>
  <p class="pager">
    <c:if test="${offset > 0}"><a href="${ctx}/admin/accounts?q=${q}&offset=${offset - 20}">上一页</a></c:if>
    <c:if test="${acc.total > offset + 20}"><a href="${ctx}/admin/accounts?q=${q}&offset=${offset + 20}">下一页</a></c:if>
  </p>
<%@ include file="common/footer.jspf" %>
