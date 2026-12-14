<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="发布走查任务"/>
<c:set var="section" value="field"/>
<%@ include file="common/header.jspf" %>
  <h1>发布走查任务</h1>
  <section class="card">
    <form class="form" method="post" action="${ctx}/field/tasks">
      <label>任务名称<input name="title" required maxlength="120" placeholder="校园花坛观察"></label>
      <label>作业区（任务必须关联作业区）
        <select name="areaId" required>
          <option value="">选择作业区</option>
          <c:forEach var="a" items="${areas}">
            <option value="${a.id}">${a.name}</option>
          </c:forEach>
        </select>
      </label>
      <label>执行范围（分区可选，不选 = 整个作业区）
        <select name="subAreaId">
          <option value="">整个作业区</option>
          <c:forEach var="s" items="${subs}">
            <option value="${s.id}">${s.area_name} / ${s.name}</option>
          </c:forEach>
        </select>
      </label>
      <label>调查项目
        <select name="projectId">
          <option value="">不关联项目</option>
          <c:forEach var="p" items="${projects}">
            <option value="${p.id}">${p.name}</option>
          </c:forEach>
        </select>
      </label>
      <label>执行方式
        <select name="taskMode">
          <option value="GROUND">地面走查</option>
          <option value="DRONE">无人机巡查（加分项）</option>
        </select>
      </label>
      <label>目标物种（空 = 待鉴定）
        <select name="targetSpecies">
          <option value="">待鉴定</option>
          <c:forEach var="sp" items="${speciesList}">
            <option value="${sp.id}">${sp.cn}</option>
          </c:forEach>
        </select>
      </label>
      <label>优先级
        <select name="priority">
          <option value="高">高</option>
          <option value="中" selected>中</option>
          <option value="低">低</option>
        </select>
      </label>
      <label>起止时间（选填，格式 yyyy-MM-dd）
        <input name="startDate" type="date">
        <input name="endDate" type="date">
      </label>
      <label>任务说明<textarea name="note" maxlength="400" placeholder="每个点拍一张，记录环境和特征。"></textarea></label>
      <label>计划点（每行一个：名称,纬度,经度,到达半径米，必须在作业区边界内）<textarea name="points" required rows="3">林缘入口,40.00140,116.33840,80
水岸步道,40.00210,116.33930,80</textarea></label>
      <p class="meta">每个点默认“必到、至少 1 张照片”；如需调整，在行尾追加两个数：是否必到（是/否）、最少照片数，
        例如：备用观测点,40.00180,116.33880,80,否,0。发布后自动分派给本单位队员。默认示例点位在“林地样区”作业区内。</p>
      <button type="submit">发布并分派</button>
    </form>
  </section>
<%@ include file="common/footer.jspf" %>
