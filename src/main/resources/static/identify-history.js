const historyForm = document.getElementById("identify-history-form");
const selectAll = document.getElementById("history-select-all");
const deleteButton = document.getElementById("history-delete");
const selectedText = document.getElementById("history-selected");
const checkboxes = historyForm.querySelectorAll('tbody input[type="checkbox"]');

// 根据勾选数量更新全选框、计数和删除按钮。
function updateSelection() {
  const count = historyForm.querySelectorAll('tbody input[type="checkbox"]:checked').length;
  selectAll.checked = count === checkboxes.length;
  selectAll.indeterminate = count > 0 && count < checkboxes.length;
  deleteButton.disabled = count === 0;
  selectedText.textContent = "已选 " + count + " 条";
  return count;
}

// 点全选时同步本页所有复选框，单独勾选时重新统计。
historyForm.addEventListener("change", function (event) {
  if (event.target === selectAll) {
    for (const checkbox of checkboxes) {
      checkbox.checked = selectAll.checked;
    }
  }
  updateSelection();
});

// 删除前让用户确认选中的条数，确认后由表单提交编号。
historyForm.addEventListener("submit", function (event) {
  const count = updateSelection();
  if (count === 0 || !window.confirm("删除选中的 " + count + " 条辨识历史？已保存的观察会保留。")) {
    event.preventDefault();
  }
});

updateSelection();
