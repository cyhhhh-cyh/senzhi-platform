<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="登录"/>
<c:set var="section" value="home"/>
<%@ include file="common/header.jspf" %>
  <div class="two-cols">
    <section class="card">
      <h2>登录</h2>
      <form class="form" method="post" action="${ctx}/login">
        <label>账号<input name="username" required placeholder="observer / expert / manager / admin"></label>
        <label>密码<input name="password" type="password" required placeholder="SenZhi2026!"></label>
        <button type="submit">登录</button>
      </form>
      <h3>演示账号（点一下直接登录）</h3>
      <p class="actions">
        <c:forEach var="demo" items="${demoAccounts}">
          <form class="inline" method="post" action="${ctx}/login">
            <input type="hidden" name="username" value="${demo.username}">
            <input type="hidden" name="password" value="SenZhi2026!">
            <button class="secondary" type="submit">${demo.label}</button>
          </form>
        </c:forEach>
      </p>
      <p class="meta">演示账号密码统一为 SenZhi2026!，各角色权限不同，可切换体验。</p>
    </section>
    <section class="card">
      <h2>注册新账号</h2>
      <form class="form" method="post" action="${ctx}/register">
        <label>账号<input name="username" required maxlength="50"></label>
        <label>姓名<input name="displayName" required maxlength="80"></label>
        <label>密码<input name="password" type="password" required minlength="6"></label>
        <p class="meta">新注册账号为“观察者”，专家身份需向管理员申请。</p>
        <button class="secondary" type="submit">注册并登录</button>
      </form>
    </section>
  </div>
<%@ include file="common/footer.jspf" %>
