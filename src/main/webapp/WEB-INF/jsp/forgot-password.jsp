<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="找回密码"/>
<c:set var="section" value="home"/>
<%@ include file="common/header.jspf" %>
  <h1>找回密码</h1>
  <section class="card">
    <p class="meta">回答注册时设置的密保问题，答对后可以设置新密码。没有设置过密保问题的账号请联系管理员重置。</p>
    <form class="form" method="post" action="${ctx}/forgot-password">
      <label>账号<input name="username" required maxlength="50"></label>
      <label>密保答案<input name="answer" required maxlength="100" placeholder="注册时填写的答案"></label>
      <label>新密码<input name="password" type="password" required minlength="8" maxlength="100"></label>
      <button type="submit">重置密码</button>
    </form>
    <p class="meta"><a href="${ctx}/login">返回登录</a></p>
  </section>
<%@ include file="common/footer.jspf" %>
