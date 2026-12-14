<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="${task.title}"/>
<c:set var="section" value="field"/>
<%@ include file="common/header.jspf" %>
  <script>
    // 移动端 App 的 WebView 提供原生定位桥接（window.SenzhiDevice），桌面演示没有时提示改用教学坐标
    function gpsFill(form) {
      var device = window.SenzhiDevice;
      if (device && device.requestLocation) {
        window.senzhiLocationResult = function (data) {
          if (data.error) { alert("定位失败：" + data.error); return; }
          form.elements.lat.value = data.lat;
          form.elements.lng.value = data.lng;
          form.elements.accuracy.value = data.accuracy || "";
          form.elements.source.value = "GPS";
        };
        device.requestLocation();
      } else {
        alert("当前环境没有设备定位，可在电脑上使用「教学坐标」模拟采集");
      }
    }
    function demoFill(form) {
      form.elements.lat.value = "40.0014";
      form.elements.lng.value = "116.3384";
      form.elements.source.value = "DEMO";
    }
  </script>
  <h1>${task.title}</h1>
  <p class="meta">
    <span class="status ${task.state_code == 'RETURNED' ? 'warn' : ''}">${states[task.state_code]}</span>
    <span class="status">${task.task_mode == 'DRONE' ? '无人机巡查' : '地面走查'}</span>
    <a href="${ctx}/field/tasks/${task.id}/export">导出 CSV</a>
  </p>
  <p class="meta">${task.area_name} · 发布人 ${task.manager_name} · 执行人 ${task.worker_name} ·
    优先级 ${task.priority}
    <c:if test="${not empty task.start_date}"> · ${task.start_date} ~ ${task.end_date}</c:if>
    <br>${task.brief}</p>
  <c:if test="${task.correction_required}"><p class="notice">任务被退回，请按带队人意见补交点位材料。</p></c:if>

  <div class="two-cols">
    <div>
      <section class="card">
        <h2>计划点与采集情况</h2>
        <c:forEach var="p" items="${task.points}">
          <div class="cand" style="align-items:flex-start">
            <span style="flex:1">
              <strong>${p.label}</strong>
              <small class="meta">计划坐标 ${p.lng}, ${p.lat} · 半径 ${p.radius} 米 ·
                ${p.must_visit ? '必到' : '可选点'} · 要求 ≥ ${p.min_photos} 张 · 已传 ${p.photo_count} 张</small>
              <c:if test="${p.visit_id != null}">
                <p class="meta">采集坐标 ${p.actual_lng}, ${p.actual_lat} · ${p.source_type} ·
                  距计划点 ${p.distance_m} 米 ·
                  <span class="status ${p.result_code == 'EXCEPTION' ? 'warn' : ''}">${p.result_code}</span>
                  ${p.check_note != null ? '·' : ''}${p.check_note}
                  <br>${p.note}
                </p>
              </c:if>
            </span>
            <c:if test="${p.visit_id != null}">
              <img class="img-frame" style="max-width:150px" src="${ctx}/api/field/tasks/${task.id}/points/${p.id}/photo?visit=${p.visit_id}" alt="现场照片">
            </c:if>
          </div>
          <c:if test="${ranger and (task.state_code == 'ACTIVE' or task.state_code == 'RETURNED') and p.result_code == null}">
            <details>
              <summary>提交这个点位</summary>
              <form class="form" method="post" action="${ctx}/field/tasks/${task.id}/points/${p.id}/visit" enctype="multipart/form-data">
                <label>位置来源
                  <select name="source"><option value="GPS">设备定位</option><option value="MANUAL">手工补位</option><option value="DEMO">教学模拟</option></select>
                </label>
                <p class="actions" style="margin:0 0 10px">
                  <button type="button" class="secondary" onclick="gpsFill(this.form)">获取设备位置</button>
                  <button type="button" class="secondary" onclick="demoFill(this.form)">使用教学坐标</button>
                </p>
                <p class="actions" style="margin:0">
                  <label>纬度<input name="lat" type="number" step="any" required></label>
                  <label>经度<input name="lng" type="number" step="any" required></label>
                  <label>精度(米)<input name="accuracy" type="number" step="any"></label>
                </p>
                <label>现场照片<input type="file" name="file" accept="image/jpeg,image/png"></label>
                <label>观察说明／补位原因<textarea name="note" required maxlength="500"></textarea></label>
                <button type="submit">提交点位材料</button>
              </form>
            </details>
          </c:if>
          <c:if test="${mgr and (task.state_code == 'ACTIVE' or task.state_code == 'RETURNED') and p.result_code == 'EXCEPTION'}">
            <details>
              <summary class="status warn">核验定位例外</summary>
              <form class="form" method="post" action="${ctx}/field/tasks/${task.id}/points/${p.id}/approve">
                <input type="hidden" name="visitId" value="${p.visit_id}">
                <label>核验依据<textarea name="note" required maxlength="400"></textarea></label>
                <button type="submit">核验通过</button>
              </form>
            </details>
          </c:if>
        </c:forEach>
        <c:if test="${empty task.points}"><p class="empty">没有计划点。</p></c:if>
      </section>

      <section class="card">
        <h2>任务事件</h2>
        <ol class="timeline">
          <c:forEach var="e" items="${task.history}">
            <li><p class="meta"><b>${e.actor_name}</b> · ${e.action_name} · ${e.created}</p><p>${e.body}</p></li>
          </c:forEach>
        </ol>
      </section>
    </div>

    <div>
      <c:if test="${ranger and task.state_code == 'ASSIGNED'}">
        <section class="card">
          <h3>接单开始</h3>
          <form method="post" action="${ctx}/field/tasks/${task.id}/start">
            <button type="submit">开始现场采集</button>
          </form>
        </section>
      </c:if>
      <c:if test="${ranger and (task.state_code == 'ACTIVE' or task.state_code == 'RETURNED')}">
        <section class="card">
          <h3>送交验收</h3>
          <p class="meta">必到点都要有照片且张数达标，定位例外须先由带队人核验。</p>
          <form method="post" action="${ctx}/field/tasks/${task.id}/submit">
            <button type="submit">送交验收</button>
          </form>
        </section>
      </c:if>
      <c:if test="${mgr and task.state_code == 'SUBMITTED'}">
        <section class="card">
          <h3>验收</h3>
          <form class="form" method="post" action="${ctx}/field/tasks/${task.id}/review">
            <label>结论
              <select name="result"><option value="DONE">通过归档</option><option value="RETURNED">退回补正</option></select>
            </label>
            <label>验收意见<textarea name="note" required maxlength="400"></textarea></label>
            <button type="submit">提交验收</button>
          </form>
        </section>
      </c:if>
      <c:if test="${mgr and (task.state_code == 'ASSIGNED' or task.state_code == 'REJECTED')}">
        <section class="card">
          <h3>取消任务</h3>
          <p class="meta">任务还没开始执行时，带队人可以取消并记录原因。</p>
          <form class="form" method="post" action="${ctx}/field/tasks/${task.id}/cancel">
            <label>取消原因<textarea name="note" required maxlength="400"></textarea></label>
            <button class="danger" type="submit">取消任务</button>
          </form>
        </section>
      </c:if>
      <c:if test="${ranger and task.state_code == 'ASSIGNED'}">
        <section class="card">
          <h3>拒收任务</h3>
          <p class="meta">接单前如果无法执行，可以拒收并说明原因，由带队人重新分派。</p>
          <form class="form" method="post" action="${ctx}/field/tasks/${task.id}/reject">
            <label>拒收原因<textarea name="note" required maxlength="400"></textarea></label>
            <button class="danger" type="submit">拒收任务</button>
          </form>
        </section>
      </c:if>
      <c:if test="${mgr and task.state_code == 'REJECTED'}">
        <section class="card">
          <h3>重新分派</h3>
          <form class="form" method="post" action="${ctx}/field/tasks/${task.id}/reassign">
            <label>执行队员
              <select name="workerId" required>
                <option value="">选择队员</option>
                <c:forEach var="w" items="${rangers}">
                  <option value="${w.id}">${w.display_name}</option>
                </c:forEach>
              </select>
            </label>
            <button type="submit">重新分派</button>
          </form>
        </section>
      </c:if>
      <c:if test="${task.task_mode == 'DRONE' and ranger and (task.state_code == 'ACTIVE' or task.state_code == 'RETURNED')}">
        <section class="card">
          <h3>记录无人机架次</h3>
          <form class="form" method="post" action="${ctx}/field/tasks/${task.id}/flights" enctype="multipart/form-data">
            <label>起飞时间<input name="start" required placeholder="例如 14:30"></label>
            <label>降落时间<input name="end" required placeholder="例如 14:55"></label>
            <label>现场说明<textarea name="note" maxlength="400"></textarea></label>
            <label>航拍影像（选填）<input type="file" name="file" accept="image/jpeg,image/png"></label>
            <button type="submit">记录架次</button>
          </form>
        </section>
      </c:if>
      <c:if test="${not empty task.flights}">
        <section class="card">
          <h3>无人机架次</h3>
          <c:forEach var="f" items="${task.flights}">
            <div class="cand">
              <span><strong>${f.pilot}</strong><small class="meta">${f.start_time} - ${f.end_time} · ${f.note}</small></span>
              <c:if test="${f.has_image}">
                <img class="img-frame" style="max-width:110px" src="${ctx}/api/field/tasks/${task.id}/flights/${f.id}/image" alt="航拍">
              </c:if>
            </div>
          </c:forEach>
        </section>
      </c:if>
    </div>
  </div>
<%@ include file="common/footer.jspf" %>
