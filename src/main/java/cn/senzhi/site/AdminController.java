package cn.senzhi.site;

import cn.senzhi.Accounts;
import cn.senzhi.KnowledgeApi;
import cn.senzhi.NatureApi;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** 管理员概览、账号管理、样本与物种管理（蔡元涵分工对应的 JSP 页面）。 */
@Controller
public class AdminController {
  private final NatureApi nature;
  private final KnowledgeApi knowledge;

  public AdminController(NatureApi nature, KnowledgeApi knowledge) {
    this.nature = nature;
    this.knowledge = knowledge;
  }

  /** 概览：统计卡片 + 状态分布 + 近 7 天趋势 + 点位地图 + 最近记录与操作日志。 */
  @GetMapping("/admin")
  public String admin(HttpServletRequest request, Model model) {
    Accounts.require(request, "ADMIN");
    model.addAttribute("section", "admin");
    Map<String, Object> data = nature.admin(request);
    model.addAttribute("data", data);
    model.addAttribute("applies", nature.applies(request));
    prepareCharts(data, model);
    return "admin";
  }

  /** 服务端算好 SVG 图表的坐标：近 7 天折线图 + 点位地图（课程风格，不引图表库）。 */
  @SuppressWarnings("unchecked")
  private void prepareCharts(Map<String, Object> data, Model model) {
    List<Map<String, Object>> trend = (List<Map<String, Object>>) data.get("trend");
    if (trend != null && !trend.isEmpty()) {
      int maxQty = 0;
      for (Map<String, Object> t : trend) {
        maxQty = Math.max(maxQty, ((Number) t.get("qty")).intValue());
      }
      maxQty = Math.max(1, maxQty);
      double w = 640, h = 200;
      double x0 = 46, y0 = 24;
      List<double[]> pts = new ArrayList<>();
      for (int i = 0; i < trend.size(); i++) {
        double x = trend.size() == 1 ? w / 2 : x0 + (w - x0 - 12) * i / (trend.size() - 1);
        double y = h - y0 - (h - y0 * 2) * ((Number) trend.get(i).get("qty")).intValue() / maxQty;
        pts.add(new double[] {x, y});
      }
      model.addAttribute("trendPts", pts);
      model.addAttribute("trendMax", maxQty);
    }
    List<Map<String, Object>> points = (List<Map<String, Object>>) data.get("points");
    if (points != null && !points.isEmpty()) {
      double minLat = 90, maxLat = -90, minLng = 180, maxLng = -180;
      for (Map<String, Object> p : points) {
        double lat = ((Number) p.get("lat")).doubleValue();
        double lng = ((Number) p.get("lng")).doubleValue();
        minLat = Math.min(minLat, lat);
        maxLat = Math.max(maxLat, lat);
        minLng = Math.min(minLng, lng);
        maxLng = Math.max(maxLng, lng);
      }
      // 教学坐标很密集，给地图加一点缓冲，避免全部重叠在一点
      double pad = 0.0008;
      minLat -= pad; maxLat += pad; minLng -= pad; maxLng += pad;
      double rangeLat = Math.max(maxLat - minLat, 0.0001);
      double rangeLng = Math.max(maxLng - minLng, 0.0001);
      double w = 700, h = 340, margin = 46;
      for (Map<String, Object> p : points) {
        double lat = ((Number) p.get("lat")).doubleValue();
        double lng = ((Number) p.get("lng")).doubleValue();
        p.put("mx", Math.round(margin + (lng - minLng) / rangeLng * (w - margin * 2)));
        p.put("my", Math.round(margin + (maxLat - lat) / rangeLat * (h - margin * 2)));
        String result = p.get("result_code") == null ? "NONE" : String.valueOf(p.get("result_code"));
        p.put("color",
            "VERIFIED".equals(result) ? "#2a5c3d"
                : "APPROVED".equals(result) ? "#305847"
                : "EXCEPTION".equals(result) ? "#a04a2f" : "#9aa8a0");
      }
      model.addAttribute("mapPoints", points);
    }
  }

