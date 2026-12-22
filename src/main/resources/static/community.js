// 搜索默认可用，脚本加载后仅在首页收起空输入框。
const searchLink = document.querySelector(".search-link");
const searchBox = document.querySelector(".post-search");
if (searchLink && searchBox) {
  const keyword = searchBox.querySelector("input");
  const toggle = document.createElement("button");
  toggle.type = "button";
  toggle.className = "search-link";
  toggle.append(...searchLink.childNodes);
  searchLink.replaceWith(toggle);
  searchBox.id = "post-search";
  toggle.setAttribute("aria-controls", searchBox.id);
  function showSearch(visible) {
    searchBox.hidden = !visible;
    toggle.setAttribute("aria-expanded", String(visible));
    toggle.setAttribute("aria-label", visible ? "收起搜索" : "搜索帖子");
  }
  showSearch(Boolean(keyword.value) || location.hash === "#post-keyword");
  toggle.addEventListener("click", () => {
    showSearch(searchBox.hidden);
    if (!searchBox.hidden) keyword.focus();
  });
  searchBox.addEventListener("keydown", event => {
    if (event.key === "Escape" && !keyword.value) {
      showSearch(false);
      toggle.focus();
    }
  });
}

// 封面只在本次浏览首次进入时轻微显现。列表和操作入口始终可用。
const journal = document.querySelector(".journal-cover");
if (journal && !matchMedia("(prefers-reduced-motion: reduce)").matches) {
  try {
    if (!sessionStorage.getItem("journal-seen")) {
      sessionStorage.setItem("journal-seen", "1");
      const easing = getComputedStyle(journal).getPropertyValue("--ease").trim();
      journal.querySelector(".cover-type").animate(
        [{opacity: .5, transform: "translateY(5%)"}, {opacity: 1, transform: "none"}],
        {duration: 200, easing});
      journal.querySelector(".lens").animate(
        [{opacity: .4, transform: "scale(.97)"}, {opacity: 1, transform: "none"}],
        {duration: 220, delay: 50, fill: "backwards", easing});
    }
  } catch {
    // 禁用会话存储时直接显示封面。
  }
}

// 在提交前显示字数，保留浏览器原生校验。
for (const field of document.querySelectorAll(".editor textarea[maxlength]")) {
  const count = document.createElement("small");
  count.className = "length-count";
  field.before(count);
  const update = () => { count.textContent = field.value.length + " / " + field.maxLength; };
  field.addEventListener("input", update);
  update();
}

for (const img of document.querySelectorAll(".cover img, .lens img, .story img, .reply img")) {
  const fallback = () => {
    if (img.closest(".cover")) img.parentElement.hidden = true;
    else if (!img.alt) img.hidden = true;
    else img.replaceWith(document.createTextNode(img.alt + "暂时无法加载"));
  };
  img.addEventListener("error", fallback, {once: true});
  if (img.complete && !img.naturalWidth) fallback();
}

// 窄屏审核页把表头放在字段旁，保留每行原有的表单和按钮。
for (const table of document.querySelectorAll("main table.list")) {
  const titles = table.querySelectorAll("thead th");
  for (const row of table.querySelectorAll("tbody tr")) {
    if (row.cells.length !== titles.length) continue;
    for (const cell of row.cells) {
      cell.dataset.label = titles[cell.cellIndex].textContent;
    }
  }
  table.classList.add("stacked");
}

// 本地预览，不上传附件，切换文件时释放旧地址。
for (const field of document.querySelectorAll('main input[type="file"]')) {
  const preview = document.createElement("img");
  preview.className = "upload-preview";
  preview.alt = "所选图片预览";
  preview.hidden = true;
  field.closest("label").after(preview);
  field.addEventListener("change", () => {
    if (preview.src) URL.revokeObjectURL(preview.src);
    preview.hidden = true;
    preview.removeAttribute("src");
    const file = field.files[0];
    if (file && ["image/jpeg", "image/png"].includes(file.type) && file.size <= 10 * 1024 * 1024) {
      preview.onload = () => { preview.hidden = false; };
      preview.src = URL.createObjectURL(file);
    }
  });
}

// 批量操作通过 form 属性关联列表中的复选框。
for (const all of document.querySelectorAll(".select-all")) {
  const fields = [...all.form.elements].filter(field => field.name === "ids");
  const refresh = () => {
    const count = fields.filter(field => field.checked).length;
    all.indeterminate = count > 0 && count < fields.length;
    all.checked = count === fields.length && count > 0;
  };
  for (const field of fields) field.addEventListener("change", refresh);
  all.addEventListener("change", () => {
    for (const field of fields) field.checked = all.checked;
  });
  refresh();
}

for (const form of document.querySelectorAll("form[data-confirm]")) {
  form.addEventListener("submit", function (event) {
    if (!window.confirm(form.dataset.confirm)) event.preventDefault();
  });
}

for (const form of document.querySelectorAll(".notice-delete")) {
  form.addEventListener("submit", function (event) {
    let count = 0;
    for (const field of form.elements) {
      if (field.name === "ids" && (field.type === "hidden" || field.checked)) {
        count++;
      }
    }
    if (count === 0) {
      event.preventDefault();
      window.alert("请先选中要删除的通知。");
    } else if (!window.confirm("删除这 " + count + " 条通知？")) {
      event.preventDefault();
    }
  });
}
