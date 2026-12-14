<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="登录"/>
<c:set var="section" value="home"/>
<%@ include file="common/header.jspf" %>
  <div class="two-cols">
    <section class="card">
      <h2>登录</h2>
      <form class="form" method="post" action="${ctx}/login">
        <label>账号<input name="username" required placeholder="observer / expert / ranger / manager / admin"></label>
        <label>密码<input name="password" type="password" required placeholder="SenZhi2026!"></label>
        <button type="submit">登录</button>
        <p class="meta" style="margin-top:10px"><a href="${ctx}/forgot-password">忘记密码？（密保问题找回）</a></p>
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
        <label>密保问题（找回密码用）
          <select name="question">
            <option value="">不设置</option>
            <option value="你的小学校名是什么？">你的小学校名是什么？</option>
            <option value="你最喜欢的动物是什么？">你最喜欢的动物是什么？</option>
            <option value="你的家乡是哪座城市？">你的家乡是哪座城市？</option>
          </select>
        </label>
        <label>密保答案<input name="answer" maxlength="100" placeholder="设置了问题就填答案"></label>
        <p class="meta">新注册账号为“观察者”，专家身份需向管理员申请。</p>
        <button class="secondary" type="submit">注册并登录</button>
      </form>
    </section>
  </div>
<%@ include file="common/footer.jspf" %>
