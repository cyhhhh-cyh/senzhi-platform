<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%--
  统计与导出（任务书 7(8)：多维度统计、按筛选条件导出、验收归档结果）
  对应 URL：/field/report，由 FieldController.report() 调用 FieldApi.report() 后渲染。

  页面组成：
    ① 筛选条件：作业区、分区、执行方式、执行人、目标物种、开始日期区间 from/to（与列表同口径）
    ② 汇总卡片：任务数、已完成、待验收、进行中、待开始、需补正、已取消、验收通过次数、
       点位数、采集数、照片数、音频数、无人机任务、架次、架次影像、任务样本
    ③ 六维统计表：按作业区 / 分区 / 执行方式 / 月份 / 执行人 / 目标物种
    ④ 六类导出：任务、点位、定位、样本（照片与音频）、验收结果、无人机架次与任务样本 —— 均受当前筛选与权限约束
    ⑤ 批次任务结果：当前筛选下任务的状态与完成情况

  说明：
    · 统计与导出口径一致（同一个 reportWhere 拼 where，同一份参数），页面看到的数字与导出一致。
    · 导出由 FieldApi.exportReport 生成 CSV，带 UTF-8 BOM 与公式注入防护。
    · CSP 禁止内联脚本，本页只有链接与表单，无 JS；所有用户文本用 <c:out> 转义。
