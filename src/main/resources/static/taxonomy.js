// 分类目录：按行上的 data-depth 折叠/展开。
// 由于 taxon() 已把树展平成深度优先的行，一个节点的后代就是紧随其后、depth 更大的连续行。
(function () {
  var rows = Array.prototype.slice.call(document.querySelectorAll(".taxon-row"));
  if (!rows.length) return;
  var collapsed = {};

  function depthOf(row) {
    return parseInt(row.getAttribute("data-depth"), 10) || 0;
  }

  function apply() {
    var stack = [];
    rows.forEach(function (row) {
      var depth = depthOf(row);
      while (stack.length && stack[stack.length - 1].depth >= depth) stack.pop();
      var hiddenByParent = stack.some(function (s) { return s.collapsed; });
      row.hidden = hiddenByParent;
      var btn = row.querySelector("button.taxon-toggle");
      if (btn) {
        var isCollapsed = !!collapsed[row.getAttribute("data-id")];
        btn.textContent = isCollapsed ? "\u25B8" : "\u25BE";
        btn.setAttribute("aria-expanded", isCollapsed ? "false" : "true");
      }
      stack.push({ depth: depth, collapsed: !!collapsed[row.getAttribute("data-id")] });
    });
  }

  rows.forEach(function (row) {
    var btn = row.querySelector("button.taxon-toggle");
    if (!btn) return;
    btn.addEventListener("click", function () {
      var id = row.getAttribute("data-id");
      if (collapsed[id]) delete collapsed[id];
      else collapsed[id] = true;
      apply();
    });
  });

  // 默认：只展开第一层（界），其余有子节点的分类先收起。
  rows.forEach(function (row) {
    if (row.querySelector("button.taxon-toggle") && depthOf(row) >= 1) {
      collapsed[row.getAttribute("data-id")] = true;
    }
  });

  var expand = document.getElementById("taxonomy-expand");
  var collapse = document.getElementById("taxonomy-collapse");
  if (expand) {
    expand.addEventListener("click", function () {
      collapsed = {};
      apply();
    });
  }
  if (collapse) {
    collapse.addEventListener("click", function () {
      rows.forEach(function (row) {
        if (row.querySelector("button.taxon-toggle")) collapsed[row.getAttribute("data-id")] = true;
      });
      apply();
    });
  }

  apply();
})();
