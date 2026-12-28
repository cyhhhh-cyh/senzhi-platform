// ============================================================
// 全站通用表单交互（site-actions.js）
// ============================================================
// 这个文件取代了以前散落在各个 JSP 里的 onsubmit="return confirm(...)"、
// onclick="toggleAll(this)" 这类内联事件。
//
// 为什么要改：
//   项目启用了 CSP（内容安全策略），内联脚本和内联事件属性会被浏览器拦截。
//   以前批量归档的「确认框」、全选复选框都因此失效过。
//   改成：JSP 只写 data-* 标记属性，行为由这个外部脚本统一绑定。
//   这样 CSP 只需放行同源脚本，页面也更好维护（改一处全站生效）。
//
// 这个文件通过 5 组 data-* 属性提供 5 种通用交互：
//   data-select-page      —— 全选本页复选框
//   data-submit-on-change —— 下拉框选完立即提交表单
//   data-site-confirm     —— 提交前弹确认框
//   data-prompt-field     —— 提交前弹输入框，把输入值塞进隐藏字段
//   data-batch-form       —— 批量归档：统计已选数量，未选择时禁用提交按钮
//
// 因为它和具体的业务模块无关，所以任何页面只要写上对应的 data-* 属性
// 就能获得这些行为，不需要再写 JS。

// ------------------------------------------------------------
// 1) 全选本页（data-select-page）
// ------------------------------------------------------------
// 用法：在页头放一个 <input type="checkbox" data-select-page>，
// 表单里每个列表项放一个 name="ids" 的复选框。
// 勾上页头那个，把表单内所有 name="ids" 的复选框设成同样的勾选状态。
//
// 为什么限定 name === "ids"：一个表单里可能还有别的复选框
// （比如筛选条件），不能一起勾。
for (const selectAll of document.querySelectorAll("[data-select-page]")) {
  selectAll.addEventListener("change", function () {
    for (const field of document.querySelectorAll('input[name="ids"][type="checkbox"]')) {
      if (field.form === selectAll.form) field.checked = selectAll.checked;
    }
  });
}

// ------------------------------------------------------------
// 2) 下拉即提交（data-submit-on-change）
// ------------------------------------------------------------
// 用法：<select data-submit-on-change>。选完立刻提交所在表单，
// 常用于筛选条件（选完直接刷新结果，不用再点「确定」）。
for (const select of document.querySelectorAll("[data-submit-on-change]")) {
  select.addEventListener("change", function () {
    select.form.submit();
  });
}

// ------------------------------------------------------------
// 3) 提交前确认（data-site-confirm）
// ------------------------------------------------------------
// 用法：<form data-site-confirm="确认归档已勾选的任务？">
// 提交时先弹确认框，点「取消」就阻止提交。
//
// 它取代的是 onsubmit="return confirm('...')"。
// 注意必须用 event.preventDefault() 来阻止提交，
// 而不是 return false——在 addEventListener 里 return false 不生效。
for (const form of document.querySelectorAll("form[data-site-confirm]")) {
  form.addEventListener("submit", function (event) {
    // form.dataset.siteConfirm 读的就是 data-site-confirm 的值
    if (!window.confirm(form.dataset.siteConfirm)) {
      event.preventDefault();
    }
  });
}

// ------------------------------------------------------------
// 4) 提交前弹输入框（data-prompt-field）
// ------------------------------------------------------------
// 用法：
//   <form data-prompt-field="reason" data-prompt-message="请填写退回原因" data-prompt-required>
// 提交时弹一个输入框，把输入的文字写进 name="reason" 的表单字段，
// 然后照常提交。用在「退回补正」「取消任务」这类必须填原因的操作上。
//
// 注意三个细节：
//   a) value === null 表示用户点了「取消」，这时要阻止提交
//   b) data-prompt-required 存在时，空输入也不允许提交
//   c) 输入值要写到 form.elements.namedItem(字段名)，即真正随表单提交的控件，
//      不能只存局部变量，否则服务端收不到
for (const form of document.querySelectorAll("form[data-prompt-field]")) {
  form.addEventListener("submit", function (event) {
    const value = window.prompt(form.dataset.promptMessage);
    // 用户取消（null）或必填但为空时，拦住提交
    if (value === null || (form.hasAttribute("data-prompt-required") && !value)) {
      event.preventDefault();
      return;
    }
    form.elements.namedItem(form.dataset.promptField).value = value;
  });
}

