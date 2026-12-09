let viewTask = null;
// 马越乐：作业区勾选集合。不复用 state.selIds，避免与任务列表的勾选互相污染
// （app.js 的「全选本页」会选中页面上所有 [data-act="sel-one"]）。
const areaSel = new Set();
// 当前页面的作业区数据缓存，供「全选作业区」使用（事件处理时拿不到渲染时的局部变量）
let areasCache = [];
const sourceText = { GPS: "设备定位", MANUAL: "手工补位", DEMO: "教学模拟" };
async function fieldPage() {
  const intro = `<div class="panel"><h2>校园调查怎么做？</h2><p>例如沿着林缘走到水岸，记录两个地方分别看到了什么。带队人能逐点看到照片和定位证据。</p><div class="flow mt"><div><strong>带队人定点</strong><p>给队员一张带坐标的采集清单。</p></div><div><strong>队员到点拍照</strong><p>上报位置和证据，缺件可以补交。</p></div><div><strong>带队人验收</strong><p>核对定位例外，导出调查记录。</p></div></div></div>`;
  const allowed = ["RANGER", "MANAGER", "ADMIN"].includes(state.user?.role);
  let body;
  if (!allowed) body = gate("用队员或带队人身份体验教学走查", ["ranger", "manager"]);
  else {
    const tasks = await api("/field/tasks");
    const areas = await api("/field/areas");
    areasCache = areas;
    const mgr = state.user.role !== "RANGER";
    const selCount = tasks.filter((t) => state.selIds.has(t.id)).length;
    const allChecked = tasks.length > 0 && tasks.every((t) => state.selIds.has(t.id));
    const selBar = mgr
      ? `<div class="selbar"><label class="checkline"><input type="checkbox" id="sel-all" ${allChecked ? "checked" : ""} aria-label="全选本页">全选本页</label><span class="hint">已选 ${selCount} 项</span><button class="btn small danger" data-act="batch-del" data-kind="调查任务（归档）" data-path="/api/field/tasks/batch-delete" data-note="归档后任务不再显示，点位、采集证据与事件记录仍保留在数据库中。" ${selCount ? "" : "disabled"}>批量归档</button></div>`
      : "";
    // 马越乐：作业区列表（带队人可新建、可批量归档，显示建档人）
    const areaState = { ACTIVE: "已建档", ARCHIVED: "已归档" };
    const areaChecked = areas.filter((a) => areaSel.has(a.id)).length;
    const areaAllChecked = areas.length > 0 && areas.every((a) => areaSel.has(a.id));
    const areaBar = mgr
      ? `<div class="selbar"><label class="checkline"><input type="checkbox" id="area-sel-all" data-act="area-sel-all" ${areaAllChecked ? "checked" : ""} aria-label="全选作业区">全选作业区</label><span class="hint">已选 ${areaChecked} 个</span><button class="btn small danger" data-act="area-batch-archive" data-kind="作业区（归档）" data-path="/api/field/areas/batch-delete" data-note="归档后作业区不再显示，边界与历史调查记录仍保留在数据库中。" ${areaChecked ? "" : "disabled"}>批量归档</button></div>`
      : "";
    const areaBlock = `<div class="section-head mt"><h2>作业区</h2>${mgr ? '<button class="btn primary" data-act="new-area">新建作业区</button>' : ""}</div>${areaBar}<div class="entry-list">${areas.length ? areas.map((a) => `<div class="entry-row">${mgr ? `<label class="entry-check"><input type="checkbox" data-act="area-sel-one" data-id="${h(a.id)}" ${areaSel.has(a.id) ? "checked" : ""} aria-label="选择作业区"></label>` : ""}<div class="entry">${flowIcon("map")}<div class="names"><strong>${h(a.name)}</strong><small>${h(a.habitat || "未填写生境")} · 中心 ${Number(a.center_lat).toFixed(5)}, ${Number(a.center_lng).toFixed(5)} · 建档人 ${h(a.manager_name || "未知")}</small></div><span class="state">${h(areaState[a.state_code] || a.state_code)}</span></div></div>`).join("") : '<p class="empty">本单位还没有作业区。</p>'}</div>`;
    body = `<div class="section-head"><h2>本单位任务</h2>${state.user.role !== "RANGER" ? '<button class="btn primary" data-act="new-task">发布走查任务</button>' : ""}</div>${selBar}<div class="entry-list">${tasks.map((t) => `<div class="entry-row">${mgr ? `<label class="entry-check"><input type="checkbox" data-act="sel-one" data-id="${h(t.id)}" ${state.selIds.has(t.id) ? "checked" : ""} aria-label="选择任务"></label>` : ""}<a class="entry" href="#task/${t.id}">${flowIcon("map")}<div class="names"><strong>${h(t.title)}</strong><small>${h(t.area_name)} · ${t.points} 个计划点</small></div>${badge(t.state_code)}${ico("arrow")}</a></div>`).join("") || '<p class="empty">本单位还没有任务。</p>'}</div>` + areaBlock;
  }
  return (
    title("调查任务", "从一张点位清单开始，把每一次到访留下来。") + intro + `<section class="mt">${body}</section>`
  );
}
function mapPoints(points) {
  if (!points.length) return "";
  const xs = points.map((p) => p.lng),
    ys = points.map((p) => p.lat);
  const midX = (Math.min(...xs) + Math.max(...xs)) / 2,
    midY = (Math.min(...ys) + Math.max(...ys)) / 2;
  const spanX = Math.max(0.0001, Math.max(...xs) - Math.min(...xs)),
    spanY = Math.max(0.0001, Math.max(...ys) - Math.min(...ys));
  const coords = points.map((p) => [
    Math.round(220 + ((p.lng - midX) / spanX) * 258),
    Math.round(86 - ((p.lat - midY) / spanY) * 90),
  ]);
  return `<svg class="route-map" role="img" aria-label="计划点相对位置，北向上" viewBox="0 0 440 170"><defs><pattern id="grid-f" width="26" height="26" patternUnits="userSpaceOnUse"><path d="M26 0H0V26" stroke="#dbe4d3" fill="none" stroke-width="1"/></pattern></defs><rect width="440" height="170" fill="url(#grid-f)"/><polyline points="${coords.map((v) => v.join(",")).join(" ")}" fill="none" stroke="#608a65" stroke-width="3" stroke-dasharray="6 5"/>${coords.map(([x, y], i) => `<a href="#point-${i}" data-act="scroll-point" data-id="${h(points[i].id)}"><circle cx="${x}" cy="${y}" r="12" fill="#21583c"/><text x="${x}" y="${y + 4}" text-anchor="middle" fill="white" font-size="11">${i + 1}</text></a>`).join("")}<text x="12" y="19" font-size="10" fill="#5d705a">↑ 北</text></svg>`;
}
async function taskPage(id, revision) {
  if (!["MANAGER", "RANGER", "ADMIN"].includes(state.user?.role))
    return title("走查任务") + gate("登录本单位的工作账号查看计划点", ["ranger", "manager"]);
  const t = await api("/field/tasks/" + encodeURIComponent(id));
  if (revision !== state.revision) return "";
  viewTask = t;
  const mgr = ["MANAGER", "ADMIN"].includes(state.user.role),
    active = ["ACTIVE", "RETURNED"].includes(t.state_code);
  let buttons = "";
  if (!mgr && t.state_code === "ASSIGNED")
    buttons = `<button class="btn primary" data-act="task-start">接单并开始走查</button>`;
  if (!mgr && active) {
    buttons = t.correction_required
      ? '<span class="hint">请按退回意见补交点位材料，再提交验收。</span>'
      : '<button class="btn primary" data-act="task-submit">提交验收</button>';
  }
  if (mgr && t.state_code === "SUBMITTED")
    buttons = `<button class="btn primary" data-act="task-review">验收或退回</button>`;
  if (mgr) buttons += `<a class="btn" href="/api/field/tasks/${t.id}/export">导出 CSV</a>`;
  if (state.user.username === "ranger" || state.user.username === "manager")
    buttons += `<button class="btn" data-act="switch" data-role="${mgr ? "ranger" : "manager"}" data-target="task/${t.id}">切换为${mgr ? "队员" : "带队人"}</button>`;
  // 无人机巡查：架次记录区块（加分项）
  const droneBlock =
    t.task_mode === "DRONE"
      ? `<section class="panel mt"><div class="section-head"><h2>无人机架次记录</h2>${!mgr && active ? '<button class="btn small" data-act="new-flight">记录架次</button>' : ""}</div><ol class="timeline">${t.flights.map((f) => `<li><b>架次 ${h(f.start_time)} → ${h(f.end_time)}</b> <small>${h(f.pilot)} · ${h(f.created)}</small><p>${h(f.note)}</p>${f.has_image ? `<a target="_blank" href="/api/field/tasks/${t.id}/flights/${h(f.id)}/image"><img src="/api/field/tasks/${t.id}/flights/${h(f.id)}/image" alt="架次影像" class="point-photo"></a>` : ""}</li>`).join("") || "<li>还没有架次记录。</li>"}</ol></section>`
      : "";
  return (
    back("field", "调查任务") +
    title(t.title, t.area_name, badge(t.state_code)) +
    `<div class="layout2"><section class="panel"><h2>计划路线</h2><p>${h(t.brief)}</p><div class="mt">${mapPoints(t.points)}</div><p class="hint">图示由计划点经纬度绘制，北向上。坐标系 WGS84。${t.task_mode === "DRONE" ? " 本任务为无人机巡查。" : ""}</p><div class="actions">${buttons}</div></section><section class="panel"><h2>点位与现场材料</h2>${t.points.map((p, i) => `<div id="p-${p.id}" class="point"><div class="section-head"><b>${i + 1}. ${h(p.label)}</b>${p.result_code ? badge(p.result_code) : '<span class="tag">待采集</span>'}</div><p>计划 ${Number(p.lat).toFixed(5)}, ${Number(p.lng).toFixed(5)} · 到达半径 ${p.radius} m</p>${p.visit_id ? `<p>位置来源为${h(sourceText[p.source_type])}，距计划点 ${Number(p.distance_m).toFixed(1)} m。${h(p.note)}</p>${p.check_note ? `<p>核验意见：${h(p.check_note)}</p>` : ""}<a target="_blank" href="/api/field/tasks/${t.id}/points/${p.id}/photo?visit=${encodeURIComponent(p.visit_id)}"><img class="point-photo" src="/api/field/tasks/${t.id}/points/${p.id}/photo?visit=${encodeURIComponent(p.visit_id)}" alt="现场证据照片"></a>` : ""}<div class="subbar">${!mgr && active ? `<button class="btn small" data-act="visit" data-id="${p.id}">${p.visit_id ? "补交现场材料" : "采集这个点"}</button>` : ""}${mgr && active && p.result_code === "EXCEPTION" ? `<button class="btn small" data-act="approve" data-id="${p.id}" data-visit="${h(p.visit_id)}">核验定位例外</button>` : ""}</div></div>`).join("")}</section></div>${droneBlock}<section class="panel mt"><h2>任务记录</h2><ol class="timeline">${t.history.map((e) => `<li><b>${h(e.action_name)}</b> <small>${h(e.actor_name)} · ${h(e.created)}</small><p>${h(e.body)}</p></li>`).join("") || "<li>已发布计划，等待队员接单。</li>"}</ol></section>`
  );
}
function newTask() {
  modal(
    "发布校园走查",
    `<form id="new-task-form" class="form-stack"><label class="field">任务名称<input name="title" required maxlength="120" placeholder="校园花坛观察"></label><label class="field">区域名称<input name="area" required maxlength="100" placeholder="教学楼东侧"></label><label class="field">执行方式<select name="taskMode"><option value="GROUND">地面走查</option><option value="DRONE">无人机巡查（加分项）</option></select></label><label class="field">任务说明<textarea name="note" maxlength="400" placeholder="每个点拍一张，记录环境和特征。"></textarea></label><label class="field">计划点（每行一个）<textarea name="points" required rows="3">林缘入口,40.00140,116.33840,80\n水岸步道,40.00210,116.33930,80</textarea></label><p class="hint">按“名称,纬度,经度,到达半径米”填写。预填为教学坐标。发布后指派给本单位队员，本次点位固定。</p><button class="btn primary">发布并分派</button></form>`,
  );
}
// 马越乐：批量归档作业区确认弹窗（与任务列表的 confirmBatch 同结构，但走自己的选中集合）
function archiveAreas(ids) {
  modal(
    "确认批量归档",
    `<p class="hint">即将归档 <b>${ids.length}</b> 个作业区。归档后作业区不再显示，边界与历史调查记录仍保留在数据库中。</p><p class="hint">服务端将逐项校验角色与数据归属，并返回成功与失败明细。</p><div class="actions"><button class="btn" data-act="close">取消</button><button class="btn danger" data-act="do-area-archive">确认归档</button></div>`,
  );
  state.pendingBatch = async () => {
    const res = await post("/field/areas/batch-delete", { ids });
    const fail = (res.results || []).find((x) => !x.ok);
    toast(`成功 ${res.okCount} 个${res.failCount ? `，失败 ${res.failCount} 个：${h(fail?.reason || "")}` : ""}`);
    areaSel.clear();
    closeModal();
    await render();
  };
}
// 马越乐：新建作业区弹窗（矩形/圆形/多边形边界参数）
function newArea() {
  modal(
    "新建作业区",
    `<form id="new-area-form" class="form-stack">
      <label class="field">作业区名称<input name="name" required maxlength="100" placeholder="鹫峰林地A"></label>
      <label class="field">生境简介<input name="habitat" maxlength="200" placeholder="针阔混交林，南坡"></label>
      <div class="two-fields">
        <label class="field">中心纬度<input name="centerLat" type="number" step="0.000001" required placeholder="40.051208"></label>
        <label class="field">中心经度<input name="centerLng" type="number" step="0.000001" required placeholder="116.088456"></label>
      </div>
      <label class="field">边界类型<select name="boundaryType"><option value="rect">矩形</option><option value="circle">圆形</option><option value="polygon">多边形</option></select></label>
      <label class="field">边界参数<input name="boundaryRaw" required maxlength="800" placeholder="40.05,116.08;40.06,116.09"></label>
      <p class="hint">矩形填“纬,经;纬,经”两个对角点；圆形只填半径（米，10–5000）；多边形填“纬,经;纬,经;…”至少 3 点。</p>
      <button class="btn primary">保存作业区</button>
    </form>`,
  );
}
function visitModal(id) {
  const p = viewTask.points.find((p) => p.id === id);
  modal(
    "采集 · " + p.label,
    `<form id="visit-form" class="form-stack" data-id="${p.id}"><div class="two-fields"><button class="btn small" type="button" data-act="gps">${ico("pin")}获取设备位置</button><button class="btn small" type="button" data-act="demo-coord">使用教学坐标</button></div><div class="two-fields"><label class="field">纬度<input name="lat" type="number" step="any" min="-90" max="90" required></label><label class="field">经度<input name="lng" type="number" step="any" min="-180" max="180" required></label></div><input type="hidden" name="source" value="MANUAL"><input type="hidden" name="accuracy"><p class="hint" id="geo-hint">可手填坐标并说明原因，带队人会核验补位记录。</p><label class="field">现场照片<input type="file" name="file" accept="image/jpeg,image/png"></label><label><input name="useSample" type="checkbox"> 桌面演示使用银杏样图</label><label class="field">观察说明／补位原因<textarea name="note" required maxlength="500"></textarea></label><button class="btn primary">保存点位材料</button></form>`,
  );
  const form = $("#visit-form");
  form.elements.file.addEventListener("change", () => {
    if (form.elements.file.files.length) form.elements.useSample.checked = false;
  });
  form.elements.useSample.addEventListener("change", () => {
    if (form.elements.useSample.checked) form.elements.file.value = "";
  });
  [form.elements.lat, form.elements.lng].forEach((el) =>
    el.addEventListener("input", () => {
      delete form.dataset.gpsRequest;
      form.elements.source.value = "MANUAL";
      form.elements.accuracy.value = "";
      $("#geo-hint").textContent = "当前为手工补位，需填写原因并经带队人核验。";
    }),
  );
}
let gpsSequence = 0;
let nativeGpsBusy = false;
function gpsPosition(request) {
  const device = window.SenzhiDevice;
  if (device?.requestLocation) {
    if (nativeGpsBusy) return Promise.reject(Error("设备仍在定位，请稍后再试。"));
    nativeGpsBusy = true;
    const tagged = typeof device.requestLocationFor === "function";
    return new Promise((resolve, reject) => {
      const clear = () => {
        clearTimeout(timer);
        nativeGpsBusy = false;
        delete window.senzhiLocationResult;
      };
      const timer = setTimeout(() => {
        // Legacy APKs cannot identify late callbacks. Drain the old fix before accepting another.
        if (tagged) clear();
        reject(Error("定位超时，可补填坐标并记录原因。"));
      }, 18000);
      window.senzhiLocationResult = (data, id) => {
        if (tagged && id !== request) return;
        clear();
        data.error ? reject(Error(data.error)) : resolve(data);
      };
      try {
        if (tagged) device.requestLocationFor(request);
        else device.requestLocation();
      } catch (error) {
        clear();
        reject(error);
      }
    });
  }
  return new Promise((resolve, reject) => {
    if (!navigator.geolocation) return reject(Error("此环境无法获取位置，请手填或使用教学坐标。"));
    navigator.geolocation.getCurrentPosition(
      (p) => resolve({ lat: p.coords.latitude, lng: p.coords.longitude, accuracy: p.coords.accuracy }),
      () => reject(Error("设备未能定位。表单已保留，可重试或填写补位原因。")),
      { enableHighAccuracy: true, timeout: 13000, maximumAge: 0 },
    );
  });
}
async function fieldClick(act, b) {
  if (act === "new-task") {
    newTask();
    return;
  }
  if (act === "new-area") {
    newArea();
    return;
  }
  // 马越乐：作业区勾选与批量归档。必须放在 !viewTask 守卫之前——作业区在列表页操作，此时没有 viewTask
  if (act === "area-sel-one") {
    const id = b.dataset.id;
    if (areaSel.has(id)) areaSel.delete(id);
    else areaSel.add(id);
    await render();
    return;
  }
  if (act === "area-sel-all") {
    if (b.checked) areasCache.forEach((a) => areaSel.add(a.id));
    else areaSel.clear();
    await render();
    return;
  }
  if (act === "area-batch-archive") {
    const ids = [...areaSel];
    if (!ids.length) return;
    archiveAreas(ids);
    return;
  }
  if (act === "do-area-archive") {
    const fn = state.pendingBatch;
    state.pendingBatch = null;
    if (fn) await fn();
    return;
  }
  if (act === "new-flight") {
    modal(
      "记录无人机架次",
      `<form id="flight-form" class="form-stack"><div class="two-fields"><label class="field">开始时间<input name="start" required placeholder="10:30"></label><label class="field">结束时间<input name="end" required placeholder="10:45"></label></div><label class="field">现场说明<textarea name="note" required maxlength="400" placeholder="天气、可见度、覆盖范围等"></textarea></label><label class="field">架次影像（选填）<input type="file" name="file" accept="image/jpeg,image/png"></label><button class="btn primary">保存架次</button></form>`,
    );
    return;
  }
  if (act === "scroll-point") {
    document.getElementById("p-" + b.dataset.id)?.scrollIntoView({ block: "center" });
    return;
  }
  if (!viewTask) return;
  const base = "/field/tasks/" + viewTask.id;
  switch (act) {
    case "task-start":
      await post(base + "/start");
      toast("任务已开始");
      await render();
      return;
    case "task-submit":
      await post(base + "/submit");
      toast("任务已送验");
      await render();
      return;
    case "visit":
      visitModal(b.dataset.id);
      return;
    case "gps": {
      const f = b.form;
      const request = String(++gpsSequence);
      f.dataset.gpsRequest = request;
      const current = () => $("#dialog").open && $("#visit-form") === f && f.dataset.gpsRequest === request;
      let pos;
      try {
        pos = await gpsPosition(request);
      } catch (error) {
        if (current()) throw error;
        return;
      }
      if (!current()) return;
      f.elements.lat.value = pos.lat;
      f.elements.lng.value = pos.lng;
      f.elements.accuracy.value = pos.accuracy;
      f.elements.source.value = "GPS";
      $("#geo-hint").textContent = "已获取设备位置，精度约 " + Math.round(pos.accuracy) + " 米。";
      return;
    }
    case "demo-coord": {
      const f = $("#visit-form"),
        p = viewTask.points.find((x) => x.id === f.dataset.id);
      delete f.dataset.gpsRequest;
      f.elements.lat.value = p.lat;
      f.elements.lng.value = p.lng;
      f.elements.source.value = "DEMO";
      f.elements.accuracy.value = "";
      $("#geo-hint").textContent = "教学模拟坐标已填入。此记录需要带队人核验。";
      return;
    }
    case "approve":
      modal(
        "核验定位例外",
        `<form id="approve-form" class="form-stack" data-id="${h(b.dataset.id)}"><input type="hidden" name="visitId" value="${h(b.dataset.visit)}"><label class="field">核验依据<textarea name="note" required maxlength="400" placeholder="例如，已对照教学样片与计划点，接受此次教学补位。"></textarea></label><button class="btn primary">记录意见并通过例外</button></form>`,
      );
      return;
    case "task-review":
      modal(
        "任务验收",
        `<form id="task-review-form" class="form-stack"><label class="field">结论<select name="result"><option value="DONE">通过并归档</option><option value="RETURNED">退回补正</option></select></label><label class="field">验收意见<textarea name="note" required maxlength="400"></textarea></label><button class="btn primary">保存验收结论</button></form>`,
      );
      return;
  }
}
async function fieldSubmit(form) {
  const data = new FormData(form),
    values = Object.fromEntries(data),
    base = "/field/tasks/" + (viewTask?.id || "");
  if (form.id === "new-area-form") {
    // 马越乐：把表单参数拼成边界 JSON 提交
    const raw = values.boundaryRaw.trim();
    let boundary;
    if (values.boundaryType === "rect") {
      const pts = raw.split(";").map((s) => s.split(",").map((n) => +n.trim()));
      if (pts.length !== 2 || pts.some((p) => p.length !== 2 || p.some((n) => !Number.isFinite(n))))
        throw Error("矩形请填两个点：纬,经;纬,经");
      boundary = { type: "rect", lat1: pts[0][0], lng1: pts[0][1], lat2: pts[1][0], lng2: pts[1][1] };
    } else if (values.boundaryType === "circle") {
      const r = +raw;
      if (!Number.isFinite(r)) throw Error("圆形请填半径（米）");
      boundary = { type: "circle", radius: r };
    } else {
      const pts = raw.split(";").map((s) => s.split(",").map((n) => +n.trim()));
      if (pts.length < 3) throw Error("多边形至少 3 个顶点");
      if (pts.some((p) => p.length !== 2 || p.some((n) => !Number.isFinite(n))))
        throw Error("多边形每个顶点请填“纬,经”");
      boundary = { type: "polygon", vertices: pts.map(([lat, lng]) => ({ lat, lng })) };
    }
    await post("/field/areas", {
      name: values.name,
      habitat: values.habitat,
      centerLat: +values.centerLat,
      centerLng: +values.centerLng,
      boundary: JSON.stringify(boundary),
    });
    closeModal();
    toast("作业区已建档");
    await render();
    return;
  }
  if (form.id === "flight-form") {
    await api(`${base}/flights`, { method: "POST", body: data });
    closeModal();
    toast("架次已记录");
    await render();
    return;
  }
  if (form.id === "new-task-form") {
    const points = values.points
      .trim()
      .split(/\r?\n/)
      .filter(Boolean)
      .map((row) => {
        const ps = row
          .trim()
          .split(/[,，]/)
          .map((w) => w.trim());
        if (ps.length !== 4 || ps.some((x) => !x)) throw Error("每个点请填写名称、纬度、经度和半径");
        return { name: ps[0], lat: +ps[1], lng: +ps[2], radius: +ps[3] };
      });
    const t = await post("/field/tasks", {
      title: values.title,
      area: values.area,
      note: values.note,
      taskMode: values.taskMode || "GROUND",
      points,
    });
    closeModal();
    go("task/" + t.id);
    return;
  }
  if (form.id === "visit-form") {
    if (values.useSample) {
      data.delete("file");
      data.set("sample", "ginkgo");
    } else if (!values.file?.size) throw Error("请添加照片或勾选教学样图");
    if (!data.get("accuracy")) data.delete("accuracy");
    data.delete("useSample");
    await api(`${base}/points/${form.dataset.id}/visit`, { method: "POST", body: data });
  } else if (form.id === "approve-form") {
    await post(`${base}/points/${form.dataset.id}/approve`, values);
  } else if (form.id === "task-review-form") {
    await post(base + "/review", values);
  } else return;
  closeModal();
  toast("记录已保存");
  await render();
}
