for (const selectAll of document.querySelectorAll("[data-select-page]")) {
  selectAll.addEventListener("change", function () {
    for (const field of selectAll.form.elements) {
      if (field.name === "ids" && field.type === "checkbox") {
        field.checked = selectAll.checked;
      }
    }
  });
}

for (const select of document.querySelectorAll("[data-submit-on-change]")) {
  select.addEventListener("change", function () {
    select.form.submit();
  });
}

for (const form of document.querySelectorAll("form[data-site-confirm]")) {
  form.addEventListener("submit", function (event) {
    if (!window.confirm(form.dataset.siteConfirm)) {
      event.preventDefault();
    }
  });
}

for (const form of document.querySelectorAll("form[data-prompt-field]")) {
  form.addEventListener("submit", function (event) {
    const value = window.prompt(form.dataset.promptMessage);
    if (value === null || (form.hasAttribute("data-prompt-required") && !value)) {
      event.preventDefault();
      return;
    }
    form.elements.namedItem(form.dataset.promptField).value = value;
  });
}
