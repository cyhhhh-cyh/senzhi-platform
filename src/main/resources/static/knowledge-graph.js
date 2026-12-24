// 知识关系图谱：ECharts 力导向图（本地 echarts.min.js，离线可用）
(function () {
  var el = document.getElementById("kgraph");
  if (!el || !window.echarts) return;
  var ctx = el.getAttribute("data-ctx") || "";
  var speciesId = el.getAttribute("data-species-id") || "";

  function esc(v) {
    return String(v == null ? "" : v).replace(/[&<>"']/g, function (c) {
      return { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c];
    });
  }

  fetch(ctx + "/api/knowledge/graph?speciesId=" + encodeURIComponent(speciesId), { credentials: "same-origin" })
    .then(function (r) {
      if (!r.ok) throw new Error("HTTP " + r.status);
      return r.json();
    })
    .then(function (data) {
      var typeNames = { SPECIES: "物种", HABITAT: "生境", FOOD: "食物" };
      var colors = { SPECIES: "#305847", HABITAT: "#6f9c82", FOOD: "#d4a017" };
      var categories = ["物种", "生境", "食物"];
      var nodes = (data.nodes || []).map(function (n) {
        var cat = typeNames[n.type] || n.type || "其他";
        return {
          id: n.id,
          name: n.name,
          category: cat,
          symbolSize: n.type === "SPECIES" ? 64 : 46,
          itemStyle: { color: colors[n.type] || "#7d9c8c" },
          nodeType: n.type
        };
      });
      // 节点带 id 时，ECharts 的边用 id 匹配节点
      var links = (data.edges || []).map(function (e) {
        return {
          source: e.from,
          target: e.to,
          rel: e.rel,
          note: e.note
        };
      });

      var chart = echarts.init(el);
      chart.setOption({
        color: ["#305847", "#6f9c82", "#d4a017"],
        tooltip: {
          confine: true,
          formatter: function (p) {
            if (p.dataType === "edge") {
              return "<strong>" + esc(p.data.rel) + "</strong>" + (p.data.note ? "<br/>" + esc(p.data.note) : "");
            }
            return esc(p.data.name);
          }
        },
        legend: [{ data: categories, bottom: 0 }],
        series: [{
          type: "graph",
          layout: "force",
          roam: true,
          draggable: true,
          categories: categories.map(function (c) { return { name: c }; }),
          data: nodes,
          links: links,
          force: { repulsion: 320, edgeLength: [90, 170], gravity: 0.08 },
          label: { show: true, position: "inside", fontSize: 11, color: "#ffffff", width: 70, overflow: "break" },
          edgeSymbol: ["none", "arrow"],
          edgeSymbolSize: 8,
          edgeLabel: { show: true, formatter: function (p) { return p.data.rel || ""; }, fontSize: 10, color: "#4b6256" },
          lineStyle: { color: "#9bb8a8", width: 1.6, curveness: 0.08 },
          emphasis: { focus: "adjacency", lineStyle: { width: 3 } }
        }]
      });
      chart.on("click", function (p) {
        if (p.dataType !== "node" || !p.data || !p.data.id) return;
        if (p.data.nodeType === "SPECIES") {
          window.location.href = ctx + "/species/" + encodeURIComponent(speciesId);
        } else {
          window.location.href = ctx + "/knowledge/entity?id=" + encodeURIComponent(p.data.id);
        }
      });
      window.addEventListener("resize", function () { chart.resize(); });
      if ((data.edges || []).length === 0) {
        var tip = document.createElement("p");
        tip.className = "meta";
        tip.textContent = "这个物种暂时没有关系数据。";
        el.parentNode.insertBefore(tip, el.nextSibling);
      }
    })
    .catch(function () {
      el.innerHTML = "<p class='meta'>关系图加载失败，请刷新重试。</p>";
    });
})();