--%>
<c:set var="pageTitle" value="统计与导出"/>
<c:set var="section" value="field"/>
<%@ include file="common/header.jspf" %>
  <link rel="stylesheet" href="${ctx}/field-area.css"/>
  <h1>统计与导出</h1>
  <p class="actions">
    <a class="button secondary" href="${ctx}/field">返回任务列表</a>
    <c:if test="${actor.role != 'RANGER'}"><a class="button secondary" href="${ctx}/field/area">作业区与分区</a></c:if>
  </p>

  <%-- 筛选表单：get 提交到 /field/report，保留当前筛选值 --%>
  <form class="form filters" method="get" action="${ctx}/field/report">
    <label>作业区
      <select name="areaId">
        <option value="">全部作业区</option>
        <c:forEach var="a" items="${report.areas}">
          <option value="${a.id}" ${report.filters.areaId == a.id ? 'selected' : ''}><c:out value="${a.name}"/></option>
        </c:forEach>
      </select>
    </label>
    <label>分区
      <select name="subAreaId">
        <option value="">全部分区</option>
        <c:forEach var="s" items="${report.subs}">
          <option value="${s.id}" ${report.filters.subAreaId == s.id ? 'selected' : ''}><c:out value="${s.name}"/></option>
        </c:forEach>
      </select>
    </label>
    <label>执行方式
      <select name="mode">
        <option value="">全部方式</option>
        <option value="GROUND" ${report.filters.mode == 'GROUND' ? 'selected' : ''}>地面走查</option>
        <option value="DRONE" ${report.filters.mode == 'DRONE' ? 'selected' : ''}>无人机巡查</option>
      </select>
    </label>
    <label>执行人
      <select name="workerId">
        <option value="">全部执行人</option>
        <c:forEach var="w" items="${report.workers}">
          <option value="${w.id}" ${report.filters.workerId == w.id ? 'selected' : ''}><c:out value="${w.display_name}"/></option>
        </c:forEach>
      </select>
    </label>
    <label>目标物种
      <select name="species">
        <option value="">全部物种</option>
        <c:forEach var="sp" items="${report.speciesList}">
          <option value="${sp.id}" ${report.filters.species == sp.id ? 'selected' : ''}><c:out value="${sp.cn}"/></option>
        </c:forEach>
      </select>
    </label>
    <label>开始日期从
      <input name="from" type="date" value="<c:out value='${report.filters.from}'/>">
    </label>
    <label>到
      <input name="to" type="date" value="<c:out value='${report.filters.to}'/>">
    </label>
    <button type="submit">统计</button>
    <a class="button secondary" href="${ctx}/field/report">清空筛选</a>
  </form>

  <%-- 数据范围说明（任务书 7(8)：统计和导出受单位、区域、任务权限约束，超级管理员可查询全域） --%>
  <p class="meta">
    当前数据范围：
    <c:choose>
      <c:when test="${actor.role == 'ADMIN'}">全域（超级管理员）</c:when>
      <c:when test="${actor.role == 'MANAGER'}">本单位（<c:out value="${actor.org}"/>）全部任务</c:when>
      <c:otherwise>仅本人任务（队员只能统计与导出分派给自己且已接收执行的任务）</c:otherwise>
    </c:choose>
    ；统计与导出用同一套筛选条件与权限条件，数字与 CSV 一致；超级管理员可查询全域。
  </p>

  <%-- 当前筛选摘要（导出链接与筛选参数一致） --%>
  <c:set var="q" value="areaId=${report.filters.areaId}&subAreaId=${report.filters.subAreaId}&mode=${report.filters.mode}&workerId=${report.filters.workerId}&species=${report.filters.species}&from=${report.filters.from}&to=${report.filters.to}"/>
  <p class="actions">
    <a class="button" href="${ctx}/api/field/export?type=tasks&${q}">导出任务 CSV</a>
    <a class="button" href="${ctx}/api/field/export?type=points&${q}">导出点位 CSV</a>
    <a class="button" href="${ctx}/api/field/export?type=locations&${q}">导出定位 CSV</a>
    <a class="button" href="${ctx}/api/field/export?type=samples&${q}">导出样本/媒体 CSV</a>
    <a class="button" href="${ctx}/api/field/export?type=acceptances&${q}">导出验收结果 CSV</a>
    <a class="button" href="${ctx}/api/field/export?type=flights&${q}">导出无人机架次与任务样本 CSV</a>
  </p>

  <%-- 汇总卡片 --%>
  <div class="stat-grid">
    <div class="stat"><span class="stat-num">${report.summary.tasks}</span><span class="meta">任务总数</span></div>
    <div class="stat"><span class="stat-num">${report.summary.done_tasks}</span><span class="meta">已完成</span></div>
    <div class="stat"><span class="stat-num">${report.summary.submitted_tasks}</span><span class="meta">待验收</span></div>
    <div class="stat"><span class="stat-num">${report.summary.active_tasks}</span><span class="meta">进行中</span></div>
    <div class="stat"><span class="stat-num">${report.summary.pending_start_tasks}</span><span class="meta">待开始</span></div>
    <div class="stat"><span class="stat-num">${report.summary.returned_tasks}</span><span class="meta">需补正</span></div>
    <div class="stat"><span class="stat-num">${report.summary.cancelled_tasks}</span><span class="meta">已取消</span></div>
    <div class="stat"><span class="stat-num">${report.summary.accepted_tasks}</span><span class="meta">验收通过（次）</span></div>
    <div class="stat"><span class="stat-num">${report.summary.points_total}</span><span class="meta">计划点</span></div>
    <div class="stat"><span class="stat-num">${report.summary.visits_total}</span><span class="meta">采集记录</span></div>
    <div class="stat"><span class="stat-num">${report.summary.photos_total}</span><span class="meta">照片</span></div>
    <div class="stat"><span class="stat-num">${report.summary.audios_total}</span><span class="meta">音频</span></div>
    <div class="stat"><span class="stat-num">${report.summary.drone_tasks}</span><span class="meta">无人机任务</span></div>
    <div class="stat"><span class="stat-num">${report.summary.flights_total}</span><span class="meta">无人机架次</span></div>
    <div class="stat"><span class="stat-num">${report.summary.flight_images}</span><span class="meta">架次影像</span></div>
    <div class="stat"><span class="stat-num">${report.summary.drone_samples}</span><span class="meta">任务样本</span></div>
  </div>

  <%-- 六维统计表：两两并排，避免每个维度独占一整行把页面拉得很长；空维度显示「无数据」 --%>
  <div class="dim-grid">
    <c:forEach var="dim" items="${reportDims}">
      <section class="card">
        <h3>${dim.title}</h3>
        <table class="grid">
          <thead>
            <tr><th>${dim.col}</th><th>任务数</th><th>计划点</th><th>采集数</th><th>已完成</th></tr>
          </thead>
          <tbody>
            <c:forEach var="row" items="${report[dim.key]}">
              <tr>
                <td><c:out value="${row.k}"/></td>
                <td>${row.tasks}</td>
                <td>${row.points}</td>
                <td>${row.visits}</td>
                <td>${row.done}</td>
              </tr>
            </c:forEach>
            <c:if test="${empty report[dim.key]}">
              <tr><td colspan="5" class="empty">当前筛选下无数据。</td></tr>
            </c:if>
          </tbody>
        </table>
      </section>
    </c:forEach>
  </div>

  <%-- 批次任务结果：逐条任务的状态、点位完成度与验收次数 --%>
  <h2>批次任务结果</h2>
  <section class="card">
    <div class="table-scroll">
    <table class="grid">
      <thead>
        <tr><th>编号</th><th>任务</th><th>作业区</th><th>执行人</th><th>状态</th><th>点位数</th><th>已采</th><th>已通过</th><th>验收次数</th></tr>
      </thead>
      <tbody>
        <c:forEach var="r" items="${report.batches}">
          <tr>
            <td><c:out value="${r.task_no}"/></td>
            <td><a href="${ctx}/field/tasks/${r.id}"><c:out value="${r.title}"/></a></td>
            <td><c:out value="${r.area_name}"/></td>
            <td><c:out value="${r.worker_name}"/></td>
            <td><span class="status">${empty states[r.state_code] ? r.state_code : states[r.state_code]}</span></td>
            <td>${r.points}</td>
            <td>${r.visits}</td>
            <td>${r.passed}</td>
            <td>${r.acceptances}</td>
          </tr>
        </c:forEach>
        <c:if test="${empty report.batches}">
          <tr><td colspan="9" class="empty">当前筛选下无任务。</td></tr>
        </c:if>
      </tbody>
    </table>
    </div>
  </section>
<%@ include file="common/footer.jspf" %>