  /** 账号管理：搜索 + 分页 + 停用恢复 + 重置密码 + 批量删除。 */
  @GetMapping("/admin/accounts")
  public String accounts(HttpServletRequest request,
      @RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "0") int offset,
      Model model) {
    Accounts.require(request, "ADMIN");
    model.addAttribute("section", "admin");
    Map<String, Object> data = nature.accountsAdmin(request, q, offset);
    model.addAttribute("acc", data);
    model.addAttribute("q", q);
    model.addAttribute("offset", offset);
    model.addAttribute("roleName",
        Map.of("OBSERVER", "观察者", "EXPERT", "鉴定专家", "RANGER", "调查队员",
            "MANAGER", "带队人", "ADMIN", "管理员"));
    return "admin-accounts";
  }

  /** 停用 / 恢复账号。 */
  @PostMapping("/admin/accounts/{id}/toggle")
  public String toggle(HttpServletRequest request, @PathVariable String id,
      @RequestParam boolean disable, RedirectAttributes redirect) {
    nature.toggleAccount(request, id, Map.of("disable", disable));
    redirect.addFlashAttribute("flash", disable ? "账号已停用。" : "账号已恢复。");
    return "redirect:/admin/accounts";
  }

  /** 重置密码。 */
  @PostMapping("/admin/accounts/{id}/reset")
  public String reset(HttpServletRequest request, @PathVariable String id,
      @RequestParam String password, RedirectAttributes redirect) {
    nature.resetPassword(request, id, Map.of("password", password));
    redirect.addFlashAttribute("flash", "密码已重置。");
    return "redirect:/admin/accounts";
  }

  /** 批量删除账号。 */
  @PostMapping("/admin/accounts/batch-delete")
  public String batchAccounts(HttpServletRequest request,
      @RequestParam(required = false) List<String> ids, RedirectAttributes redirect) {
    Map<String, Object> out =
        nature.deleteAccounts(request, Map.of("ids", ids == null ? List.of() : ids));
    redirect.addFlashAttribute(
        "flash", "已删除 " + out.get("okCount") + " 个，失败 " + out.get("failCount") + " 个。");
    return "redirect:/admin/accounts";
  }

  /** 样本管理：待鉴定样本 + 全量列表 + 批量删除。 */
  @GetMapping("/admin/samples")
  public String samples(HttpServletRequest request,
      @RequestParam(defaultValue = "0") int offset, Model model) {
    Accounts.require(request, "ADMIN");
    model.addAttribute("section", "admin");
    model.addAttribute("stats", knowledge.stats());
    List<Map<String, Object>> items =
        (List<Map<String, Object>>) knowledge.samples("", "", offset).get("items");
    for (Map<String, Object> item : items) {
      item.put("has_file", Accounts.truthy(item.get("has_file")));
    }
    model.addAttribute("items", items);
    model.addAttribute("offset", offset);
    return "admin-samples";
  }

  /** 批量删除样本。 */
  @PostMapping("/admin/samples/batch-delete")
  public String batchSamples(HttpServletRequest request,
      @RequestParam(required = false) List<String> ids, RedirectAttributes redirect) {
    Map<String, Object> out =
        knowledge.deleteSamples(request, Map.of("ids", ids == null ? List.of() : ids));
    redirect.addFlashAttribute(
        "flash", "已删除 " + out.get("okCount") + " 条，失败 " + out.get("failCount") + " 条。");
    return "redirect:/admin/samples";
  }

  /** 物种档案管理：全量列表 + 批量删除。 */
  @GetMapping("/admin/species")
  public String species(HttpServletRequest request, Model model) {
    Accounts.require(request, "ADMIN");
    model.addAttribute("section", "admin");
    model.addAttribute("items", nature.species("", "", "", 80, 0));
    return "admin-species";
  }

  /** 批量删除物种档案。 */
  @PostMapping("/admin/species/batch-delete")
  public String batchSpecies(HttpServletRequest request,
      @RequestParam(required = false) List<String> ids, RedirectAttributes redirect) {
    Map<String, Object> out =
        nature.deleteSpecies(request, Map.of("ids", ids == null ? List.of() : ids));
    redirect.addFlashAttribute(
        "flash", "已删除 " + out.get("okCount") + " 种，失败 " + out.get("failCount") + " 种。");
    return "redirect:/admin/species";
  }

  /** 专家申请审核。 */
  @PostMapping("/admin/applies/{id}/review")
  public String reviewApply(HttpServletRequest request, @PathVariable long id,
      @RequestParam boolean approve, @RequestParam(defaultValue = "") String note,
      RedirectAttributes redirect) {
    nature.reviewApply(request, id, Map.of("approve", approve, "note", note));
    redirect.addFlashAttribute("flash", approve ? "已授权为鉴定专家。" : "申请已退回。");
    return "redirect:/admin";
  }

  /** 数据库浏览。 */
  @GetMapping("/admin/db")
  public String db(HttpServletRequest request,
      @RequestParam(defaultValue = "account") String table, Model model) {
    Accounts.require(request, "ADMIN");
    model.addAttribute("section", "admin");
    model.addAttribute("data", nature.dbView(request, table));
    return "admin-db";
  }
}
