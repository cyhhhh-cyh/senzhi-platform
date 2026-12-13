package cn.senzhi.site;

import cn.senzhi.KnowledgeApi;
import cn.senzhi.NatureApi;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** 知识关系图谱（张悦文分工对应的 JSP 页面，服务端生成 SVG）。 */
@Controller
public class KnowledgeController {
  private final KnowledgeApi knowledge;
  private final NatureApi nature;

  public KnowledgeController(KnowledgeApi knowledge, NatureApi nature) {
    this.knowledge = knowledge;
    this.nature = nature;
  }

  /** 图谱页：选一个物种，展示它与知识实体的关系（服务端计算节点坐标画 SVG）。 */
  @GetMapping("/knowledge")
  public String graph(@RequestParam(defaultValue = "") String speciesId, Model model) {
    model.addAttribute("section", "qa");
    model.addAttribute("speciesList", nature.species("", "", "", 80, 0));
    if (!speciesId.isBlank()) {
      model.addAttribute("speciesId", speciesId);
      Map<String, Object> graph = knowledge.graph(speciesId);
      List<Map<String, Object>> nodes = new ArrayList<>();
      @SuppressWarnings("unchecked")
      List<Map<String, Object>> rawNodes = (List<Map<String, Object>>) graph.get("nodes");
      @SuppressWarnings("unchecked")
      List<Map<String, Object>> edges = (List<Map<String, Object>>) graph.get("edges");
      int n = Math.max(1, rawNodes.size() - 1);
      for (int i = 0; i < rawNodes.size(); i++) {
        Map<String, Object> node = new LinkedHashMap<>(rawNodes.get(i));
        if (i == 0) {
          node.put("x", 300);
          node.put("y", 170);
        } else {
          double angle = 2 * Math.PI * (i - 1) / n - Math.PI / 2;
          node.put("x", Math.round(300 + 190 * Math.cos(angle)));
          node.put("y", Math.round(170 + 110 * Math.sin(angle)));
        }
        nodes.add(node);
      }
      model.addAttribute("nodes", nodes);
      model.addAttribute("edges", edges);
    }
    return "knowledge";
  }

  /** 点知识实体：列出关联物种。 */
  @GetMapping("/knowledge/entity")
  public String entity(@RequestParam String id, Model model) {
    model.addAttribute("section", "qa");
    model.addAttribute("speciesList", nature.species("", "", "", 80, 0));
    model.addAttribute("entityId", id);
    model.addAttribute("related", knowledge.entitySpecies(id));
    return "knowledge";
  }
}