// ------------------------------------------------------------
// 5) 批量归档控件（data-batch-form / data-selected-count）
// ------------------------------------------------------------
// 批量表单里勾选 name="ids" 后更新“已选 N 项”，未选择时禁用提交按钮。
function syncBatchForm(form) {
  const boxes = Array.from(document.querySelectorAll('input[name="ids"][type="checkbox"]'))
    .filter((box) => box.form === form);
  const checked = boxes.filter((box) => box.checked).length;
  const counter = form.querySelector("[data-selected-count]");
  if (counter) counter.textContent = "已选 " + checked + " 项";
  for (const button of form.querySelectorAll('button[type="submit"]')) {
    if (button.form === form) button.disabled = checked === 0;
  }
  const all = form.querySelector("[data-select-page]");
  if (all) {
    all.checked = boxes.length > 0 && checked === boxes.length;
    all.indeterminate = checked > 0 && checked < boxes.length;
  }
}
document.addEventListener("change", function (event) {
  const target = event.target;
  if (!target || !target.form || !target.form.matches("form[data-batch-form]")) return;
  if (target.name === "ids" || (target.matches && target.matches("[data-select-page]"))) {
    syncBatchForm(target.form);
  }
});
for (const form of document.querySelectorAll("form[data-batch-form]")) syncBatchForm(form);

// ------------------------------------------------------------
// 6) 重置密码弹窗（data-reset-password）
// ------------------------------------------------------------
// 用法：按钮写 data-reset-password="提交地址" data-account="账号名"，
// 页面里放一个 <dialog id="resetPwdDialog"> + <form id="resetPwdForm">。
// 点击按钮时把表单 action 指向该账号的重置密码地址，输入新密码后提交。
const resetDialog = document.getElementById("resetPwdDialog");
const resetForm = document.getElementById("resetPwdForm");
if (resetDialog && resetForm) {
  const resetUser = document.getElementById("resetPwdUser");
  const resetInput = resetForm.querySelector('input[name="password"]');
  for (const btn of document.querySelectorAll("[data-reset-password]")) {
    btn.addEventListener("click", function () {
      resetForm.action = btn.dataset.resetPassword;
      if (resetUser) resetUser.textContent = btn.dataset.account || "";
      if (resetInput) resetInput.value = "";
      resetDialog.showModal();
      if (resetInput) resetInput.focus();
    });
  }
  for (const btn of resetDialog.querySelectorAll("[data-close-dialog]")) {
    btn.addEventListener("click", function () {
      resetDialog.close();
    });
  }
}

// ------------------------------------------------------------
// 7) 权限管理弹窗（data-manage-role）
// ------------------------------------------------------------
// 用法：按钮写 data-manage-role="角色授权提交地址"、data-account、data-name、
// data-role（当前角色编码）、data-role-name（当前角色中文名），
// 页面里放 <dialog id="roleDialog"> + <form id="roleForm"> 与 roleCode 单选框。
const roleDialog = document.getElementById("roleDialog");
const roleForm = document.getElementById("roleForm");
if (roleDialog && roleForm) {
  const roleUser = document.getElementById("roleUser");
  const roleCurrent = document.getElementById("roleCurrent");
  for (const btn of document.querySelectorAll("[data-manage-role]")) {
    btn.addEventListener("click", function () {
      roleForm.action = btn.dataset.manageRole;
      if (roleUser) {
        const name = btn.dataset.name || "";
        const account = btn.dataset.account || "";
        roleUser.textContent = (name ? name + " " : "") + "（@" + account + "）";
      }
      if (roleCurrent) roleCurrent.textContent = btn.dataset.roleName || btn.dataset.role || "";
      for (const radio of roleForm.querySelectorAll('input[name="roleCode"]')) {
        radio.checked = radio.value === btn.dataset.role;
      }
      roleDialog.showModal();
    });
  }
  for (const btn of roleDialog.querySelectorAll("[data-close-role-dialog]")) {
    btn.addEventListener("click", function () {
      roleDialog.close();
    });
  }
}

// ------------------------------------------------------------
// 8) 编辑账号资料弹窗（data-edit-account）
// ------------------------------------------------------------
// 按钮写 data-edit-account="提交地址"、data-username、data-name、data-org，
// 页面里放 <dialog id="editAccountDialog"> + <form id="editAccountForm">
// （字段 username、displayName、orgCode），点击按钮回填后弹出编辑。
const editAccountDialog = document.getElementById("editAccountDialog");
const editAccountForm = document.getElementById("editAccountForm");
if (editAccountDialog && editAccountForm) {
  for (const btn of document.querySelectorAll("[data-edit-account]")) {
    btn.addEventListener("click", function () {
      editAccountForm.action = btn.dataset.editAccount;
      editAccountForm.elements.namedItem("username").value = btn.dataset.username || "";
      editAccountForm.elements.namedItem("displayName").value = btn.dataset.name || "";
      editAccountForm.elements.namedItem("orgCode").value = btn.dataset.org || "";
      editAccountDialog.showModal();
    });
  }
  for (const btn of editAccountDialog.querySelectorAll("[data-close-edit-dialog]")) {
    btn.addEventListener("click", function () {
      editAccountDialog.close();
    });
  }
}
