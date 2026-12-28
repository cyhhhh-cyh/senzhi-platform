<%--账号管理--%>
<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="账号管理"/>
<c:set var="section" value="admin"/>
<%@ include file="common/header.jspf" %>
  <h1>账号管理</h1>
  <p class="meta">管理平台账号与权限：可按关键词、角色、状态、单位筛选；支持权限管理（增加/收回角色权限）、专家申请审核、重置密码、停用/恢复、逻辑删除。
    <a href="${ctx}/admin">返回系统概览</a></p>

  <dl class="metrics">
    <div><dt>全部账号</dt><dd>${acc.stats.all}</dd><span class="meta">含已删除账号</span></div>
    <div><dt>正常</dt><dd>${acc.stats.active}</dd><span class="meta">可正常登录</span></div>
    <div><dt>已停用</dt><dd>${acc.stats.disabled}</dd><span class="meta">禁止登录</span></div>
    <div><dt>已删除</dt><dd>${acc.stats.deleted}</dd><span class="meta">逻辑删除</span></div>
    <div><dt>待审核专家申请</dt><dd>${acc.stats.pendingApply}</dd><span class="meta"><a href="#pending-applies">查看申请列表</a></span></div>
  </dl>

  <section class="card">
    <p class="meta" style="margin:0">角色分布（未删除账号，点击角色可筛选）</p>
    <p class="role-list">
      <c:forEach var="rc" items="${acc.stats.roles}">
        <c:url var="roleUrl" value="/admin/accounts">
          <c:param name="role" value="${rc.role_code}"/>
        </c:url>
        <a class="status role-${rc.role_code}" href="${roleUrl}">
          ${roleName[rc.role_code]} ${rc.qty}
        </a>
      </c:forEach>
      <c:if test="${empty acc.stats.roles}"><span class="meta">暂无账号</span></c:if>
    </p>
  </section>

  <c:set var="pendingApplyCount" value="0"/>
  <c:forEach var="ap" items="${applies}">
    <c:if test="${ap.state_code == 'PENDING'}">
      <c:set var="pendingApplyCount" value="${pendingApplyCount + 1}"/>
    </c:if>
  </c:forEach>
  <section class="card" id="pending-applies">
    <h2>待审核专家申请（${pendingApplyCount}）</h2>
    <c:choose>
      <c:when test="${pendingApplyCount == 0}">
        <p class="empty">暂无待审核的专家申请。普通用户可在“个人中心”提交专家申请，管理员在此通过后自动获得鉴定专家权限。</p>
      </c:when>
      <c:otherwise>
        <div class="table-wrap">
          <table class="list accounts-table">
            <thead><tr><th>申请人</th><th>专业方向</th><th>申请说明</th><th>申请时间</th><th>审核（授予/拒绝权限）</th></tr></thead>
            <tbody>
              <c:forEach var="ap" items="${applies}">
                <c:if test="${ap.state_code == 'PENDING'}">
                  <tr>
                    <td><strong><c:out value="${ap.display_name}"/></strong><span class="meta" style="display:block">@<c:out value="${ap.user_id}"/></span></td>
                    <td><c:out value="${ap.direction}"/></td>
                    <td><c:out value="${ap.intro}"/></td>
                    <td>${ap.created}</td>
                    <td>
                      <div class="row-actions">
                        <form class="inline" method="post" action="${ctx}/admin/applies/${ap.id}/review"
                              data-site-confirm="确认通过该申请并授予“鉴定专家”权限？">
                          <input type="hidden" name="approve" value="true">
                          <input type="hidden" name="from" value="accounts">
                          <button class="secondary" type="submit">通过并授予专家权限</button>
                        </form>
                        <form class="inline" method="post" action="${ctx}/admin/applies/${ap.id}/review"
                              data-prompt-field="note" data-prompt-message="请输入退回原因（可留空）：">
                          <input type="hidden" name="approve" value="false">
                          <input type="hidden" name="from" value="accounts">
                          <input type="hidden" name="note" value="">
                          <button class="danger" type="submit">退回申请</button>
                        </form>
                      </div>
                    </td>
                  </tr>
                </c:if>
              </c:forEach>
            </tbody>
          </table>
        </div>
      </c:otherwise>
    </c:choose>
  </section>

  <form class="form card filter-panel" method="get" action="${ctx}/admin/accounts">
    <p class="actions">
      <label style="margin:0">关键词
        <input name="q" value="<c:out value='${q}'/>" placeholder="搜索账号或姓名" style="width:200px">
      </label>
      <label style="margin:0">角色
        <select name="role">
          <option value="">全部</option>
          <option value="OBSERVER" ${role == 'OBSERVER' ? 'selected' : ''}>观察者</option>
          <option value="EXPERT" ${role == 'EXPERT' ? 'selected' : ''}>鉴定专家</option>
          <option value="RANGER" ${role == 'RANGER' ? 'selected' : ''}>调查队员</option>
          <option value="MANAGER" ${role == 'MANAGER' ? 'selected' : ''}>带队人</option>
          <option value="ADMIN" ${role == 'ADMIN' ? 'selected' : ''}>管理员</option>
        </select>
      </label>
      <label style="margin:0">状态
        <select name="status">
          <option value="">全部</option>
          <option value="active" ${status == 'active' ? 'selected' : ''}>正常</option>
          <option value="disabled" ${status == 'disabled' ? 'selected' : ''}>已停用</option>
          <option value="deleted" ${status == 'deleted' ? 'selected' : ''}>已删除</option>
        </select>
      </label>
      <label style="margin:0">单位
        <select name="org">
          <option value="">全部</option>
          <c:forEach var="o" items="${acc.orgs}">
            <option value="${o.org_code}" ${org == o.org_code ? 'selected' : ''}><c:out value="${o.org_name}"/></option>
          </c:forEach>
        </select>
      </label>
      <button type="submit">筛选</button>
      <c:if test="${not empty q or not empty role or not empty status or not empty org}">
        <a href="${ctx}/admin/accounts">重置</a>
      </c:if>
    </p>
  </form>

  <form id="acc-batch" method="post" action="${ctx}/admin/accounts/batch-delete" data-batch-form
        data-site-confirm="确认删除已勾选的账号？删除后账号无法登录，其历史记录保留。">
    <div class="table-toolbar">
      <div class="actions" style="margin:0">
        <button class="danger" type="submit" disabled>批量删除</button>
        <label style="margin:0"><input type="checkbox" data-select-page> 全选本页</label>
        <span class="meta" data-selected-count>已选 0 项</span>
      </div>
      <span class="meta">共 <strong>${acc.total}</strong> 条 · 第 ${acc.page} / ${acc.pages} 页</span>
    </div>
  </form>

  <section class="card">
    <c:choose>
      <c:when test="${empty acc.items}">
        <p class="empty">没有符合条件的账号，请调整筛选条件或 <a href="${ctx}/admin/accounts">重置筛选</a>。</p>
      </c:when>
      <c:otherwise>
        <div class="table-wrap" role="region" aria-label="账号明细" tabindex="0">
          <table class="list accounts-table">
            <thead>
              <tr><th></th><th>用户</th><th>角色</th><th>单位</th><th>状态</th><th>注册时间</th><th>操作</th></tr>
            </thead>
            <tbody>
            <c:forEach var="a" items="${acc.items}">
              <tr>
                <td><input type="checkbox" name="ids" form="acc-batch" value="${a.id}" aria-label="选择账号 ${a.username}"></td>
                <td>
                  <div class="user-cell">
                    <span class="avatar-badge" aria-hidden="true"><c:out value="${a.initial}"/></span>
                    <span>
                      <strong><c:out value="${a.display_name}"/></strong>
                      <span class="meta" style="display:block;margin:0">@<c:out value="${a.username}"/></span>
                    </span>
                  </div>
                </td>
                <td><span class="status role-${a.role_code}">${roleName[a.role_code]}</span></td>
                <td><c:out value="${a.org_name}"/></td>
                <td>
                  <c:choose>
                    <c:when test="${a.deleted}"><span class="status muted">已删除</span></c:when>
                    <c:when test="${a.disabled}"><span class="status warn">已停用</span></c:when>
                    <c:otherwise><span class="status ok">正常</span></c:otherwise>
                  </c:choose>
                </td>
                <td>${a.created}</td>
                <td>
                  <c:choose>
                    <c:when test="${a.deleted}"><span class="meta">已删除，无可用操作</span></c:when>
                    <c:otherwise>
                      <div class="row-actions">
                        <button type="button" class="secondary"
                                data-edit-account="${ctx}/admin/accounts/${a.id}/update"
                                data-username="<c:out value='${a.username}'/>"
                                data-name="<c:out value='${a.display_name}'/>"
                                data-org="${a.org_code}">编辑资料</button>
                        <button type="button" class="secondary"
                                data-manage-role="${ctx}/admin/accounts/${a.id}/role"
                                data-account="<c:out value='${a.username}'/>"
                                data-name="<c:out value='${a.display_name}'/>"
                                data-role="${a.role_code}" data-role-name="${roleName[a.role_code]}"
                                ${a.id == actor.id ? 'disabled title="不能调整自己的权限"' : ''}>权限管理</button>
                        <button type="button" class="secondary" data-reset-password="${ctx}/admin/accounts/${a.id}/reset"
                                data-account="<c:out value='${a.username}'/>">重置密码</button>
                        <form class="inline" method="post" action="${ctx}/admin/accounts/${a.id}/toggle"
                              data-site-confirm="${a.disabled ? '确认恢复该账号的登录权限？' : '确认停用该账号？停用后该账号无法登录。'}">
                          <input type="hidden" name="disable" value="${not a.disabled}">
                          <button class="secondary" type="submit"
                                  ${a.id == actor.id ? 'disabled title="不能停用自己的账号"' : ''}>${a.disabled ? '恢复' : '停用'}</button>
                        </form>
                        <form class="inline" method="post" action="${ctx}/admin/accounts/batch-delete"
                              data-site-confirm="确认删除该账号？删除后账号无法登录，其历史记录保留。">
                          <input type="hidden" name="ids" value="${a.id}">
                          <button class="danger" type="submit"
                                  ${a.id == actor.id ? 'disabled title="不能删除自己的账号"' : ''}>删除</button>
                        </form>
                      </div>
                    </c:otherwise>
                  </c:choose>
                </td>
              </tr>
            </c:forEach>
            </tbody>
          </table>
        </div>
      </c:otherwise>
    </c:choose>
  </section>

  <div class="pager">
    <span class="meta">共 ${acc.total} 条 · 第 ${acc.page} / ${acc.pages} 页 · 每页 20 条</span>
    <c:if test="${acc.page > 1}">
      <c:url var="prevUrl" value="/admin/accounts">
        <c:param name="q" value="${q}"/>
        <c:param name="role" value="${role}"/>
        <c:param name="status" value="${status}"/>
        <c:param name="org" value="${org}"/>
        <c:param name="offset" value="${acc.offset - 20}"/>
      </c:url>
      <a href="${prevUrl}">上一页</a>
    </c:if>
    <c:if test="${acc.page < acc.pages}">
      <c:url var="nextUrl" value="/admin/accounts">
        <c:param name="q" value="${q}"/>
        <c:param name="role" value="${role}"/>
        <c:param name="status" value="${status}"/>
        <c:param name="org" value="${org}"/>
        <c:param name="offset" value="${acc.offset + 20}"/>
      </c:url>
      <a href="${nextUrl}">下一页</a>
    </c:if>
  </div>

  <details class="card">
    <summary><strong>角色与权限对照（点击展开）</strong></summary>
    <div class="table-wrap" style="margin-top:10px">
      <table class="list">
        <thead><tr><th>角色</th><th>权限范围（增加/删除权限即调整角色）</th></tr></thead>
        <tbody>
          <tr><td><span class="status role-OBSERVER">观察者</span></td><td>识别与提问：识图/知音、提交观察记录、收藏物种、社区发帖评论、向专家提问、申请成为专家</td></tr>
          <tr><td><span class="status role-EXPERT">鉴定专家</span></td><td>专家复核：处理分派给自己的观察复核、专家问答、提交物种资料修改建议</td></tr>
          <tr><td><span class="status role-RANGER">调查队员</span></td><td>现场作业：接收并开始本单位任务、现场定位采集、提交验收、拒收任务</td></tr>
          <tr><td><span class="status role-MANAGER">带队人</span></td><td>单位管理：管理本单位项目、作业区/分区、发布与分派任务、验收与统计导出</td></tr>
          <tr><td><span class="status role-ADMIN">管理员</span></td><td>系统管理：账号与权限授权、专家申请审核、内容审核、单位/物种/样本管理、操作日志、数据库浏览、系统概览</td></tr>
          <tr><td><span class="status muted">游客</span></td><td>未登录：仅浏览公开图鉴、科普内容与社区内容，不能提交或修改数据</td></tr>
        </tbody>
      </table>
    </div>
  </details>

  <dialog id="resetPwdDialog" class="modal" aria-labelledby="resetPwdTitle">
    <form method="post" id="resetPwdForm">
      <h3 id="resetPwdTitle">重置密码</h3>
      <p class="meta">账号：<strong id="resetPwdUser"></strong></p>
      <label>新密码（8–100 位）
        <input type="password" name="password" minlength="8" maxlength="100" required autocomplete="new-password">
      </label>
      <p class="actions">
        <button type="submit">确认重置</button>
        <button type="button" class="secondary" data-close-dialog>取消</button>
      </p>
    </form>
  </dialog>

  <dialog id="editAccountDialog" class="modal" aria-labelledby="editAccountTitle">
    <form method="post" id="editAccountForm">
      <h3 id="editAccountTitle">编辑账号资料</h3>
      <label>账号（登录名）
        <input name="username" required minlength="3" maxlength="32" pattern="[A-Za-z0-9_]{3,32}" autocomplete="off">
      </label>
      <label>姓名
        <input name="displayName" required maxlength="80">
      </label>
      <label>所属单位
        <select name="orgCode" required>
          <c:forEach var="o" items="${acc.orgs}">
            <option value="${o.org_code}"><c:out value="${o.org_name}"/></option>
          </c:forEach>
        </select>
      </label>
      <p class="meta">修改登录名后需用新账号名登录；角色权限请使用“权限管理”调整。</p>
      <p class="actions">
        <button type="submit">保存修改</button>
        <button type="button" class="secondary" data-close-edit-dialog>取消</button>
      </p>
    </form>
  </dialog>

  <dialog id="roleDialog" class="modal wide" aria-labelledby="roleDialogTitle">
    <form method="post" id="roleForm">
      <h3 id="roleDialogTitle">权限管理（角色授权）</h3>
      <p class="meta">账号：<strong id="roleUser"></strong> · 当前角色：<span id="roleCurrent"></span></p>
      <div class="role-options">
        <label class="role-option">
          <input type="radio" name="roleCode" value="OBSERVER" required>
          <span><strong>观察者</strong><small>基础权限：识图/知音、提交观察、收藏、社区发帖评论、向专家提问、申请专家</small></span>
        </label>
        <label class="role-option">
          <input type="radio" name="roleCode" value="EXPERT">
          <span><strong>鉴定专家</strong><small>增加专家复核、专家问答、物种资料修改建议权限（也可通过上方专家申请审核自动授予）</small></span>
        </label>
        <label class="role-option">
          <input type="radio" name="roleCode" value="RANGER">
          <span><strong>调查队员</strong><small>增加接收任务、现场定位采集、提交验收、拒收任务权限</small></span>
        </label>
        <label class="role-option">
          <input type="radio" name="roleCode" value="MANAGER">
          <span><strong>带队人</strong><small>增加本单位项目/作业区/分区管理、任务发布分派、验收与统计导出权限</small></span>
        </label>
        <label class="role-option">
          <input type="radio" name="roleCode" value="ADMIN">
          <span><strong>管理员</strong><small>增加全部系统管理权限：账号与权限授权、专家/内容审核、单位/物种/样本管理、日志、数据库浏览、系统概览</small></span>
        </label>
      </div>
      <p class="meta">保存即生效：升级角色 = 增加权限；改回“观察者” = 收回额外权限。不能修改自己的权限，不能降级最后一个有效管理员；本次授权会由 AOP 写入操作日志。</p>
      <p class="actions">
        <button type="submit">保存授权</button>
        <button type="button" class="secondary" data-close-role-dialog>取消</button>
      </p>
    </form>
  </dialog>
<%@ include file="common/footer.jspf" %>
