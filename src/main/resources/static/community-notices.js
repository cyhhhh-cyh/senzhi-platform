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
