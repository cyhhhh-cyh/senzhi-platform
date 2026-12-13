"use strict";
const $ = (s) => document.querySelector(s);
const h = (v) =>
  String(v ?? "").replace(
    /[&<>"']/g,
    (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c],
  );
const iconPaths = {
  upload: '<path d="M12 16V4m-5 5 5-5 5 5M4 15v4a1 1 0 0 0 1 1h14a1 1 0 0 0 1-1v-4"/>',
  arrow: '<path d="M4 12h15m-6-6 6 6-6 6"/>',
  diag: '<path d="M6 18 18 6M7 6h11v11"/>',
  leaf: '<path d="M4 19C2 8 12 4 21 3c-1 11-5 17-15 15m-3 3 12-12"/>',
  map: '<path d="m3 6 5-2 8 3 5-2v14l-5 2-8-3-5 2Zm5-2v14m8-11v14"/>',
  camera: '<path d="M3 7h4l2-3h6l2 3h4v13H3Z"/><circle cx="12" cy="13" r="3.3"/>',
  search: '<circle cx="10" cy="10" r="6.5"/><path d="m15 15 5 5"/>',
  bell: '<path d="M5 17h14l-2-3V9a5 5 0 0 0-10 0v5Zm5 3a2 2 0 0 0 4 0"/>',
  x: '<path d="m6 6 12 12M18 6 6 18"/>',
  chev: '<path d="m8 10 4 4 4-4"/>',
  book: '<path d="M3 5c3-1 6-1 9 1 3-2 6-2 9-1v14c-3-1-6-1-9 1-3-2-6-2-9-1Zm9 1v14"/>',
  pin: '<path d="M19 10c0 5-7 11-7 11S5 15 5 10a7 7 0 1 1 14 0Z"/><circle cx="12" cy="10" r="2.4"/>',
  check: '<path d="m4 12 5 5L20 6"/>',
  user: '<circle cx="12" cy="8" r="3.5"/><path d="M4 21c0-5 3-8 8-8s8 3 8 8"/>',
  back: '<path d="m11 5-7 7 7 7M4 12h16"/>',
  folder: '<path d="M3 6h6l2 3h10v11H3Z"/>',
  clock: '<circle cx="12" cy="12" r="9"/><path d="M12 7v6l4 2"/>',
  scan: '<path d="M4 9V4h5m6 0h5v5m0 6v5h-5m-6 0H4v-5m3-3h10"/>',
};
const ico = (k) => `<svg class="ico" aria-hidden="true" viewBox="0 0 24 24">${iconPaths[k] || ""}</svg>`;
const roleName = {
  OBSERVER: "观察者",
  EXPERT: "鉴定专家",
  RANGER: "调查队员",
  MANAGER: "带队人",
  ADMIN: "管理员",
};
const roleData = {
  observer: ["林同学", "观察者", "上传照片、查看专家的回复"],
  expert: ["周老师", "鉴定专家", "处理分配给自己的观察"],
  ranger: ["陈队员", "调查队员", "到点采集并提交成果"],
  manager: ["何老师", "带队人", "发布走查、核验材料和导出"],
  admin: ["演示管理员", "管理员", "查看全局统计和操作日志"],
};
const states = {
  SAVED: "已保存",
  PENDING: "等待专家",
  MORE: "待补材料",
  CONFIRMED: "专家已确认",
  UNRESOLVED: "暂无法确定",
  ASSIGNED: "待接单",
  ACTIVE: "进行中",
  SUBMITTED: "待验收",
  RETURNED: "需补正",
  DONE: "已完成",
  EXCEPTION: "待核验",
  VERIFIED: "定位通过",
  APPROVED: "例外已核验",
};
const verbs = {
  SAVED: "保存观察",
  REQUEST: "提交给专家",
  MORE: "专家请你补充",
  SUPPLEMENT: "补充材料",
  CONFIRMED: "专家确认",
  UNRESOLVED: "暂无法确定",
};
const taskTypeLabels = {
  GENERAL: "通用识别",
  ANIMAL: "动物识别",
  PLANT: "植物识别",
  INDIVIDUAL: "个体比对",
  COUNT: "无人机计数",
};
const badge = (k) =>
  `<span class="state ${["MORE", "PENDING", "EXCEPTION", "RETURNED", "UNRESOLVED"].includes(k) ? "warn" : ""}">${h(states[k] || k)}</span>`;
const state = {
  user: null,
  catalog: [],
  stats: {},
  filter: "",
  query: "",
  offset: 0,
  revision: 0,
  taxonTree: null,
  taxonSel: "",
  taxonOpen: new Set(),
  adminArea: "",
  adminDb: "account",
  adminAccQ: "",
  adminAccOffset: 0,
  commCat: "",
  selIds: new Set(),
  pendingBatch: null,
  qaAnswer: null,
};
let toastTimer;
// —— 蔡元涵负责：全局提示条 ——
function toast(v) {
  $("#toast").textContent = v;
  $("#toast").classList.add("show");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => $("#toast").classList.remove("show"), 3400);
}
// —— 蔡元涵负责：请求基础函数（统一加 /api 前缀、JSON 处理、错误转中文提示）——
async function api(path, options = {}) {
  const init = { credentials: "same-origin", ...options };
  if (init.json !== undefined) {
    init.headers = { "Content-Type": "application/json", ...(init.headers || {}) };
    init.body = JSON.stringify(init.json);
    delete init.json;
  }
  const res = await fetch("/api" + path, init);
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    const err = new Error(data.message || `请求未完成（${res.status}）`);
    err.status = res.status;
    throw err;
  }
  return data;
}
const post = (p, json = {}) => api(p, { method: "POST", json });
async function refresh() {
  state.stats = await api("/bootstrap");
  state.user = state.stats.user || null;
}
const lookup = (id) => state.catalog.find((x) => x.id === id);
const pathNow = () => decodeURIComponent(location.hash.replace(/^#\/?/, "") || "home");
function go(path) {
  if (pathNow() === path) void render();
  else location.hash = path;
}
function flowIcon(k) {
  return `<span class="round-ico">${ico(k)}</span>`;
}
// —— 蔡元涵负责：顶部导航与用户栏（admin 显示“系统概览”入口）——
function header(page) {
  const nav = [
    ["home", "观察台"],
    ["atlas", "物种图鉴"],
    ["taxonomy", "分类目录"],
    ["records", "我的观察"],
    ["expert", "专家复核"],
    ["field", "调查任务"],
    ["community", "社区问答"],
    ["sound", "知音"],
  ];
  if (state.user?.role === "ADMIN") nav.push(["admin", "系统概览"]);
  const active = { species: "atlas", obs: "records", task: "field" }[page] || page;
  $("#nav").innerHTML = nav
    .map(
      ([p, n]) =>
        `<a class="nav-item ${active === p ? "active" : ""}" href="#${p}" ${active === p ? 'aria-current="page"' : ""}>${n}</a>`,
    )
    .join("");
  $("#userbar").innerHTML = state.user
    ? `<button class="iconbtn" data-act="notices" aria-label="查看站内通知">${ico("bell")}${state.stats.unread ? '<i class="dot"></i>' : ""}</button><button class="profile" data-act="roles"><span class="avatar">${h(state.user.name.slice(0, 1))}</span>${h(roleName[state.user.role])}${ico("chev")}</button>`
    : `<button class="btn small" data-act="roles">${ico("user")} 演示登录</button>`;
}
function modal(title, html) {
  if ($("#dialog").open) $("#dialog").close();
  $("#dialog-body").innerHTML =
    `<div class="dialog-head"><h2 id="dialog-title">${h(title)}</h2><button class="iconbtn" data-act="close" aria-label="关闭">${ico("x")}</button></div>${html}<p class="form-error" id="dialog-error" role="alert"></p>`;
  $("#dialog").showModal();
}
function closeModal() {
  if ($("#dialog").open) $("#dialog").close();
}
function errorUI(e) {
  const el = $("#dialog").open ? $("#dialog-error") : $("#page-error");
  if (el) {
    el.textContent = e.message;
    el.scrollIntoView({ block: "nearest" });
  } else toast(e.message);
}
async function withButton(btn, fn) {
  if (btn?.disabled) return;
  if (btn) btn.disabled = true;
  try {
    return await fn();
  } catch (e) {
    errorUI(e);
  } finally {
    if (btn) btn.disabled = false;
  }
}
function gate(message, roles) {
  return `<div class="empty">${flowIcon("user")}<b>${h(message)}</b><p>可以在同一台电脑切换演示身份，继续处理同一条记录。</p><div class="actions" style="margin-top:0">${roles.map((k) => `<button class="btn primary" data-act="switch" data-role="${k}" data-target="${pathNow().startsWith("obs/") ? h(pathNow()) : ""}">以${h(roleData[k][1])}进入</button>`).join("")}</div></div>`;
}
function title(t, sub = "", act = "") {
  return `<div class="page-head"><div><h1 class="page-title">${h(t)}</h1>${sub ? `<p class="page-sub">${h(sub)}</p>` : ""}</div>${act}</div>`;
}
const back = (to, label) => `<a class="backlink" href="#${to}">${ico("back")}${h(label)}</a>`;
function tile(s, sample = false) {
  return `<${sample ? "button" : "a"} class="tile" ${sample ? `data-act="upload" data-id="${h(s.id)}"` : `href="#species/${h(s.id)}"`}><div class="tile-image"><img src="${h(s.photo || "/mark.svg")}" alt="${h(s.cn)}" loading="lazy"><span class="tag">${h(s.kind)}</span></div><div class="tile-info"><div><b>${h(s.cn)}</b><span class="latin">${h(s.latin)}</span></div>${ico("diag")}</div></${sample ? "button" : "a"}>`;
}
function entries(items, selectable) {
  return `<div class="entry-list">${items
    .map((o) => {
      const thumbnail = o.sound_task_id
        ? '<img alt="" src="/mark.svg">'
        : `<img alt="观察照片" src="/api/observations/${h(o.id)}/photo">`;
      return `<div class="entry-row">${selectable ? `<label class="entry-check"><input type="checkbox" data-act="sel-one" data-id="${h(o.id)}" ${selectable.has(o.id) ? "checked" : ""} aria-label="选择记录"></label>` : ""}<a class="entry" href="#obs/${h(o.id)}">${thumbnail}<div class="names"><strong>${h(o.conclusion_name || (o.uncertain ? "待鉴定 · " : "候选 · ") + (o.first_name || "未知物种"))}</strong><small>${o.sound_task_id ? "声音辨识 · " : ""}${h(o.owner_name)} · ${h(o.created)}</small></div>${badge(o.state_code)}${ico("arrow")}</a></div>`;
    })
    .join("")}</div>`;
}
function home() {
  const samples = ["ginkgo", "lotus", "hoopoe"].map(lookup).filter(Boolean);
  return `<section class="hero"><div class="hero-copy"><div class="eyebrow"><span class="line"></span>自然影像识别</div><h1>从一张照片，<br>认识身边的自然。</h1><p>上传花鸟、树叶或昆虫照片，查看图鉴中的候选物种。<br class="desktop-only">拿不准的观察，可以交给专家复核。</p><div class="actions"><button class="btn accent" data-act="upload">${ico("upload")}上传照片</button><button class="btn glass" data-act="upload" data-id="kingfisher">${ico("scan")}试用翠鸟样图</button></div></div><div class="hero-photo"><img src="/photos/kingfisher.jpg" alt="停在枝条上的普通翠鸟，背部蓝绿、腹部橙色"><a href="#species/kingfisher" class="spec-label"><strong>普通翠鸟</strong><i>Alcedo atthis</i></a></div></section>
  <div class="home-grid"><section><div class="section-head"><h2>用样片开始</h2><a class="textlink" href="#atlas">全部 ${state.catalog.length} 种 ${ico("arrow")}</a></div><div class="sample-grid">${samples.map((s) => tile(s, true)).join("")}</div></section><aside class="how">${flowIcon("map")}<h2>校园调查怎么做？</h2><p>带队人指定两个点，队员到点拍照。回到工作台，一眼看出哪里已经走到、哪里还需补拍。</p><a class="textlink" href="#field">查看走查示例 ${ico("arrow")}</a></aside></div>
  <section class="panel qa-entry"><div class="section-head"><div><h2>知道问答</h2><p class="hint">关于野生动植物、观察记录和平台使用，有问题可以问。</p></div><a class="btn primary" href="#qa">进入问答 ${ico("arrow")}</a></div></section>
 <section class="recent-block"><div class="section-head"><h2>我的观察</h2><a class="textlink" href="#records">查看记录 ${ico("arrow")}</a></div><div id="recent" class="empty-line">${flowIcon("book")}<div><b>${state.user ? "观察手记" : "你的第一条观察"}</b><p>${state.user ? "从一张照片开始，候选与专家回复会保存在这里。" : "上传一张照片，或选一张样图试试。"}</p></div></div></section>`;
}
function atlas() {
  const q = state.query.toLowerCase();
  const list = state.catalog.filter(
    (x) =>
      (!state.filter || x.kind === state.filter) &&
      [x.cn, x.latin, x.family].some((f) => f.toLowerCase().includes(q)),
  );
  return `${title("物种图鉴", `收录 ${state.catalog.length} 种动植物，查看辨认线索、原始照片与资料来源。`, `<a class="btn" href="#taxonomy">${ico("folder")}按生物分类浏览</a>`)}
 <div class="filters"><label class="search">${ico("search")}<input id="atlas-search" type="search" placeholder="搜索中文名、学名或科名" value="${h(state.query)}" aria-label="搜索物种"></label>${["", "植物", "动物"].map((k) => `<button data-act="filter" data-val="${k}" class="chip ${state.filter === k ? "on" : ""}">${k || "全部"}</button>`).join("")}</div><div class="atlas-grid">${list.map((x) => tile(x)).join("")}</div>${list.length ? "" : '<p id="atlas-empty" class="empty">没有找到匹配的物种。</p>'}`;
}
// —— 张悦文负责：物种详情页（含收藏按钮） ——
async function atlasItem(id) {
  const s = lookup(id);
  if (!s) return '<p class="empty">找不到这个物种。</p>';
  const favs = state.user ? await api("/favorites") : [];
  const fav = favs.some((f) => f.id === s.id);
  // 知识关系图谱 + 样本（张悦文）
  let graphBlock = "";
  let sampleBlock = "";
  try {
    const g = await api(`/knowledge/graph?speciesId=${encodeURIComponent(s.id)}`);
    if (g.edges && g.edges.length) {
      const center = { x: 210, y: 130 };
      const nodes = g.nodes.filter((n) => n.id !== s.id);
      const pos = nodes.map((n, i) => {
        const ang = (2 * Math.PI * i) / nodes.length;
        return { n, x: center.x + 130 * Math.cos(ang), y: center.y + 95 * Math.sin(ang) };
      });
      graphBlock = `<section class="panel mt"><h2>知识关系</h2><svg class="kgraph" viewBox="0 0 420 260" role="img" aria-label="知识关系图">${pos.map((p) => `<line x1="${center.x}" y1="${center.y}" x2="${p.x}" y2="${p.y}" stroke="#8a5a9e" stroke-width="1.5"/><text x="${(center.x + p.x) / 2}" y="${(center.y + p.y) / 2 - 4}" font-size="10" fill="#6c6f5f" text-anchor="middle">${h(g.edges.find((e) => e.to === p.n.id)?.rel || "")}</text>`).join("")}<circle cx="${center.x}" cy="${center.y}" r="34" fill="#2f6f4f"/><text x="${center.x}" y="${center.y}" fill="#fff" font-size="13" text-anchor="middle">${h(s.cn)}</text>${pos.map((p) => `<a href="#ke/${encodeURIComponent(p.n.id)}"><circle cx="${p.x}" cy="${p.y}" r="26" fill="#f3ede3" stroke="#8a5a9e"/><text x="${p.x}" y="${p.y}" font-size="11" fill="#22372a" text-anchor="middle">${h(p.n.name)}</text></a>`).join("")}</svg><p class="hint">节点与关系均来自数据库 knowledge_relation 表。</p></section>`;
    }
  } catch (e) {
    // 无关系时静默
  }
  try {
    const st = await api("/samples/stats");
    const mine = (st.bySpecies || []).filter((x) => x.species_id === s.id);
    const imgCount = mine.filter((x) => x.media_type === "IMAGE").reduce((a, x) => a + x.qty, 0);
    const audCount = mine.filter((x) => x.media_type === "AUDIO").reduce((a, x) => a + x.qty, 0);
    const samples = await api(`/samples?species=${encodeURIComponent(s.id)}&offset=0`);
    sampleBlock = `<section class="panel mt"><div class="section-head"><h2>物种样本</h2><span class="tag">图像 ${imgCount} · 音频 ${audCount}</span></div>${samples.items.length ? `<div class="sample-grid2">${samples.items.map((x) => x.has_file ? (x.media_type === "AUDIO" ? `<audio controls src="/api/samples/${h(x.id)}/file"></audio>` : `<img class="sample-thumb" src="/api/samples/${h(x.id)}/file" alt="样本" loading="lazy">`) : `<span class="tag">无文件</span>`).join("")}</div>` : '<p class="hint">该物种暂无样本。</p>'}</section>`;
  } catch (e) {
    // 无样本时静默
  }
  return (
    back("atlas", "物种图鉴") +
    `<div class="layout2"><div><img class="species-cover" src="${h(s.photo)}" alt="${h(s.cn)}"><p class="caption">${h(s.credit)} · <a href="${h(s.photo_source)}" target="_blank" rel="noreferrer">照片来源</a></p></div><div class="pile"><div class="panel"><span class="tag">${h(s.kind)} · ${h(s.family)}</span><h1 class="page-title mt">${h(s.cn)}</h1><p class="latin">${h(s.latin)}</p><h3 class="mt">辨认线索</h3><p>${h(s.clue)}</p><h3 class="mt">常见环境</h3><p>${h(s.habitat)}</p><div class="actions"><button class="btn primary" data-act="upload" data-id="${h(s.id)}">${ico("scan")}用这张照片识别</button><button class="btn" data-act="fav-toggle" data-id="${h(s.id)}">${fav ? "已收藏" : "收藏"}</button><button class="btn" data-act="sample-upload" data-id="${h(s.id)}">${ico("upload")}上传样本</button><a class="btn" href="${h(s.source)}" target="_blank" rel="noreferrer">物种资料 ${ico("diag")}</a></div></div>${graphBlock}${sampleBlock}</div></div>`
  );
}

// 知识实体关联物种列表（点图谱节点跳转到这里）
async function knowledgeEntityPage(id) {
  const items = await api("/knowledge/entity/" + encodeURIComponent(id) + "/species");
  const name = items.length ? items[0].rel_type : "";
  return (
    back("atlas", "物种图鉴") +
    title("关联物种", `该知识实体共关联 ${items.length} 个物种。`) +
    `<div class="atlas-grid">${items.map((x) => tile(x)).join("") || '<p class="empty">暂无关联物种。</p>'}</div>`
  );
}

// —— 张悦文负责：我的收藏页 ——
async function favoritesPage() {
  if (!state.user) return title("我的收藏") + gate("登录后查看收藏的物种", ["observer"]);
  const items = await api("/favorites");
  return (
    title("我的收藏", `共 ${items.length} 个物种，点卡片回到物种详情页。`) +
    (items.length
      ? `<div class="atlas-grid">${items.map((s) => tile(s)).join("")}</div>`
      : `<div class="empty">${flowIcon("leaf")}<b>还没有收藏，去图鉴逛逛</b><p>在物种详情页点“收藏”，喜欢的物种就会出现在这里。</p><a class="btn" href="#atlas">去物种图鉴</a></div>`)
  );
}

// —— 岳家齐负责：智能问答页 ——
async function qaPage() {
    if (!state.user) {
    return title("知道 · 智能问答", "野生动植物知识服务") + gate("请先登录，再使用智能问答", ["observer"]);
  }
  const history = await api("/chat/history");
  return (
    title("知道 · 智能问答", "关于野生动植物、观察记录和平台操作，有问题可以问。") +
    `<section class="panel"><h2>有什么可以帮你？</h2><p class="hint">系统根据平台知识库（关键词匹配）为你回答；找不到答案会提示知识范围。</p>
    <form id="qa-form" class="form-stack"><label class="field">输入问题<textarea name="question" required maxlength="200" placeholder="例如：如何提交有效的野外观察记录？"></textarea></label><button class="btn primary" type="submit">提问</button></form></section>
    <section class="panel mt"><h2>回答区域</h2>${state.qaAnswer ? `<p>${h(state.qaAnswer.answer)}</p><p class="hint">回答方式：${h(state.qaAnswer.mode)}${state.qaAnswer.ref ? " · 来源：" + h(state.qaAnswer.ref) : ""}</p><button class="btn small mt" data-act="qa-to-expert">${ico("upload")} 继续请教专家</button>` : '<p class="hint">你提出的问题及回答将在这里显示。</p>'}</section>
    <section class="panel mt"><h2>最近问答记录</h2><div class="qa-history">${history.length ? history.map((item) => `<div class="entry-row"><div class="names"><strong>${h(item.question)}</strong><small>${h(item.created_at)}</small><p>${h(item.answer)}</p></div></div>`).join("") : '<p class="hint">暂无问答历史。</p>'}</div></section>`
  );
}
function pathTo(nodes, id) {
  for (const n of nodes) {
    if (n.id === id) return [n];
    const sub = pathTo(n.children || [], id);
    if (sub) return [n, ...sub];
  }
  return null;
}
function findTaxonFirst(nodes, q) {
  for (const n of nodes) {
    if ((n.name + " " + n.latin).toLowerCase().includes(q)) return n;
    const f = findTaxonFirst(n.children || [], q);
    if (f) return f;
  }
  return null;
}
function taxNode(n, depth) {
  const kids = n.children || [];
  const open = state.taxonOpen.has(n.id);
  const sel = state.taxonSel === n.id;
  const leaf = !kids.length;
  return `<div class="taxo-item ${sel ? "sel" : ""}" style="--depth:${depth}">
  <div class="taxo-row"><button class="taxo-caret ${open ? "open" : ""} ${leaf ? "ghost" : ""}" data-act="taxon-toggle" data-id="${h(n.id)}" aria-label="展开或收起" ${leaf ? "disabled" : ""}>${ico("chev")}</button>
  <button class="taxo-name" data-act="taxon-pick" data-id="${h(n.id)}"><span class="nm"><b>${h(n.name)}</b><i>${h(n.latin)}</i></span><span class="tag">${h(n.rank)} · ${n.count} 种</span></button></div>
  ${open ? kids.map((k) => taxNode(k, depth + 1)).join("") : ""}</div>`;
}
function taxonBread(path) {
  return `<div class="crumb">${path
    .map((n, i) =>
      i === path.length - 1
        ? `<span class="cur"><b>${h(n.name)}</b><i>${h(n.latin)}</i></span>`
        : `<button data-act="taxon-pick" data-id="${h(n.id)}">${h(n.name)}</button>`,
    )
    .join('<span class="sep">/</span>')}</div>`;
}
async function taxonomyPage() {
  if (!state.taxonTree) state.taxonTree = await api("/taxon");
  let main = "";
  if (state.taxonSel) {
    const path = pathTo(state.taxonTree, state.taxonSel) || [];
    let list = [];
    try {
      list = await api(`/species?taxon=${encodeURIComponent(state.taxonSel)}&limit=80`);
    } catch {
      list = [];
    }
    const node = path[path.length - 1];
    main = `${taxonBread(path)}
      <div class="taxo-summary">${h(node?.name || "")} 下收录 <b>${list.length}</b> 种${node ? ` · ${h(node.rank)} · ${h(node.latin)}` : ""}</div>
      <div class="atlas-grid">${list.map((x) => tile(x)).join("")}</div>${list.length ? "" : '<p class="empty">该分类下暂无物种档案。</p>'}`;
  } else {
    main = `<div class="taxo-summary">共收录 <b>${state.catalog.length}</b> 种。点击左侧分类节点按“界—门—纲—目—科—属—种”浏览，点击种级节点查看物种档案。</div><div class="atlas-grid">${state.catalog.map((x) => tile(x)).join("")}</div>`;
  }
  return (
    title("分类目录", "生物分类目录来自数据库 taxon 表，物种经 Species ID 关联到种级叶节点。") +
    `<div class="taxo-wrap"><aside class="taxo-tree"><div class="taxo-tools"><label class="search">${ico("search")}<input id="taxon-search" type="search" placeholder="搜索分类名或学名" aria-label="搜索分类"></label><button class="iconbtn tree-close" data-act="taxon-close" aria-label="收起分类目录">${ico("x")}</button></div><div class="taxo-scroll">${state.taxonTree.map((n) => taxNode(n, 0)).join("")}</div></aside><div class="taxo-main">${main}</div></div>
    <button class="tree-fab" data-act="taxon-open">${ico("folder")} 打开分类目录</button>`
  );
}
function updateTaxonSearch(input) {
  const q = input.value.trim().toLowerCase();
  if (!q) return;
  const hit = findTaxonFirst(state.taxonTree, q);
  if (!hit) {
    toast("没有匹配的分类节点");
    return;
  }
  const path = pathTo(state.taxonTree, hit.id) || [];
  for (const n of path) if (n.id !== hit.id) state.taxonOpen.add(n.id);
  state.taxonSel = hit.id;
  void render();
}
function trialResult(d) {
  return `<div class="trial-result"><div class="section-head"><h2>识别结果</h2><span class="tag">${h(d.model)}</span></div>${d.uncertain ? '<div class="notice">模型对这张照片不太确定，可能超出图鉴范围。登录后可保存观察并请专家复核。</div>' : ""}<div class="mt">${d.candidates.map((c) => `<a class="cand" href="#species/${c.id}"><img src="${h(c.photo)}" alt=""><span class="names"><strong>${h(c.cn)}</strong><small class="latin">${h(c.latin)}</small></span><span class="score">${Number(c.similarity).toFixed(3)}</span></a>`).join("")}</div><p class="hint mt">游客试用仅展示候选，不写入任何业务数据。登录后可把结果保存为观察记录并申请专家复核。</p><div class="actions"><button class="btn" data-act="close">关闭</button><button class="btn primary" data-act="account">登录后保存</button></div></div>`;
}
function expertApply() {
  modal(
    "申请成为鉴定专家",
    `<p class="hint">提交后由管理员审核专业方向与证明材料，审核通过后你的账号将获得专家权限。</p><form class="form-stack" id="expert-apply-form"><label class="field">专业方向<select name="direction"><option>植物分类</option><option>鸟类</option><option>昆虫</option><option>哺乳动物</option><option>两栖爬行</option></select></label><label class="field">专业经历或证明材料说明<textarea name="intro" required maxlength="600" placeholder="例如：参加过大创鸟类调查，可提供观测记录与照片……"></textarea></label><button class="btn primary" type="submit">提交申请</button></form>`,
  );
}
const chartColors = ["#2f6f4f", "#c77d33", "#4f6fae", "#8a5a9e", "#b45555", "#5f9ea0"];
function barChart(items) {
  const max = Math.max(1, ...items.map((i) => i.qty));
  const W = 480,
    H = 170,
    pad = 26,
    gap = 10;
  const bw = Math.min(64, (W - pad * 2 - gap * (items.length - 1)) / Math.max(1, items.length));
  let bars = "";
  items.forEach((it, i) => {
    const hh = Math.max(2, ((it.qty / max) * (H - 46)).toFixed(1));
    const x = pad + i * (bw + gap);
    bars += `<rect x="${x}" y="${H - 24 - hh}" width="${bw}" height="${hh}" rx="4" fill="${chartColors[i % chartColors.length]}"><title>${h(it.label)} ${it.qty}</title></rect><text x="${x + bw / 2}" y="${H - 4}" class="axis">${h(it.label)} ${it.qty}</text>`;
  });
  return `<svg class="chart" viewBox="0 0 ${W} ${H}" role="img" aria-label="柱状图">${bars}</svg>`;
}
function donutChart(items) {
  const total = Math.max(1, items.reduce((s, i) => s + i.qty, 0));
  const R = 58,
    C = 2 * Math.PI * R;
  let offset = 0,
    segs = "";
  items.forEach((it, i) => {
    const frac = it.qty / total;
    segs += `<circle cx="90" cy="90" r="${R}" fill="none" stroke="${chartColors[i % chartColors.length]}" stroke-width="26" pathLength="100" stroke-dasharray="${(frac * 100).toFixed(2)} ${(100 - frac * 100).toFixed(2)}" stroke-dashoffset="${(-offset * 100).toFixed(2)}"><title>${h(it.label)} ${it.qty}</title></circle>`;
    offset += frac;
  });
  const legend = items
    .map(
      (it, i) =>
        `<span class="lg"><i style="background:${chartColors[i % chartColors.length]}"></i>${h(it.label)} · ${it.qty}</span>`,
    )
    .join("");
  return `<div class="donut"><svg viewBox="0 0 180 180" role="img" aria-label="环形图">${segs}<text x="90" y="86" class="donut-num">${total}</text><text x="90" y="104" class="donut-cap">共 ${items.reduce((s, i) => s + i.qty, 0)}</text></svg><div class="legend">${legend}</div></div>`;
}
function lineChart(points) {
  const W = 480,
    H = 160,
    pad = 30;
  const max = Math.max(1, ...points.map((p) => p.qty));
  const step = (W - pad * 2) / Math.max(1, points.length - 1);
  const xy = points.map((p, i) => [pad + i * step, H - 24 - (p.qty / max) * (H - 50)]);
  const path = xy.map(([x, y], i) => `${i ? "L" : "M"}${x.toFixed(1)} ${y.toFixed(1)}`).join(" ");
  const dots = xy.map(([x, y], i) => `<circle cx="${x.toFixed(1)}" cy="${y.toFixed(1)}" r="3.5" fill="#2f6f4f"><title>${points[i].day} ${points[i].qty}</title></circle>`).join("");
  const labels = points
    .map(
      (p, i) =>
        `<text x="${(pad + i * step).toFixed(1)}" y="${H - 4}" class="axis">${h(String(p.day).slice(5))}</text>`,
    )
    .join("");
  return `<svg class="chart" viewBox="0 0 ${W} ${H}" role="img" aria-label="折线图"><path d="${path}" fill="none" stroke="#2f6f4f" stroke-width="2.5"/>${dots}${labels}</svg>`;
}
function adminMap(d, sel) {
  const pts = d.points || [];
  if (!pts.length) return '<p class="empty">暂无带坐标的作业区点位。</p>';
  const lats = pts.map((p) => p.lat),
    lngs = pts.map((p) => p.lng);
  let minLat = Math.min(...lats),
    maxLat = Math.max(...lats),
    minLng = Math.min(...lngs),
    maxLng = Math.max(...lngs);
  if (maxLat - minLat < 0.002) {
    minLat -= 0.001;
    maxLat += 0.001;
  }
  if (maxLng - minLng < 0.002) {
    minLng -= 0.001;
    maxLng += 0.001;
  }
  const W = 640,
    H = 340,
    pad = 40;
  const x = (lng) => pad + ((lng - minLng) / (maxLng - minLng)) * (W - pad * 2);
  const y = (lat) => pad + ((maxLat - lat) / (maxLat - minLat)) * (H - pad * 2);
  const byTask = {};
  for (const p of pts) (byTask[p.task_id] ||= []).push(p);
  const titles = {};
  for (const a of d.areas || []) titles[a.task_id] = a.title;
  const pal = ["#2f6f4f", "#c77d33", "#4f6fae", "#8a5a9e"];
  let markers = "",
    labels = "",
    i = 0;
  for (const [tid, list] of Object.entries(byTask)) {
    const color = pal[i++ % pal.length];
    list.forEach((p, j) => {
      const fill = { VERIFIED: "#2f8f5f", EXCEPTION: "#d99a3e", APPROVED: "#4f6fae" }[p.result_code] || color;
      const cx = x(p.lat ? p.lng : 0),
        cy = y(p.lat);
      markers += `<circle class="${sel === tid ? "hit" : ""}" cx="${cx.toFixed(1)}" cy="${cy.toFixed(1)}" r="7" fill="${fill}" stroke="#fff" stroke-width="2" data-act="area-pick" data-id="${h(tid)}"><title>${h(p.label)}（${h(states[p.result_code] || "未采集")}）</title></circle>`;
      if (j === 0)
        labels += `<text class="map-label ${sel === tid ? "hit" : ""}" x="${(cx + 8).toFixed(1)}" y="${(cy - 8).toFixed(1)}" data-act="area-pick" data-id="${h(tid)}">${h(titles[tid] || "")}</text>`;
    });
  }
  return `<svg class="map" viewBox="0 0 ${W} ${H}" role="img" aria-label="作业区点位地图">${labels}${markers}</svg>`;
}
function areaPanel(d, id) {
  const t = (d.areas || []).find((a) => a.task_id === id);
  if (!t) return "";
  const pts = (d.points || []).filter((p) => p.task_id === id);
  return `<div class="area-detail"><div class="section-head"><h3>${h(t.title)}</h3>${badge(t.state_code)}</div><p class="hint">${h(t.area_name)} · 计划点 ${t.point_count} 个 · 已采集 ${t.visit_count} 个 · <a href="#task/${h(t.task_id)}">进入任务详情</a></p><div class="area-table">${pts.map((p) => `<div class="area-row"><span>${h(p.label)}</span><span class="mono">${Number(p.lng).toFixed(6)}, ${Number(p.lat).toFixed(6)}</span><span class="tag">${p.source_type ? h(states[p.source_type] || p.source_type) : "未采集"}</span><span class="tag ${["EXCEPTION", "RETURNED"].includes(p.result_code) ? "warn" : ""}">${p.result_code ? h(states[p.result_code] || p.result_code) : "—"}</span></div>`).join("")}</div></div>`;
}
// —— 毛熙正负责：社区页（社区动态 + 专家问答两个页签） ——
const postCats = { NOTE: "观察笔记", SCIENCE: "科普分享", IDENTIFY: "求鉴定" };
const qStates = { OPEN: "待分配", ASSIGNED: "已分派", REPLIED: "已答复", CLOSED: "已关闭" };
async function communityPage() {
  const tab = pathNow().split("/")[1] || "posts";
  if (tab === "questions") return questionList();
  const data = await api(`/posts?offset=${state.offset}`);
  const cat = state.commCat || "";
  const items = cat ? data.items.filter((p) => p.category === cat) : data.items;
  return (
    title("社区", "分享观察笔记与科普内容；发布内容审核通过后公开。", `<button class="btn primary" data-act="new-post">${ico("upload")}发布分享</button>`) +
    `<div class="chips">${["", "NOTE", "SCIENCE", "IDENTIFY"].map((k) => `<button data-act="comm-cat" data-val="${k}" class="chip ${cat === k ? "on" : ""}">${k ? postCats[k] : "全部"}</button>`).join("")}<a class="chip" href="#community/questions">专家问答</a></div>
    <div class="post-list">${items.map((p) => `<a class="post-card" href="#post/${p.id}"><span class="tag">${h(postCats[p.category] || p.category)}</span><h2>${h(p.title)}</h2><p>${h(p.body.slice(0, 120))}…</p><small>${h(p.author)} · ${h(p.created)} · 赞 ${p.likes} · 评论 ${p.comments}</small></a>`).join("") || '<p class="empty">还没有公开的分享。</p>'}</div>
    ${state.user ? `<div class="subbar"><a class="textlink" href="#community/mine">我的发布</a><a class="textlink" href="#community/questions">专家问答</a></div>` : ""}`
  );
}
async function myPostsPage() {
  if (!state.user) return title("我的发布") + gate("登录后查看自己的帖子", ["observer"]);
  const items = await api("/my/posts");
  return (
    title("我的发布", "含草稿、待审核与被退回的内容。") +
    `<div class="post-list">${items.map((p) => `<a class="post-card" href="#post/${p.id}"><span class="tag ${p.state_code === "REJECTED" ? "warn" : ""}">${h({ PENDING: "待审核", PUBLISHED: "已发布", REJECTED: "已退回", REMOVED: "已下架", DRAFT: "草稿" }[p.state_code] || p.state_code)}</span><h2>${h(p.title || "未命名草稿")}</h2>${p.review_note ? `<p class="hint">审核意见：${h(p.review_note)}</p>` : ""}<small>${h(p.created)}</small></a>`).join("") || '<p class="empty">还没有帖子或草稿。</p>'}</div>`
  );
}
async function postDetail(id) {
  const p = await api("/posts/" + encodeURIComponent(id));
  const image = p.has_image ? `<img class="post-img" src="/api/posts/${h(p.id)}/image" alt="帖子图片">` : "";
  if (p.state_code === "DRAFT") {
    return (
      back("community/mine", "我的发布") +
      title(p.title || "未命名草稿", `草稿 · ${postCats[p.category] || ""}`) +
      `<section class="panel"><p>${h(p.body || "还没有正文。")}</p>${image}
        <div class="actions"><button class="btn primary" data-act="edit-post-draft" data-id="${h(p.id)}">继续编辑</button></div>
      </section>`
    );
  }
  return (
    back("community", "社区") +
    title(p.title, `${h(p.author)} · ${h(p.created)} · ${h(postCats[p.category] || p.category)}`) +
    `<section class="panel"><p>${h(p.body)}</p>${image}<div class="actions"><button class="btn small" data-act="post-like" data-id="${h(p.id)}">${p.liked ? "已赞" : "点赞"} · ${p.likes}</button>${!p.mine ? '<button class="btn small" data-act="post-report" data-id="' + h(p.id) + '">举报</button>' : ""}</div></section>
    <section class="panel mt"><h2>评论（${p.comments.length}）</h2>${state.user ? `<form id="comment-form" data-id="${h(p.id)}" class="form-stack"><label class="field">写下评论<textarea name="body" required maxlength="1000"></textarea></label><button class="btn small">发表评论</button></form>` : '<p class="hint">登录后可评论。</p>'}<ol class="timeline">${p.comments.map((c) => `<li><b>${h(c.author)}</b> <small>${h(c.created)}</small><p>${h(c.body)}</p></li>`).join("") || "<li>还没有评论。</li>"}</ol></section>`
  );
}
function newPostModal(draft = null) {
  const categories = Object.entries(postCats)
    .map(([value, label]) => `<option value="${value}"${draft?.category === value ? " selected" : ""}>${label}</option>`)
    .join("");
  modal(
    draft ? "编辑草稿" : "发布分享",
    `<form id="new-post-form" class="form-stack" data-id="${h(draft?.id || "")}">
      <label class="field">分类<select name="category">${categories}</select></label>
      <label class="field">标题<input name="title" required maxlength="200" value="${h(draft?.title || "")}"></label>
      <label class="field">正文<textarea name="body" required maxlength="4000">${h(draft?.body || "")}</textarea></label>
      <label class="field">配图（选填）<input type="file" name="file" accept="image/jpeg,image/png"></label>
      ${draft?.has_image ? '<p class="hint">已保存配图。选择新图片可替换。</p>' : ""}
      <p class="hint">草稿仅自己可见。提交后进入待审核，审核通过后公开。</p>
      <div class="actions">
        <button class="btn primary" type="submit" value="publish">提交审核</button>
        <button class="btn" type="submit" value="draft" formnovalidate>存为草稿</button>
      </div>
    </form>`,
  );
}
// —— 毛熙正负责：专家问答列表页 ——
async function questionList() {
  const data = await api("/questions");
  const mine = state.user?.id;
  const isExpert = state.user?.role === "EXPERT";
  const isAdmin = state.user?.role === "ADMIN";
  const items = data.items;
  return (
    title("专家问答", "向专家提问，或回答分派给你的问题。", state.user ? `<button class="btn primary" data-act="new-question">${ico("upload")}我要提问</button>` : "") +
    `<div class="chips"><a class="chip" href="#community/posts">社区动态</a></div>
    <div class="post-list">${items.map((q) => `<a class="post-card" href="#question/${q.id}"><span class="tag">${h(qStates[q.state_code] || q.state_code)}</span>${isAdmin ? `<span class="tag">${q.expert ? h(q.expert) : "未指定专家"}</span>` : ""}<h2>${h(q.title)}</h2><small>${h(q.asker)} · ${h(q.created)}${q.public_flag ? " · 已公开" : ""}</small></a>`).join("") || '<p class="empty">还没有问题。</p>'}</div>`
  );
}
async function questionDetail(id) {
  const q = await api("/questions/" + encodeURIComponent(id));
  const mine = state.user?.id === q.asker_id;
  const assigned = state.user?.id === q.expert_id;
  const isAdmin = state.user?.role === "ADMIN";
  let actions = "";
  if (isAdmin && ["OPEN", "ASSIGNED"].includes(q.state_code))
    actions = `<form id="assign-form" data-id="${h(q.id)}" class="form-stack"><label class="field">分派给专家<select name="expertId"><option value="expert">周老师（演示专家）</option></select></label><button class="btn primary">分派</button></form>`;
  if (assigned && ["ASSIGNED", "REPLIED"].includes(q.state_code))
    actions = `<form id="qreply-form" data-id="${h(q.id)}" class="form-stack"><label class="field">答复内容<textarea name="body" required maxlength="2000"></textarea></label><button class="btn primary">提交答复</button></form>`;
  if (mine && q.state_code === "REPLIED")
    actions = `<form id="qclose-form" data-id="${h(q.id)}" class="form-stack"><label class="checkline"><input type="checkbox" name="publicFlag"> 公开这条问答（帮助其他人）</label><button class="btn primary">确认解决并关闭</button></form>`;
  return (
    back("community/questions", "专家问答") +
    title(q.title, `${h(q.asker)} · ${h(q.created)} · ${h(qStates[q.state_code] || q.state_code)}${q.expert ? " · 专家：" + h(q.expert) : ""}`) +
    `<section class="panel"><p>${h(q.body)}</p></section>
    <section class="panel mt"><h2>专家答复</h2><ol class="timeline">${q.replies.map((rp) => `<li><b>${h(rp.author)}</b> <small>${h(rp.created)}</small><p>${h(rp.body)}</p></li>`).join("") || "<li>还没有答复。</li>"}</ol>${actions ? `<div class="mt">${actions}</div>` : ""}</section>`
  );
}
function newQuestionModal() {
  modal(
    "向专家提问",
    `<form id="new-question-form" class="form-stack"><label class="field">标题<input name="title" required maxlength="200" placeholder="例如：如何区分喜鹊和灰喜鹊？"></label><label class="field">问题背景<textarea name="body" required maxlength="2000" placeholder="描述你观察到的细节、时间地点，方便专家判断。"></textarea></label><p class="hint">提交后由管理员分派专家，答复会以站内通知提醒你。</p><button class="btn primary">提交问题</button></form>`,
  );
}
// —— 岳家齐：问答答案区「继续请教专家」弹窗（自动带入原问题与系统回答） ——
function qaToExpertModal() {
  const qa = state.qaAnswer || {};
  modal(
    "继续请教专家",
    `<form id="qa-to-expert-form" class="form-stack">
      <label class="field">问题<input name="question" required maxlength="500" value="${h(qa.question || "")}"></label>
      <label class="field">系统回答<textarea name="answer" readonly maxlength="2000">${h(qa.answer || "")}</textarea></label>
      <label class="field">补充说明<textarea name="note" maxlength="1000" placeholder="补充观察到的细节、时间地点，方便专家判断（可留空）。"></textarea></label>
      <p class="hint">提交后由管理员分派专家，答复会以站内通知提醒你。</p>
      <button class="btn primary">提交给专家</button>
    </form>`,
  );
}
// —— 刘子健负责：知音页（声音上传/播放/模拟辨识） ——
async function soundPage() {
  if (!state.user) return title("知音") + gate("登录后使用声音辨识", ["observer"]);
  const tasks = await api("/sound/tasks");
  return (
    title("知音 · 声音辨识", "上传 WAV/MP3 或选演示音频，提交后返回候选鸟类与辨识说明（模拟接口，已标注）。") +
    `<section class="panel"><h2>上传声音</h2><form id="sound-form" class="form-stack"><label class="field">音频文件<input type="file" name="file" accept="audio/wav,audio/mpeg,audio/webm,.wav,.mp3"></label><div><span class="hint">或者用演示音频</span><div class="chips">${["bird-1", "bird-2", "bird-3"].map((k) => `<button type="button" class="chip" data-act="sound-pick" data-id="${k}">${k}</button>`).join("")}</div></div><audio id="sound-preview" controls class="mt" hidden></audio><button class="btn primary" type="submit">${ico("scan")}提交辨识</button></form></section>
    <section class="panel mt"><h2>辨识历史</h2><div class="selbar"><span class="hint">已选 ${tasks.filter((t) => state.selIds.has(t.id)).length} 条</span><button class="btn small danger" data-act="sound-batch-del" ${tasks.some((t) => state.selIds.has(t.id)) ? "" : "disabled"}>批量删除</button></div><div class="post-list">${tasks.map((t) => `<div class="post-card"><label class="checkline"><input type="checkbox" data-act="sel-one" data-id="${h(t.id)}"></label><small>${h(t.file_name)} · ${h(t.created)}</small><audio controls src="/api/sound/tasks/${h(t.id)}/audio"></audio><button class="btn small" data-act="sound-detail" data-id="${h(t.id)}">查看候选</button></div>`).join("") || '<p class="empty">还没有辨识记录。</p>'}</div></section>`
  );
}

// 提交辨识后和从历史打开时，使用同一个结果弹窗。
function showSoundResult(result) {
  const taskId = h(result.id);
  const candidates = result.candidateList.map((c, i) => `
    <div class="cand">
      <span class="score">${h(c.score)}</span>
      <span class="names"><strong>${i + 1}. ${h(c.name)}</strong><small class="latin">${h(c.latin)}</small><small>${h(c.note)}</small></span>
    </div>`).join("");
  modal(
    "辨识结果",
    `<span class="tag">${h(result.model_name)}</span>
    <audio controls src="/api/sound/tasks/${taskId}/audio" class="mt"></audio>
    <div class="mt">${candidates}</div>
    <div class="actions"><button class="btn primary" data-act="sound-save" data-id="${taskId}">保存为观察记录</button></div>`,
  );
}
// —— 蔡元涵负责：个人资料弹窗 ——
function profileModal() {
  modal(
    "个人资料",
    `<form id="profile-form" class="form-stack"><label class="field">显示姓名<input name="name" maxlength="64" value="${h(state.user?.name || "")}"></label><p class="hint">修改密码（选填，需输入原密码）</p><label class="field">原密码<input type="password" name="oldPassword" autocomplete="current-password"></label><label class="field">新密码（8-100 位）<input type="password" name="newPassword" autocomplete="new-password"></label><button class="btn primary">保存</button></form>`,
  );
}

function credits() {
  return (
    title("图像来源与模型说明") +
    `<section class="panel"><h2>本机识别</h2><p>CLIP ViT-B/32 将实际图像像素和图鉴的英文描述映射到同一空间，按余弦相似度给出前三个候选。库内有 ${state.catalog.length} 种动植物。分数接近、整体相似度较低或画面更像库外对象时，会建议补充材料或专家复核。分数表示匹配程度。</p><p class="caption"><a href="https://github.com/openai/CLIP" target="_blank" rel="noreferrer">OpenAI CLIP</a> · <a href="https://huggingface.co/Xenova/clip-vit-base-patch32" target="_blank" rel="noreferrer">Xenova ONNX 权重</a></p></section><section class="panel mt"><h2>教学样片</h2><p>照片来自 iNaturalist，已缩放用于本地教学展示。各张照片保留各自许可。</p><div class="credit-row"><b>种子特写</b>　Douglas Goldman　<a href="https://www.inaturalist.org/photos/343545534" target="_blank" rel="noreferrer">原图</a>　<a href="https://creativecommons.org/licenses/by-sa/4.0/" target="_blank" rel="noreferrer">CC BY-SA</a></div>${state.catalog.map((s) => `<div class="credit-row"><b>${h(s.cn)}</b>　${h(s.credit)}　<a href="${h(s.photo_source)}" target="_blank" rel="noreferrer">原图</a>　<a href="${licenseURL(s.license)}" target="_blank" rel="noreferrer">${h(s.license.toUpperCase())}</a></div>`).join("")}</section>`
  );
}
function licenseURL(code) {
  return code === "cc0"
    ? "https://creativecommons.org/publicdomain/zero/1.0/"
    : `https://creativecommons.org/licenses/${encodeURIComponent(String(code).replace("cc-", ""))}/4.0/`;
}
// —— 蔡元涵负责：演示登录 / 切换身份弹窗 ——
function roles() {
  modal(
    "切换演示身份",
    `<p class="hint">演示角色可以由你一人切换。专家意见由当前操作人填写，保存在本机。</p><div class="role-list">${Object.entries(
      roleData,
    )
      .map(
        ([key, v]) =>
          `<button class="role-card" data-act="switch" data-role="${key}"><span class="avatar">${h(v[0][0])}</span><span><b>${h(v[1])} · ${h(v[0])}</b><small>${h(v[2])}</small></span>${ico("arrow")}</button>`,
      )
      .join(
        "",
      )}</div><div class="actions"><button class="btn small" data-act="account">使用个人账号</button>${state.user ? '<button class="btn small" data-act="profile">个人资料</button>' : ""}${state.user?.role === "OBSERVER" ? '<button class="btn small" data-act="expert-apply">申请成为专家</button>' : ""}${state.user ? '<button class="btn small" data-act="logout">退出登录</button>' : ""}${state.user?.role === "ADMIN" ? '<a class="btn small" href="#admin" data-act="close">统计与日志</a>' : ""}</div>`,
  );
}
// —— 蔡元涵负责：一键切换演示账号 ——
async function switchRole(key, target) {
  if (!roleData[key]) return;
  await post("/session/login", { username: key, password: "SenZhi2026!" });
  await refresh();
  closeModal();
  toast(`当前身份为${roleData[key][1]}`);
  const next = target || pathNow();
  if (next.startsWith("obs/") && !target) go(key === "expert" ? "expert" : "records");
  else go(next);
}
// —— 蔡元涵负责：登录 / 注册表单 ——
function accountForm(signup = false) {
  modal(
    signup ? "注册观察账号" : "登录个人账号",
    `<form class="form-stack" id="account-form" data-signup="${signup}"><label class="field">账号<input name="username" autocomplete="username" required maxlength="32"></label>${signup ? '<label class="field">显示姓名<input name="name" required maxlength="64"></label>' : ""}<label class="field">密码<input type="password" name="password" required ${signup ? 'minlength="8" autocomplete="new-password"' : 'autocomplete="current-password"'}></label><button class="btn primary" type="submit">${signup ? "注册并登录" : "登录"}</button></form><button class="textlink mt" data-act="account" data-signup="${!signup}">${signup ? "已有账号，去登录" : "注册个人观察账号"}</button>`,
  );
}
const seedSample = "seed-closeup";
let chosenFile = null,
  chosenSample = "",
  tempUrl = "";
function dropFile(file) {
  if (!file) return;
  if (!/image\/(jpeg|png)/i.test(file.type) && !/\.(jpe?g|png)$/i.test(file.name)) {
    errorUI(new Error("请选择 JPG 或 PNG 照片"));
    return;
  }
  if (file.size > 10 * 1024 * 1024) {
    errorUI(new Error("照片超过 10 MB"));
    return;
  }
  chosenFile = file;
  chosenSample = "";
  if (tempUrl) URL.revokeObjectURL(tempUrl);
  tempUrl = URL.createObjectURL(file);
  updatePick();
}
function updatePick() {
  const src = chosenFile
    ? tempUrl
    : chosenSample === seedSample
      ? "/challenge/seed.jpg"
      : lookup(chosenSample)?.photo;
  const view = $("#drop-view");
  if (!view) return;
  view.innerHTML = src
    ? `<img src="${h(src)}" alt="待识别照片"><small>点击更换照片</small>`
    : `${ico("camera")}<strong>点击选择，或拖入照片</strong><small>JPG / PNG，最大 10 MB</small>`;
  document
    .querySelectorAll(".pick-samples button")
    .forEach((button) => button.classList.toggle("on", button.dataset.id === chosenSample));
}
function upload(id = "") {
  chosenSample = id;
  chosenFile = null;
  if (tempUrl) {
    URL.revokeObjectURL(tempUrl);
    tempUrl = "";
  }
  const observationFields = state.user
    ? `<label class="field">任务类型<select name="taskType" aria-describedby="task-type-hint">
        ${Object.entries(taskTypeLabels).map(([value, label]) => `<option value="${value}">${label}</option>`).join("")}
      </select></label>
      <p class="hint" id="task-type-hint">当前各任务类型共用本地 CLIP 物种候选。</p>
      <label class="field">观察说明（选填）<textarea name="note" maxlength="1200" placeholder="在哪里看到的？有什么特征？"></textarea></label>`
    : "";
  modal(
    "识别自然照片",
    `<form id="upload-form" class="form-stack"><label class="drop" id="drop"><span id="drop-view"></span><input id="photo-file" type="file" accept="image/jpeg,image/png" aria-label="选择照片"></label><div><span class="hint">或者用公开样片试试</span><div class="pick-samples">${["kingfisher", "ginkgo", "lotus", "hoopoe"].map((k) => `<button type="button" data-act="pick" data-id="${k}"><img src="${lookup(k).photo}" alt="">${h(lookup(k).cn)}</button>`).join("")}<button type="button" data-act="pick" data-id="seed-closeup"><img src="/challenge/seed.jpg" alt="">种子特写</button></div></div>${observationFields}<button class="btn primary" type="submit">${ico("scan")}${state.user ? "开始识别" : "试用识别（不保存）"}</button><p class="hint" id="infer-hint">${state.user ? "照片在本机识别，结果会存入当前账号的观察手记。" : "游客试用仅在本机计算候选，不写入任何业务数据；登录后可保存观察并请专家复核。"}</p></form>`,
  );
  updatePick();
  const drop = $("#drop");
  drop.ondragover = (e) => {
    e.preventDefault();
    drop.classList.add("drag");
  };
  drop.ondragleave = () => drop.classList.remove("drag");
  drop.ondrop = (e) => {
    e.preventDefault();
    drop.classList.remove("drag");
    dropFile(e.dataTransfer.files[0]);
  };
  $("#photo-file").onchange = (e) => dropFile(e.target.files[0]);
}
async function submitUpload(form) {
  const file = chosenFile;
  const sample = chosenSample;
  const note = form.elements.note?.value || "";
  const taskType = form.elements.taskType?.value || "GENERAL";
  if (!file && !sample) throw Error("请先选择一张照片或样图");
  $("#infer-hint").textContent = "正在本机分析照片…";
  const fd = new FormData();
  if (file) {
    fd.append("file", file);
  } else if (sample === seedSample) {
    const response = await fetch("/challenge/seed.jpg");
    if (!response.ok) throw Error("读取种子样片失败，请重新选择");
    fd.append("file", await response.blob(), "现场试传.jpg");
  } else {
    fd.append("sample", sample);
  }
  if (!state.user) {
    const d = await api("/try", { method: "POST", body: fd });
    const formEl = $("#upload-form");
    if (formEl) formEl.outerHTML = trialResult(d);
    return;
  }
  fd.append("taskType", taskType);
  fd.append(
    "note",
    note ||
      (sample === seedSample ? "种子特写 · 摄影 Douglas Goldman，CC BY-SA，iNaturalist 照片 343545534。" : ""),
  );
  const o = await api("/observations", { method: "POST", body: fd });
  toast("识别完成，观察已保存");
  if (!$("#dialog").open || form !== $("#upload-form")) return;
  closeModal();
  go("obs/" + o.id);
}
function sampleUpload(speciesId) {
  if (!state.user) {
    toast("请先登录后再上传样本");
    accountForm(false);
    return;
  }
  const s = lookup(speciesId);
  modal(
    "上传物种样本",
    `<form id="sample-upload-form" class="form-stack" data-id="${h(speciesId)}"><p class="hint">为「${h(s ? s.cn : speciesId)}」补充一份图像或音频样本，单个文件不超过 10 MB。</p><input type="hidden" name="species" value="${h(speciesId)}"><div class="two-fields"><label class="field">介质<select name="media"><option value="IMAGE">图像（JPG/PNG）</option><option value="AUDIO">音频（WAV/MP3/WebM）</option></select></label><label class="field">来源<select name="source"><option>识别</option><option>观察</option><option selected>录入</option></select></label></div><label class="field">文件<input type="file" name="file" required accept="image/jpeg,image/png,audio/wav,audio/mpeg,audio/webm"></label><button class="btn primary" type="submit">${ico("upload")}上传样本</button></form>`,
  );
}
async function recordList(queue) {
  if (!state.user || (queue && state.user.role !== "EXPERT"))
    return (
      title(queue ? "专家复核" : "我的观察") +
      gate(queue ? "切换到鉴定专家，查看送给你的观察" : "登录后查看自己的观察", [
        "" + (queue ? "expert" : "observer"),
      ])
    );
  const data = await api(`/observations?queue=${queue}&offset=${state.offset}`);
  const sel = state.selIds;
  const selCount = data.items.filter((o) => sel.has(o.id)).length;
  const allChecked = data.items.length > 0 && data.items.every((o) => sel.has(o.id));
  const selBar = queue
    ? ""
    : `<div class="selbar"><label class="checkline"><input type="checkbox" id="sel-all" ${allChecked ? "checked" : ""} aria-label="全选本页">全选本页</label><span class="hint">已选 ${selCount} 条</span><button class="btn small danger" data-act="batch-del" data-kind="观察记录" data-path="/observations/batch-delete" data-note="删除后记录不再显示，历史复核事件与证据仍保留在数据库中。" ${selCount ? "" : "disabled"}>批量删除</button></div>`;
  return (
    title(
      queue ? "专家复核" : "我的观察",
      queue
        ? "核对照片或录音与候选，留下判断依据，或请观察者补充材料。"
        : "照片或录音、识别候选和专家答复都保存在同一条记录中。",
      queue ? "" : `<button class="btn primary" data-act="upload">${ico("upload")}上传照片</button>`,
    ) +
    (data.items.length
      ? selBar + entries(data.items, queue ? null : sel)
      : `<div class="empty">${flowIcon(queue ? "check" : "book")}<b>${queue ? "暂时没有送来的观察" : "还没有观察记录"}</b><p>${queue ? "观察者可以从任一识别结果发起复核。" : "用一张自己的照片，或从教学样片开始。"}</p><button class="btn" data-act="${queue ? "switch" : "upload"}" ${queue ? 'data-role="observer" data-target="home"' : ""}>${queue ? "切换到观察者" : "选择照片"}</button></div>`) +
    `<div class="subbar"><span class="hint">共 ${data.total} 条</span>${state.offset ? '<button class="chip" data-act="prev">上一页</button>' : ""}${data.total > state.offset + 20 ? '<button class="chip" data-act="next">下一页</button>' : ""}${!queue ? '<a class="textlink" href="/notebook">查看可编辑的 JSP 手记</a><a class="textlink" href="#favorites">我的收藏</a>' : ""}</div>`
  );
}
function observation(o) {
  const owner = state.user?.id === o.owner_id,
    expert = state.user?.role === "EXPERT" && state.user.id === o.expert_id;
  let actions = "";
  if (owner && o.state_code === "SAVED")
    actions = `<form id="request-form" class="form-stack" data-id="${o.id}"><label class="field">想请专家看什么？<textarea name="note" maxlength="1000" placeholder="例如，还需要拍哪个部位才能看得更清楚？"></textarea></label><button class="btn primary" type="submit">请专家复核 ${ico("arrow")}</button></form>`;
  if (owner && o.state_code === "MORE")
    actions = `<form id="supplement-form" class="form-stack" data-id="${o.id}"><label class="field">补充说明<textarea name="note" maxlength="1000" required></textarea></label><label class="field">补充照片（选填）<input type="file" name="file" accept="image/jpeg,image/png"></label><button class="btn primary">发送补充材料</button></form>`;
  if (expert && o.state_code === "PENDING")
    actions = `<form id="reply-form" class="form-stack" data-id="${o.id}"><label class="field">处理方式<select name="action"><option value="CONFIRMED">确认物种</option><option value="MORE">请观察者补材料</option><option value="UNRESOLVED">暂无法确定</option></select></label><label class="field" id="conclusion-field">确认物种<select name="species">${state.catalog.map((s) => `<option ${s.id === o.candidates[0]?.id ? "selected" : ""} value="${s.id}">${h(s.cn)}</option>`).join("")}</select></label><label class="field">鉴定依据或补充要求<textarea name="note" required maxlength="1000" placeholder="说明你根据什么特征判断，或还想看到什么。"></textarea></label><button class="btn primary">提交专家意见</button></form>`;
  let switcher = "";
  if (owner && o.state_code === "PENDING")
    switcher = `<button class="btn" data-act="switch" data-role="expert" data-target="obs/${o.id}">以专家身份处理 ${ico("arrow")}</button>`;
  if (expert && o.owner_id === "observer")
    switcher = `<button class="btn" data-act="switch" data-role="observer" data-target="obs/${o.id}">以观察者身份查看 ${ico("arrow")}</button>`;
  const sample = lookup(o.sample_id);
  const isSound = Boolean(o.sound_task_id);
  const taskTypeLabel = isSound ? "声音辨识" : (taskTypeLabels[o.task_type] ?? taskTypeLabels.GENERAL);
  const media = isSound
    ? `<h2>观察录音</h2><audio controls class="mt" src="/api/sound/observations/${h(o.id)}/audio"></audio>`
    : `<img class="detail-img" src="/api/observations/${o.id}/photo" alt="原始观察照片"><p class="caption">${sample ? `教学样片 · ${h(sample.credit)} · <a href="${h(sample.photo_source)}" target="_blank" rel="noreferrer">原图</a>` : "观察者上传的照片"}${o.original_available ? ' · <a href="/api/observations/' + o.id + '/original">下载原文件</a>' : ""}</p>`;
  const modelLabel = isSound ? o.model_name : "本地 CLIP";
  const scoreHint = isSound
    ? "分值来自知音模拟辨识。"
    : `分数是图像与物种描述的余弦相似度。候选范围为本地图鉴 ${state.catalog.length} 种。`;
  const reviewHint = isSound ? "有疑问可以连同录音发给鉴定专家。" : "有疑问可以连同原图发给鉴定专家。";
  return (
    back(expert ? "expert" : "records", expert ? "专家复核" : "我的观察") +
    title(
      "观察详情",
      `${o.owner_name} · ${o.created}`,
      `<div class="chips"><span class="tag">${h(taskTypeLabel)}</span>${badge(o.state_code)}</div>`,
    ) +
    `<div class="layout2"><div class="pile"><section class="panel">${media}${o.note ? `<h3 class="mt">观察说明</h3><p>${h(o.note)}</p>` : ""}</section><section class="panel"><h2>处理记录</h2><ol class="timeline">${o.events.map((e) => `<li><b>${h(verbs[e.event_type] || e.event_type)}</b> <small>${h(e.actor_name)} · ${h(e.created)}</small><p>${h(e.body)}</p>${e.has_photo ? `<a target="_blank" href="/api/observations/${o.id}/photo?event=${e.id}"><img src="/api/observations/${o.id}/photo?event=${e.id}" alt="补充照片"></a>` : ""}</li>`).join("")}</ol></section></div><div class="pile"><section class="panel"><div class="section-head"><h2>识别候选</h2><span class="tag">${h(modelLabel)}</span></div>${o.uncertain ? '<div class="notice">这张照片可能超出图鉴范围，或几个候选难以区分。建议补拍细节或请专家复核。</div>' : ""}<div>${o.candidates.map((c) => `<a class="cand" href="#species/${c.id}"><img src="${h(c.photo)}" alt=""><span class="names"><strong>${h(c.cn)}</strong><small class="latin">${h(c.latin)}</small></span><span class="score">${Number(c.similarity).toFixed(3)}</span></a>`).join("")}</div><p class="hint">${h(scoreHint)}</p></section><section class="panel"><h2>专家复核</h2>${o.conclusion_name ? `<p>专家确认物种为 <strong>${h(o.conclusion_name)}</strong>。原始模型候选保留在上方。</p>` : `<p>${h({ SAVED: reviewHint, PENDING: "已送达周老师的复核工作台。", MORE: "请根据处理记录里的意见补材料。", UNRESOLVED: "现有证据尚不足以确认到物种。" }[o.state_code] || "")}</p>`}${actions}${switcher ? `<div class="actions">${switcher}</div>` : ""}</section></div></div>`
  );
}
// —— 蔡元涵负责：批量删除确认弹窗（统一组件，各列表共用）——
function confirmBatch(kind, count, note, path, ids) {
  modal(
    "确认批量删除",
    `<p class="hint">即将删除 <b>${count}</b> 条${h(kind)}。${h(note)}</p><p class="hint">服务端将逐项校验角色、数据归属与关联约束，并返回成功与失败明细。</p><div class="actions"><button class="btn" data-act="close">取消</button><button class="btn danger" data-act="do-batch">确认删除</button></div>`,
  );
  const cleanPath = String(path).replace(/^\/api/, "");
  state.pendingBatch = async () => {
    const res = await post(cleanPath, { ids });
    const bad = (res.results || []).find((r) => !r.ok);
    toast(`成功 ${res.okCount} 条${res.failCount ? `，失败 ${res.failCount} 条：${h(bad?.reason || "")}` : ""}`);
    state.selIds.clear();
    closeModal();
    await render();
  };
}
async function notices() {
  if (!state.user) {
    roles();
    return;
  }
  const list = await api("/notices");
  modal(
    "站内通知",
    list.length
      ? `<button class="btn small" data-act="notices-read-all">全部标记已读</button>
        <div class="role-list">${list.map((n) => `<div class="role-card"><button class="role-main" data-act="notice-open" data-id="${n.id}" data-target="obs/${h(n.target_id)}"><span class="tag">${n.is_read ? "已读" : "未读"}</span><span><b>${h(n.body)}</b><small>${h(n.created)}</small></span></button><button class="iconbtn" data-act="notice-del" data-id="${n.id}" aria-label="删除通知">${ico("x")}</button></div>`).join("")}</div>`
      : '<p class="hint">专家答复及补材料提醒会出现在这里。</p>',
  );
}
// —— 蔡元涵负责：系统概览页（统计卡片、专家申请审核、账号管理、物种档案管理、数据库浏览）——
async function admin() {
  if (state.user?.role !== "ADMIN") return title("系统概览") + gate("管理员可查看全局数据", ["admin"]);
  const [d, applies, dbv, acc, pendPosts, reports, qdata, sstats, smp] = await Promise.all([
    api("/admin"),
    api("/admin/applies"),
    api(`/admin/db?table=${encodeURIComponent(state.adminDb)}`),
    api(`/admin/accounts?q=${encodeURIComponent(state.adminAccQ)}&offset=${state.adminAccOffset}`),
    api("/admin/posts"),
    api("/admin/reports"),
    api("/questions"),
    api("/samples/stats"),
    api("/samples?offset=0"),
  ]);
  state.adminSamples = smp.items;
  if (!state.adminArea && d.areas?.length) state.adminArea = d.areas[0].task_id;
  const day = 7;
  const trend = Array.from({ length: day }, (_, i) => {
    const dt = new Date(Date.now() - (day - 1 - i) * 86400000);
    const key = `${dt.getFullYear()}-${String(dt.getMonth() + 1).padStart(2, "0")}-${String(dt.getDate()).padStart(2, "0")}`;
    return { day: key, qty: (d.trend || []).find((t) => t.ds === key)?.qty || 0 };
  });
  return (
    title("系统概览", `统计口径来自本机演示库 · 统计时间 ${h(d.statTime)}`) +
    `<div class="metric-grid">${[
      ["物种档案", `${d.species}<small>动物 ${d.animals} · 植物 ${d.plants}</small>`],
      ["观察记录", `${d.records}<small>待复核 ${d.pending}</small>`],
      ["调查任务", d.tasks],
      ["注册账号", d.accounts],
    ]
      .map((v) => `<div class="panel stat"><small>${v[0]}</small><b>${v[1]}</b></div>`)
      .join("")}</div>
    <div class="chart-row"><section class="panel chart-card"><h2>动物 / 植物占比</h2>${donutChart([{ label: "动物", qty: d.animals }, { label: "植物", qty: d.plants }])}</section><section class="panel chart-card"><h2>观察记录状态分布</h2>${barChart((d.statuses || []).map((s) => ({ label: states[s.state_code] || s.state_code, qty: s.qty })))}</section></div>
    <div class="chart-row"><section class="panel chart-card"><h2>近 7 日新增观察</h2>${lineChart(trend)}</section><section class="panel chart-card"><h2>任务状态</h2>${barChart((d.taskStatuses || []).map((s) => ({ label: states[s.state_code] || s.state_code, qty: s.qty })))}</section></div>
    <section class="panel mt"><h2>作业区点位分布</h2><p class="hint">点位坐标来自数据库 field_point 表（WGS84）。点击点位或名称可联动下方明细。</p>${adminMap(d, state.adminArea)}${areaPanel(d, state.adminArea)}</section>
    <section class="panel mt"><h2>专家申请审核</h2>${applies.length ? applies.map((p) => `<div class="apply-row"><div class="names"><strong>${h(p.display_name)} · ${h(p.direction)}</strong><small>${h(p.intro)}</small><small class="hint">${h(p.created)}${p.review_note ? " · 意见：" + h(p.review_note) : ""}</small></div>${p.state_code === "PENDING" ? `<div class="actions"><button class="btn small" data-act="apply-review" data-id="${p.id}" data-approve="1">通过授权</button><button class="btn small" data-act="apply-review" data-id="${p.id}" data-approve="0">退回</button></div>` : `<span class="tag">${p.state_code === "APPROVED" ? "已授权" : "已退回"}</span>`}</div>`).join("") : '<p class="hint">暂无专家申请。注册用户在角色菜单中可提交申请。</p>'}</section>
    <section class="panel mt"><h2>社区内容审核</h2>${pendPosts.length ? pendPosts.map((p) => `<div class="apply-row"><div class="names"><strong>${h(p.title)} <small class="latin">${h(p.category)} · ${h(p.author)} · ${h(p.created)}</small></strong><a class="textlink" href="#post/${h(p.id)}">查看内容</a></div><div class="actions"><button class="btn small" data-act="post-review" data-id="${h(p.id)}" data-action="APPROVED">通过</button><button class="btn small" data-act="post-review" data-id="${h(p.id)}" data-action="REJECTED">退回</button><button class="btn small danger" data-act="post-review" data-id="${h(p.id)}" data-action="REMOVE">下架</button></div></div>`).join("") : '<p class="hint">暂无待审核的帖子。</p>'}</section>
    <section class="panel mt"><h2>举报处理</h2>${reports.length ? reports.map((rp) => `<div class="apply-row"><div class="names"><strong>${h(rp.title)}</strong><small>${h(rp.reason)} · ${h(rp.reporter)} · ${h(rp.created)}</small>${rp.state_code === "HANDLED" ? `<small class="hint">已处理：${h(rp.handle_note)}</small>` : ""}</div>${rp.state_code === "PENDING" ? '<div class="actions"><button class="btn small" data-act="report-handle" data-id="' + rp.id + '" data-post="' + h(rp.post_id) + '">处理</button></div>' : `<span class="tag">已处理</span>`}</div>`).join("") : '<p class="hint">暂无举报。</p>'}</section>
    <section class="panel mt"><h2>专家问题分派</h2>${qdata.items.filter((q) => ["OPEN", "ASSIGNED"].includes(q.state_code)).map((q) => `<div class="apply-row"><div class="names"><strong>${h(q.title)}</strong><small>${h(q.asker)} · ${h(qStates[q.state_code] || q.state_code)}${q.expert ? " · 已分给 " + h(q.expert) : ""}</small></div><div class="actions"><button class="btn small" data-act="q-assign" data-id="${h(q.id)}">${q.expert ? "重新分派" : "分派给专家"}</button></div></div>`).join("") || '<p class="hint">暂无待分派的问题。</p>'}</section>
    <section class="panel mt"><h2>样本管理</h2><div class="metric-grid">${[["样本总数", sstats.total], ["待鉴定", sstats.pending]].map((v) => `<div class="panel stat"><small>${v[0]}</small><b>${v[1]}</b></div>`).join("")}</div><form id="sample-form" class="form-stack mt"><div class="two-fields"><label class="field">物种（空=待鉴定）<select name="species"><option value="">待鉴定</option>${state.catalog.map((s) => `<option value="${s.id}">${h(s.cn)}</option>`).join("")}</select></label><label class="field">介质<select name="media"><option value="IMAGE">图像</option><option value="AUDIO">音频</option></select></label></div><label class="field">来源<select name="source"><option>识别</option><option>观察</option><option>录入</option></select></label><label class="field">文件<input type="file" name="file" required></label><button class="btn primary">上传样本</button></form><div class="selbar mt"><span class="hint">已选 ${(state.adminSamples || []).filter((x) => state.selIds.has(x.id)).length} 条</span><button class="btn small danger" data-act="samples-batch-del" ${(state.adminSamples || []).some((x) => state.selIds.has(x.id)) ? "" : "disabled"}>批量删除</button></div><div class="acc-list">${(state.adminSamples || []).map((x) => `<div class="acc-row"><label class="entry-check"><input type="checkbox" data-act="sel-one" data-id="${h(x.id)}" ${state.selIds.has(x.id) ? "checked" : ""}></label><span class="names"><strong>${x.cn ? h(x.cn) : "待鉴定"}</strong><small>${h(x.media_type)} · ${h(x.source_type)} · ${h(x.created)}</small></span>${x.has_file ? `<a class="textlink" href="/api/samples/${h(x.id)}/file" target="_blank">查看/播放</a>` : '<span class="tag">无文件</span>'}</div>`).join("") || '<p class="hint">暂无样本。</p>'}</div></section>
    <section class="panel mt"><div class="section-head"><h2>账号管理</h2><label class="search">${ico("search")}<input id="acc-search" type="search" placeholder="搜索账号或姓名，回车查询" value="${h(state.adminAccQ)}"></label></div><div class="selbar"><span class="hint">已选 ${acc.items.filter((x) => state.selIds.has(x.id)).length} 个</span><button class="btn small danger" data-act="batch-del" data-kind="账号" data-path="/api/admin/accounts/batch-delete" data-note="删除后账号无法登录，其历史记录保留；不能删除最后一个有效超级管理员。" ${acc.items.some((x) => state.selIds.has(x.id)) ? "" : "disabled"}>批量删除</button></div><div class="acc-list">${acc.items.map((row) => `<div class="acc-row"><label class="entry-check"><input type="checkbox" data-act="sel-one" data-id="${h(row.id)}" ${state.selIds.has(row.id) ? "checked" : ""} aria-label="选择账号"></label><span class="names"><strong>${h(row.display_name)} <small class="latin">${h(row.username)}</small></strong><small>${h(roleName[row.role_code] || row.role_code)} · ${h(row.org_code)} · ${h(row.created)}</small></span>${row.deleted ? '<span class="tag">已删除</span>' : row.disabled ? '<span class="tag warn">已停用</span>' : ""}<button class="btn small" data-act="acc-toggle" data-id="${h(row.id)}" data-disabled="${row.disabled}" ${row.deleted ? "disabled" : ""}>${row.disabled ? "恢复" : "停用"}</button><button class="btn small" data-act="acc-reset" data-id="${h(row.id)}" ${row.deleted ? "disabled" : ""}>重置密码</button><button class="btn small danger" data-act="acc-del-one" data-id="${h(row.id)}" ${row.deleted ? "disabled" : ""}>删除</button></div>`).join("") || '<p class="hint">没有匹配的账号。</p>'}</div><div class="subbar"><span class="hint">共 ${acc.total} 个账号</span>${state.adminAccOffset ? '<button class="chip" data-act="acc-prev">上一页</button>' : ""}${acc.total > state.adminAccOffset + 20 ? '<button class="chip" data-act="acc-next">下一页</button>' : ""}</div></section>
    <section class="panel mt"><div class="section-head"><h2>物种档案管理</h2><span class="hint">逻辑删除，历史候选与观察不受影响</span></div><div class="selbar"><span class="hint">已选 ${state.catalog.filter((s) => state.selIds.has(s.id)).length} 种</span><button class="btn small danger" data-act="batch-del" data-kind="物种档案" data-path="/api/admin/species/batch-delete" data-note="删除后物种不再出现在图鉴与分类目录，已产生的识别候选与观察记录保留。" ${state.catalog.some((s) => state.selIds.has(s.id)) ? "" : "disabled"}>批量删除</button></div><div class="acc-list">${state.catalog.map((s) => `<div class="acc-row"><label class="entry-check"><input type="checkbox" data-act="sel-one" data-id="${h(s.id)}" ${state.selIds.has(s.id) ? "checked" : ""} aria-label="选择物种"></label><img class="acc-img" src="${h(s.photo)}" alt=""><span class="names"><strong>${h(s.cn)} <small class="latin">${h(s.latin)}</small></strong><small>${h(s.kind)} · ${h(s.family)}</small></span><a class="textlink" href="#species/${h(s.id)}">查看档案</a></div>`).join("")}</div></section>
    <section class="panel mt"><div class="section-head"><h2>数据库浏览</h2><span class="hint">查询时间 ${h(dbv.time)} · <button class="textlink" data-act="refresh-db">刷新数据</button></span></div><label class="field">选择数据表 <select id="db-table">${dbv.tables.map((t) => `<option value="${h(t)}" ${t === dbv.name ? "selected" : ""}>${h(t)}</option>`).join("")}</select></label><div class="db-scroll"><table class="db-table"><thead><tr>${Object.keys(dbv.rows[0] || {}).map((k) => `<th>${h(k)}</th>`).join("")}</tr></thead><tbody>${dbv.rows.map((row) => `<tr>${Object.keys(row).map((k) => `<td>${h(row[k])}</td>`).join("")}</tr>`).join("")}</tbody></table><p class="hint">${dbv.rows.length ? `显示 ${dbv.rows.length} 行（最多 100 行）· BLOB 为二进制图片数据` : "该表暂无数据"}</p></div></section>
    <section class="panel mt"><h2>最近观察</h2><div class="entry-list">${(d.recent || []).map((o) => `<a class="entry" href="#obs/${h(o.id)}"><div class="names"><strong>${h(o.conclusion_name || (o.uncertain ? "待鉴定 · " : "候选 · ") + (o.first_name || "未知物种"))}</strong><small>${h(o.owner_name)} · ${h(o.created)}</small></div>${badge(o.state_code)}${ico("arrow")}</a>`).join("") || '<p class="hint">暂无观察记录</p>'}</div></section>
    <section class="panel mt"><h2>最近操作</h2><ol class="timeline">${d.logs.map((l) => `<li><b>${h(l.action_name)}</b><p>${h(l.who)} · ${h(l.created)}</p></li>`).join("") || "<li>尚无记录</li>"}</ol></section>`
  );
}
async function render() {
  const rev = ++state.revision;
  //解构赋值
  const [page, id] = pathNow().split("/");
  if (!state.catalog.length) return;
  header(page);
  let html;
  try {
    switch (page) {
      case "home":
        html = home();
        break;
      case "atlas":
        html = atlas();
        break;
      case "qa":
        html = await qaPage();
        break;
      case "favorites":
        html = await favoritesPage();
        break;
      case "community":
        html = id === "mine" ? await myPostsPage() : await communityPage();
        break;
      case "post":
        html = await postDetail(id);
        break;
      case "question":
        html = await questionDetail(id);
        break;
      case "ke":
        html = await knowledgeEntityPage(id);
        break;
      case "sound":
        html = await soundPage();
        break;
      case "taxonomy":
        html = await taxonomyPage();
        break;
      case "species":
        html = await atlasItem(id);
        break;
      case "credits":
        html = credits();
        break;
      case "records":
      case "expert":
        html = await recordList(page === "expert");
        break;
      case "obs":
        html = state.user
          ? observation(await api("/observations/" + encodeURIComponent(id)))
          : title("观察详情") + gate("请使用能查看这条记录的身份", ["observer", "expert"]);
        break;
      case "field":
        html = await fieldPage();
        break;
      case "task":
        html = await taskPage(id, rev);
        break;
      case "admin":
        html = await admin();
        break;
      default:
        html = home();
    }
  } catch (e) {
    html = `<div class="empty"><b>${h(e.message)}</b><a class="btn" href="#home">回到观察台</a></div>`;
  }
  if (rev !== state.revision) return;
  $("#main").innerHTML = html + '<p id="page-error" class="form-error" role="alert"></p>';
  if (page === "home" && state.user) {
    const r = await api("/observations");
    if (rev === state.revision && r.items.length) {
      const el = $("#recent");
      if (el) {
        el.className = "";
        el.innerHTML = entries(r.items.slice(0, 3));
      }
    }
  }
}
document.addEventListener("click", (e) => {
  const b = e.target.closest("[data-act]");
  if (!b) return;
  const act = b.dataset.act;
  if (act === "close") {
    closeModal();
    return;
  }
  if (act === "scroll-point") e.preventDefault();
  if (!["notice-open", "scroll-point"].includes(act) && b.tagName === "A") return;
  void withButton(b, async () => {
    switch (act) {
      case "roles":
        roles();
        break;
      case "switch":
        await switchRole(b.dataset.role, b.dataset.target);
        break;
      case "logout":
        await post("/session/logout");
        await refresh();
        closeModal();
        go("home");
        break;
      case "account":
        accountForm(b.dataset.signup === "true");
        break;
      case "notices":
        await notices();
        break;
      case "notice-open":
        await post("/notices/" + b.dataset.id + "/read");
        await refresh();
        closeModal();
        go(b.dataset.target);
        break;
      case "upload":
        upload(b.dataset.id || "");
        break;
      case "sample-upload":
        sampleUpload(b.dataset.id || "");
        break;
      case "pick":
        chosenFile = null;
        $("#photo-file").value = "";
        if (tempUrl) URL.revokeObjectURL(tempUrl);
        tempUrl = "";
        chosenSample = b.dataset.id;
        updatePick();
        break;
      case "filter":
        state.filter = b.dataset.val;
        await render();
        break;
      case "fav-toggle": {
        // 张悦文：收藏 / 取消收藏
        const fid = b.dataset.id;
        const favs = state.user ? await api("/favorites") : [];
        const on = favs.some((f) => f.id === fid);
        try {
          if (on) {
            await api("/favorites/" + encodeURIComponent(fid), { method: "DELETE" });
            toast("已取消收藏");
          } else {
            await api("/favorites/" + encodeURIComponent(fid), { method: "POST" });
            toast("已收藏");
          }
        } catch (err) {
          if (err.status === 409) toast("已收藏过");
          else throw err;
        }
        await render();
        break;
      }
      case "taxon-toggle":
        if (state.taxonOpen.has(b.dataset.id)) state.taxonOpen.delete(b.dataset.id);
        else state.taxonOpen.add(b.dataset.id);
        await render();
        break;
      case "taxon-pick":
        state.taxonSel = state.taxonSel === b.dataset.id ? "" : b.dataset.id;
        await render();
        break;
      case "taxon-open":
        document.querySelector(".taxo-wrap")?.classList.add("open");
        break;
      case "taxon-close":
        document.querySelector(".taxo-wrap")?.classList.remove("open");
        break;
      case "area-pick":
        state.adminArea = b.dataset.id;
        await render();
        break;
      case "apply-review":
        await post(`/admin/applies/${b.dataset.id}/review`, {
          approve: b.dataset.approve === "1",
          note: b.dataset.approve === "1" ? "管理员已审核专业方向" : window.prompt("退回原因（可空）") || "",
        });
        toast(b.dataset.approve === "1" ? "已授权该账号为鉴定专家" : "申请已退回");
        await render();
        break;
      case "expert-apply":
        expertApply();
        break;
      case "profile":
        profileModal();
        break;
      case "new-post":
        newPostModal();
        break;
      case "edit-post-draft": {
        const draft = await api("/posts/" + encodeURIComponent(b.dataset.id));
        if (!draft.mine || draft.state_code !== "DRAFT") throw new Error("草稿状态已变化，请刷新");
        newPostModal(draft);
        break;
      }
      case "new-question":
        newQuestionModal();
        break;
      case "qa-to-expert":
        qaToExpertModal();
        break;
      case "comm-cat":
        state.commCat = b.dataset.val;
        await render();
        break;
      case "post-like":
        await post(`/posts/${b.dataset.id}/like`);
        await render();
        break;
      case "post-report":
        modal(
          "举报帖子",
          `<form id="report-form" data-id="${h(b.dataset.id)}" class="form-stack"><label class="field">举报原因<textarea name="reason" required maxlength="400" placeholder="例如：内容与事实不符、侵犯隐私等"></textarea></label><button class="btn danger">提交举报</button></form>`,
        );
        break;
      case "sound-pick":
        state.soundSample = b.dataset.id;
        const pv = $("#sound-preview");
        if (pv) {
          pv.src = "/audio/" + b.dataset.id + ".wav";
          pv.hidden = false;
        }
        $("#sound-form")?.querySelector('input[name="file"]') && ($("#sound-form").querySelector('input[name="file"]').value = "");
        break;
      case "sound-detail": {
        const result = await api("/sound/tasks/" + encodeURIComponent(b.dataset.id));
        showSoundResult(result);
        break;
      }
      case "sound-save": {
        const id = encodeURIComponent(b.dataset.id);
        const observation = await post("/sound/tasks/" + id + "/save-observation");
        closeModal();
        toast("已保存到我的观察");
        go("obs/" + observation.id);
        break;
      }
      case "sound-batch-del": {
        const ids = [...state.selIds];
        if (!ids.length) return;
        confirmBatch("声音辨识记录", ids.length, "删除后不再显示。", "/sound/tasks/batch-delete", ids);
        break;
      }
      case "refresh-db":
        await render();
        break;
      case "sel-one": {
        const sid = b.dataset.id;
        if (state.selIds.has(sid)) state.selIds.delete(sid);
        else state.selIds.add(sid);
        await render();
        break;
      }
      case "batch-del": {
        const ids = [...state.selIds];
        if (!ids.length) return;
        confirmBatch(b.dataset.kind, ids.length, b.dataset.note || "", b.dataset.path, ids);
        break;
      }
      case "do-batch": {
        const fn = state.pendingBatch;
        state.pendingBatch = null;
        if (fn) await fn();
        break;
      }
      case "notice-del":
        await post("/notices/batch-delete", { ids: [b.dataset.id] });
        toast("通知已删除");
        await notices();
        break;
      case "notices-read-all":
        await post("/notices/read-all");
        await refresh();
        header(pathNow().split("/")[0]);
        await notices();
        break;
      case "acc-toggle":
        await post(`/admin/accounts/${b.dataset.id}/toggle`, { disabled: b.dataset.disabled !== "true" });
        toast(b.dataset.disabled === "true" ? "账号已恢复" : "账号已停用");
        await render();
        break;
      case "acc-reset": {
        const np = window.prompt("输入该账号的新密码（8-100 位）");
        if (!np) return;
        await post(`/admin/accounts/${b.dataset.id}/reset-password`, { password: np });
        toast("密码已重置");
        break;
      }
      case "post-review": {
        const note = b.dataset.action === "APPROVED" ? "" : window.prompt("审核意见（可空）") || "";
        await post(`/admin/posts/${b.dataset.id}/review`, { action: b.dataset.action, note });
        toast("审核完成");
        await render();
        break;
      }
      case "report-handle": {
        const note = window.prompt("处理意见（可空）") || "";
        await post(`/admin/reports/${b.dataset.id}/handle`, { action: "REMOVE", note });
        toast("举报已处理");
        await render();
        break;
      }
      case "q-assign":
        await post(`/questions/${b.dataset.id}/assign`, { expertId: "expert" });
        toast("已分派给专家");
        await render();
        break;
      case "samples-batch-del": {
        const ids = [...state.selIds];
        if (!ids.length) return;
        confirmBatch("样本", ids.length, "删除后样本不再显示，历史引用保留。", "/samples/batch-delete", ids);
        break;
      }
      case "acc-del-one":
        confirmBatch("账号", 1, "删除后账号无法登录，其历史记录保留；不能删除最后一个有效超级管理员。", "/api/admin/accounts/batch-delete", [b.dataset.id]);
        break;
      case "acc-prev":
        state.adminAccOffset = Math.max(0, state.adminAccOffset - 20);
        await render();
        break;
      case "acc-next":
        state.adminAccOffset += 20;
        await render();
        break;
      case "prev":
        state.offset = Math.max(0, state.offset - 20);
        await render();
        break;
      case "next":
        state.offset += 20;
        await render();
        break;
      default:
        await fieldClick(act, b);
        break;
    }
  });
});
function updateAtlasResults(input) {
  state.query = input.value;
  const preview = document.createElement("div");
  preview.innerHTML = atlas();
  const current = $(".atlas-grid");
  if (!current) return;
  current.innerHTML = preview.querySelector(".atlas-grid").innerHTML;
  const old = $("#atlas-empty");
  if (old) old.remove();
  const empty = preview.querySelector(".empty");
  if (empty) {
    empty.id = "atlas-empty";
    current.after(empty);
  }
}
document.addEventListener("input", (e) => {
  if (e.target.id === "atlas-search" && !e.isComposing) updateAtlasResults(e.target);
});
document.addEventListener("compositionend", (e) => {
  if (e.target.id === "atlas-search") updateAtlasResults(e.target);
});
document.addEventListener("keydown", (e) => {
  if (e.key === "Enter" && e.target.id === "taxon-search") {
    e.preventDefault();
    if (!e.isComposing) updateTaxonSearch(e.target);
  }
  if (e.key === "Enter" && e.target.id === "acc-search") {
    e.preventDefault();
    if (!e.isComposing) {
      state.adminAccQ = e.target.value;
      state.adminAccOffset = 0;
      void render();
    }
  }
});
document.addEventListener("change", (e) => {
  if (e.target.closest("#reply-form") && e.target.name === "action")
    $("#conclusion-field").hidden = e.target.value !== "CONFIRMED";
  if (e.target.id === "db-table") {
    state.adminDb = e.target.value;
    void render();
  }
  if (e.target.id === "sel-all") {
    const ids = [...document.querySelectorAll('[data-act="sel-one"]')].map((c) => c.dataset.id);
    if (e.target.checked) ids.forEach((id) => state.selIds.add(id));
    else ids.forEach((id) => state.selIds.delete(id));
    void render();
  }
});
document.addEventListener("submit", (e) => {
  const form = e.target;
  if (!form.id) return;
  e.preventDefault();
  const btn = e.submitter || form.querySelector("[type=submit]");
  void withButton(btn, async () => {
    const values = Object.fromEntries(new FormData(form));
    const id = form.dataset.id;
    switch (form.id) {
      case "profile-form":
        await post("/session/profile", values);
        toast("资料已保存");
        await refresh();
        closeModal();
        await render();
        return;
      case "new-post-form": {
        const asDraft = btn?.value === "draft";
        const otherButton = form.querySelector(asDraft ? 'button[value="publish"]' : 'button[value="draft"]');
        const fd = new FormData(form);
        fd.set("draft", String(asDraft));
        otherButton.disabled = true;
        try {
          await api(id ? "/posts/" + encodeURIComponent(id) : "/posts", { method: "POST", body: fd });
        } finally {
          otherButton.disabled = false;
        }
        toast(asDraft ? "草稿已保存" : "已提交审核，通过后公开");
        closeModal();
        go("community/mine");
        return;
      }
      case "comment-form":
        await post(`/posts/${id}/comments`, values);
        toast("评论已发表");
        break;
      case "report-form":
        await post(`/posts/${id}/report`, values);
        toast("举报已提交，管理员会审核处理");
        closeModal();
        await render();
        return;
      case "new-question-form":
        await post("/questions", values);
        toast("问题已提交，等待管理员分派");
        closeModal();
        await render();
        return;
      case "qa-to-expert-form":
        // 岳家齐：把问答上下文提交到后端转接接口，落成一条 OPEN 专家问题
        await post("/chat/to-expert", {
          question: values.question,
          answer: values.answer,
          note: values.note,
        });
        toast("已提交给专家，等待管理员分派");
        closeModal();
        go("community/questions");
        return;
      case "assign-form":
        await post(`/questions/${id}/assign`, values);
        toast("已分派");
        break;
      case "qreply-form":
        await post(`/questions/${id}/reply`, values);
        toast("答复已发送");
        break;
      case "qclose-form":
        await post(`/questions/${id}/close`, { publicFlag: !!values.publicFlag });
        toast("问题已关闭");
        break;
      case "sound-form": {
        const fd = new FormData();
        const f = form.elements.file.files[0];
        if (f) fd.append("file", f);
        else if (state.soundSample) fd.append("sample", state.soundSample);
        else throw Error("请先选择音频文件或演示音频");
        const d = await api("/sound/identify", { method: "POST", body: fd });
        showSoundResult(d);
        await render();
        return;
      }
      case "qa-form": {
        // 岳家齐：智能问答提交
        const result = await post("/chat", { question: values.question });
        // 把原问题一并存进临时状态，供答案区「继续请教专家」按钮带出上下文
        state.qaAnswer = { ...result, question: values.question };
        closeModal();
        await render();
        return;
      }
      case "sample-form":
        await api("/samples", { method: "POST", body: new FormData(form) });
        toast("样本已录入");
        await render();
        return;
      case "sample-upload-form":
        await api("/samples", { method: "POST", body: new FormData(form) });
        toast("样本已上传");
        closeModal();
        await render();
        return;
      case "account-form":
        await post("/session/" + (form.dataset.signup === "true" ? "register" : "login"), values);
        await refresh();
        closeModal();
        go("home");
        return;
      case "upload-form":
        await submitUpload(form);
        return;
      case "request-form":
        await post("/observations/" + id + "/request", values);
        toast("已交给鉴定专家");
        break;
      case "reply-form":
        await post("/observations/" + id + "/reply", values);
        toast("专家意见已送达");
        break;
      case "supplement-form":
        await api("/observations/" + id + "/supplement", { method: "POST", body: new FormData(form) });
        toast("补充材料已送达");
        break;
      case "expert-apply-form":
        await post("/expert/apply", values);
        toast("申请已提交，等待管理员审核");
        closeModal();
        return;
      default:
        await fieldSubmit(form);
        return;
    }
    await refresh();
    await render();
  });
});
window.addEventListener("hashchange", () => {
  state.offset = 0;
  state.selIds.clear();
  closeModal();
  window.scrollTo(0, 0);
  void render();
});
document.addEventListener("DOMContentLoaded", async () => {
  try {
    await refresh();
    state.catalog = await api("/species");
    await render();
  } catch (e) {
    $("#main").innerHTML = `<p class="empty">${h(e.message)}，请刷新重试。</p>`;
  }
});
