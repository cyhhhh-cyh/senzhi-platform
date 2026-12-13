<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="个人资料"/>
<c:set var="section" value=""/>
<%@ include file="common/header.jspf" %>
  <h1>个人资料</h1>
  <section class="card">
    <form class="form" method="post" action="${ctx}/profile">
      <label>显示姓名<input name="name" value="${actor.name}" maxlength="64"></label>
      <label>原密码<input name="oldPassword" type="password" placeholder="改密码才需要填写"></label>
      <label>新密码<input name="newPassword" type="password" placeholder="留空表示不改密码"></label>
      <button type="submit">保存</button>
    </form>
  </section>
  <section class="card">
    <h2>申请成为鉴定专家</h2>
    <form class="form" method="post" action="${ctx}/expert/apply">
      <label>专业方向<input name="direction" required maxlength="60" placeholder="例如：鸟类辨识"></label>
      <label>专业经历或证明材料说明<textarea name="intro" required maxlength="600"></textarea></label>
      <button class="secondary" type="submit">提交申请</button>
    </form>
  </section>
<%@ include file="common/footer.jspf" %>
