const historyForm = document.getElementById("identify-history-form");
const selectAll = document.getElementById("history-select-all");
const deleteButton = document.getElementById("history-delete");
const selectedText = document.getElementById("history-selected");
const checkboxes = historyForm.querySelectorAll('tbody input[type="checkbox"]');

function updateSelection() {
  const count = historyForm.querySelectorAll('tbody input[type="checkbox"]:checked').length;
  selectAll.checked = count === checkboxes.length;
  selectAll.indeterminate = count > 0 && count < checkboxes.length;
  deleteButton.disabled = count === 0;
  selectedText.textContent = "已选 " + count + " 条";
  return count;
}

historyForm.addEventListener("change", function (event) {
  if (event.target === selectAll) {
    for (const checkbox of checkboxes) {
      checkbox.checked = selectAll.checked;
    }
  }
  updateSelection();
});

historyForm.addEventListener("submit", function (event) {
  const count = updateSelection();
  if (count === 0 || !window.confirm("删除选中的 " + count + " 条辨识历史？已保存的观察会保留。")) {
    event.preventDefault();
  }
});

updateSelection();
