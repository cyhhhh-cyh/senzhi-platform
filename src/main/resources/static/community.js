// 站内通知的复选框用 form 属性关联批量删除表单。
for (const all of document.querySelectorAll(".select-all")) {
  all.addEventListener("change", function () {
    for (const field of all.form.elements) {
      if (field.name === "ids") field.checked = all.checked;
    }
  });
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
