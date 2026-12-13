<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="系统概览"/>
<c:set var="section" value="admin"/>
<%@ include file="common/header.jspf" %>
  <h1>管理员概览</h1>
  <p class="meta">统计时间：${data.statTime} ·
    <a href="${ctx}/admin/accounts">账号管理</a> ·
    <a href="${ctx}/admin/samples">样本管理</a> ·
    <a href="${ctx}/admin/species">物种档案</a> ·
    <a href="${ctx}/admin/db">数据库浏览</a> ·
    <a href="${ctx}/community/moderation">内容审核</a>
  </p>

  <section class="card">
    <h2>平台数据</h2>
    <p>物种档案 ${data.species} 种（动物 ${data.animals} · 植物 ${data.plants}），
      观察记录 ${data.records} 条（待复核 ${data.pending}），
      注册账号 ${data.accounts} 个，调查任务 ${data.tasks} 个。</p>
    <h3>观察状态分布</h3>
    <c:forEach var="s" items="${data.statuses}">
      <div class="cand">
        <span><strong>${s.state_code}</strong></span>
        <span style="flex:1"><div style="background:#8fb3a2;height:10px;border-radius:3px;width:${s.qty * 8}px"></div></span>
        <span class="status">${s.qty}</span>
      </div>
    </c:forEach>
    <h3>任务状态分布</h3>
    <c:forEach var="s" items="${data.taskStatuses}">
      <span class="status">${s.state_code}：${s.qty}</span>
    </c:forEach>
  </section>

  <div class="two-cols">
    <section class="card">
      <h2>近 7 天新增观察</h2>
      <table class="list">
        <tr><th>日期</th><th>数量</th></tr>
        <c:forEach var="t" items="${data.trend}">
          <tr><td>${t.ds}</td><td>${t.qty}</td></tr>
        </c:forEach>
        <c:if test="${empty data.trend}"><tr><td colspan="2">近 7 天暂无新增。</td></tr></c:if>
      </table>
    </section>
    <section class="card">
      <h2>作业区与任务</h2>
      <c:forEach var="a" items="${data.areas}">
        <div class="cand">
          <span><strong>${a.title}</strong><small class="meta">${a.area_name} · ${a.point_count} 点 · ${a.visit_count} 次采集</small></span>
          <span class="status">${a.state_code}</span>
        </div>
      </c:forEach>
    </section>
  </div>

  <section class="card">
    <h2>最近观察</h2>
    <table class="list">
      <tr><th>提交人</th><th>第一候选</th><th>状态</th><th>时间</th><th></th></tr>
      <c:forEach var="o" items="${data.recent}">
        <tr>
          <td>${o.owner_name}</td>
          <td>${o.first_name}</td>
          <td><span class="status ${o.state_code == 'PENDING' ? 'warn' : ''}">${o.state_code}</span></td>
          <td>${o.created}</td>
          <td><a href="${ctx}/observations/${o.id}">查看</a></td>
        </tr>
      </c:forEach>
    </table>
  </section>

  <section class="card">
    <h2>专家申请</h2>
    <c:forEach var="ap" items="${applies}">
      <div class="row">
        <span><strong>${ap.username}</strong><small class="meta">${ap.direction} · ${ap.intro} · ${ap.state_code}</small></span>
        <c:if test="${ap.state_code == 'PENDING'}">
          <form class="inline" method="post" action="${ctx}/admin/applies/${ap.id}/review">
            <input type="hidden" name="approve" value="true">
            <button type="submit">通过</button>
          </form>
          <form class="inline" method="post" action="${ctx}/admin/applies/${ap.id}/review">
            <input type="hidden" name="approve" value="false">
            <button class="secondary" type="submit">退回</button>
          </form>
        </c:if>
      </div>
    </c:forEach>
    <c:if test="${empty applies}"><p class="meta">没有专家申请。</p></c:if>
  </section>

  <section class="card">
    <h2>最近操作日志</h2>
    <table class="list">
      <tr><th>操作人</th><th>动作</th><th>时间</th></tr>
      <c:forEach var="l" items="${data.logs}">
        <tr><td>${l.who}</td><td>${l.action_name}</td><td>${l.created}</td></tr>
      </c:forEach>
    </table>
  </section>
<%@ include file="common/footer.jspf" %>
