<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="发布走查任务"/>
<c:set var="section" value="field"/>
<%@ include file="common/header.jspf" %>
  <h1>发布走查任务</h1>
  <section class="card">
    <form class="form" method="post" action="${ctx}/field/tasks">
      <label>任务名称<input name="title" required maxlength="120" placeholder="校园花坛观察"></label>
      <label>区域名称<input name="area" required maxlength="100" placeholder="教学楼东侧"></label>
      <label>执行方式
        <select name="taskMode">
          <option value="GROUND">地面走查</option>
          <option value="DRONE">无人机巡查（加分项）</option>
        </select>
      </label>
      <label>任务说明<textarea name="note" maxlength="400" placeholder="每个点拍一张，记录环境和特征。"></textarea></label>
      <label>计划点（每行一个：名称,纬度,经度,到达半径米）<textarea name="points" required rows="3">林缘入口,40.00140,116.33840,80
水岸步道,40.00210,116.33930,80</textarea></label>
      <p class="meta">发布后自动分派给本单位队员，本次点位固定。</p>
      <button type="submit">发布并分派</button>
    </form>
  </section>
<%@ include file="common/footer.jspf" %>
