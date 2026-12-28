package cn.senzhi.site;

import cn.senzhi.Accounts;
import cn.senzhi.KnowledgeApi;
import cn.senzhi.NatureApi;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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
  private final org.springframework.jdbc.core.JdbcTemplate db;

  public AdminController(NatureApi nature, KnowledgeApi knowledge,
      org.springframework.jdbc.core.JdbcTemplate db) {
    this.nature = nature;
    this.knowledge = knowledge;
    this.db = db;
  }

  /** 概览：统计卡片 + 状态分布 + 近 N 天趋势 + 作业区地图（点击联动）+ 筛选（类别/单位/作业区/日期）。 */
  @GetMapping("/admin")
  public String admin(HttpServletRequest request,
      @RequestParam(defaultValue = "") String kind,
      @RequestParam(defaultValue = "") String org,
      @RequestParam(defaultValue = "") String area,
      @RequestParam(defaultValue = "30") int days, Model model) {
    Accounts.require(request, "ADMIN");
    model.addAttribute("section", "admin");
    model.addAttribute("kind", kind);
    model.addAttribute("org", org);
    model.addAttribute("area", area);
    model.addAttribute("days", days);
    model.addAttribute("orgs", db.queryForList(
        "select distinct org_code from account where deleted=false order by org_code"));
    model.addAttribute("areaList", db.queryForList(
        "select id,name from work_area where deleted=false order by name"));
    Map<String, Object> data = nature.admin(request, kind, org, area, days);
    model.addAttribute("data", data);
    model.addAttribute("applies", nature.applies(request));
    model.addAttribute(
        "units",
        db.queryForList(
            "select u.org_code,u.name,u.intro,"
                + " (select count(*) from account a where a.org_code=u.org_code and a.deleted=false) as member_count,"
                + " (select count(*) from field_task t where t.org_code=u.org_code and t.deleted=false) as task_count"
                + " from unit u where u.deleted=false order by u.org_code"));
    model.addAttribute(
        "suggestions",
        db.queryForList(
            "select g.id,g.species_id,s.cn as species_cn,g.field_name,g.new_text,g.state_code,g.review_note,"
                + " a.display_name as suggester,"
                + " date_format(g.created_at,'%Y-%m-%d %H:%i') as created"
                + " from species_suggestion g join species s on s.id=g.species_id"
                + " join account a on a.id=g.suggester_id"
                + " order by case when g.state_code='PENDING' then 0 else 1 end, g.id desc"));
    prepareCharts(data, model);
    // 点击地图中的作业区 → 联动展示该作业区的任务、点位与统计
    String areaId = Accounts.text(area, 50);
    if (!areaId.isBlank()) {
      List<Map<String, Object>> areaRows =
          db.queryForList("select * from work_area where id=? and deleted=false", areaId);
      if (!areaRows.isEmpty()) {
        model.addAttribute("filterArea", areaRows.get(0));
        model.addAttribute("areaTasks", db.queryForList(
            "select t.id,t.title,t.state_code,t.task_mode,a.display_name as worker,"
                + " date_format(t.created_at,'%Y-%m-%d %H:%i') as created"
                + " from field_task t left join account a on a.id=t.worker_id"
                + " where t.area_id=? and t.deleted=false order by t.created_at desc", areaId));
        model.addAttribute("areaPointCount", db.queryForObject(
            "select count(*) from field_point p join field_task t on t.id=p.task_id"
                + " where t.area_id=? and t.deleted=false", Integer.class, areaId));
        model.addAttribute("areaVisitCount", db.queryForObject(
            "select count(*) from field_visit v join field_point p on p.id=v.point_id"
                + " join field_task t on t.id=p.task_id where t.area_id=? and t.deleted=false",
            Integer.class, areaId));
      }
    }
    return "admin";
  }

  /** 服务端算好 SVG 图表的坐标：近 7 天折线图 + 作业区地图（课程风格，不引图表库）。 */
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
    // 地图：先把所有作业区边界解析成坐标点，和任务点位、观察点位一起算投影范围
    List<Map<String, Object>> points = (List<Map<String, Object>>) data.get("points");
    List<Map<String, Object>> obsPoints = (List<Map<String, Object>>) data.get("obsPoints");
    List<Map<String, Object>> areaShapes = (List<Map<String, Object>>) data.get("areaShapes");
    List<double[]> rawLatLng = new ArrayList<>();
    for (Map<String, Object> p : points) {
      rawLatLng.add(new double[] {((Number) p.get("lat")).doubleValue(), ((Number) p.get("lng")).doubleValue()});
    }
    for (Map<String, Object> p : obsPoints) {
      rawLatLng.add(new double[] {((Number) p.get("lat")).doubleValue(), ((Number) p.get("lng")).doubleValue()});
    }
    List<Map<String, Object>> drawnAreas = new ArrayList<>();
    if (areaShapes != null) {
      for (Map<String, Object> shape : areaShapes) {
        List<double[]> corners = boundaryCorners(shape);
        for (double[] c : corners) {
          rawLatLng.add(c);
        }
        Map<String, Object> area = new LinkedHashMap<>();
        area.put("id", shape.get("id"));
        area.put("name", shape.get("name"));
        area.put("corners", corners);
        drawnAreas.add(area);
      }
    }
    if (!rawLatLng.isEmpty()) {
      double minLat = 90, maxLat = -90, minLng = 180, maxLng = -180;
      for (double[] c : rawLatLng) {
        minLat = Math.min(minLat, c[0]);
        maxLat = Math.max(maxLat, c[0]);
        minLng = Math.min(minLng, c[1]);
        maxLng = Math.max(maxLng, c[1]);
      }
      double pad = 0.0008;
      minLat -= pad; maxLat += pad; minLng -= pad; maxLng += pad;
      double rangeLat = Math.max(maxLat - minLat, 0.0001);
      double rangeLng = Math.max(maxLng - minLng, 0.0001);
      double w = 700, h = 340, margin = 46;
      for (Map<String, Object> area : drawnAreas) {
        StringBuilder sb = new StringBuilder();
        double sumLat = 0, sumLng = 0;
        for (double[] c : (List<double[]>) area.get("corners")) {
          double[] xy = project(c[0], c[1], minLat, maxLat, minLng, maxLng, w, h, margin);
          sb.append(Math.round(xy[0])).append(",").append(Math.round(xy[1])).append(" ");
          sumLat += c[0];
          sumLng += c[1];
        }
        area.put("polygon", sb.toString().strip());
        // 名称标签放在边界中心
        double[] xy =
            project(
                sumLat / ((List<double[]>) area.get("corners")).size(),
                sumLng / ((List<double[]>) area.get("corners")).size(),
                minLat, maxLat, minLng, maxLng, w, h, margin);
        area.put("labelX", Math.round(xy[0]));
        area.put("labelY", Math.round(xy[1]));
      }
      for (Map<String, Object> p : points) {
        double[] xy =
            project(
                ((Number) p.get("lat")).doubleValue(),
                ((Number) p.get("lng")).doubleValue(),
                minLat, maxLat, minLng, maxLng, w, h, margin);
        p.put("mx", Math.round(xy[0]));
        p.put("my", Math.round(xy[1]));
        String result = p.get("result_code") == null ? "NONE" : String.valueOf(p.get("result_code"));
        p.put("color",
            "VERIFIED".equals(result) ? "#2a5c3d"
                : "APPROVED".equals(result) ? "#305847"
                : "EXCEPTION".equals(result) ? "#a04a2f" : "#9aa8a0");
      }
      // 观察记录点位（菱形，蓝色），点击进入观察详情
      for (Map<String, Object> p : obsPoints) {
        double[] xy =
            project(
                ((Number) p.get("lat")).doubleValue(),
                ((Number) p.get("lng")).doubleValue(),
                minLat, maxLat, minLng, maxLng, w, h, margin);
        p.put("mx", Math.round(xy[0]));
        p.put("my", Math.round(xy[1]));
      }
    }
    model.addAttribute("mapAreas", drawnAreas);
    model.addAttribute("mapPoints", points);
    model.addAttribute("mapObsPoints", obsPoints);
  }

  /** 经纬度投影到 SVG 画布坐标：先按整体范围归一化，再乘画布宽高。 */
  private static double[] project(double lat, double lng,
      double minLat, double maxLat, double minLng, double maxLng,
      double w, double h, double margin) {
    double rangeLat = Math.max(maxLat - minLat, 0.0001);
    double rangeLng = Math.max(maxLng - minLng, 0.0001);
    double x = margin + (lng - minLng) / rangeLng * (w - margin * 2);
    double y = margin + (maxLat - lat) / rangeLat * (h - margin * 2);
    return new double[] {x, y};
  }

  /** 把作业区边界 JSON 转成顶点列表（矩形 4 点、圆形近似 24 边形、多边形原样）。 */
  private List<double[]> boundaryCorners(Map<String, Object> shape) {
    List<double[]> corners = new ArrayList<>();
    try {
      JsonNode b = new ObjectMapper().readTree((String) shape.get("boundary_json"));
      String type = b.path("type").asText("");
      if ("rect".equals(type)) {
        double lat1 = b.path("lat1").asDouble();
        double lng1 = b.path("lng1").asDouble();
        double lat2 = b.path("lat2").asDouble();
        double lng2 = b.path("lng2").asDouble();
        corners.add(new double[] {lat1, lng1});
        corners.add(new double[] {lat1, lng2});
        corners.add(new double[] {lat2, lng2});
        corners.add(new double[] {lat2, lng1});
      } else if ("circle".equals(type)) {
        double clat = ((Number) shape.get("center_lat")).doubleValue();
        double clng = ((Number) shape.get("center_lng")).doubleValue();
        double radius = b.path("radius").asDouble();
        double dLat = radius / 111000.0;
        double dLng = radius / (111000.0 * Math.cos(Math.toRadians(clat)));
        for (int i = 0; i < 24; i++) {
          double angle = 2 * Math.PI * i / 24;
          corners.add(new double[] {clat + dLat * Math.sin(angle), clng + dLng * Math.cos(angle)});
        }
      } else if ("polygon".equals(type)) {
        for (JsonNode v : b.path("vertices")) {
          corners.add(new double[] {v.path("lat").asDouble(), v.path("lng").asDouble()});
        }
      }
    } catch (Exception ignore) {
      // 边界解析失败就跳过这个作业区
    }
    return corners;
  }

  /** 账号管理：筛选（关键词/角色/状态/单位）+ 分页 + 统计 + 停用恢复 + 重置密码 + 批量删除。 */
  @GetMapping("/admin/accounts")
  public String accounts(HttpServletRequest request,
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "") String role,
      @RequestParam(defaultValue = "") String status,
      @RequestParam(defaultValue = "") String org,
      @RequestParam(defaultValue = "0") int offset, Model model) {
    Accounts.require(request, "ADMIN");
    model.addAttribute("section", "admin");
    Map<String, Object> data = nature.accountsAdmin(request, q, role, status, org, offset);
    model.addAttribute("acc", data);
    model.addAttribute("q", q);
    model.addAttribute("role", role);
    model.addAttribute("status", status);
    model.addAttribute("org", org);
    model.addAttribute("offset", data.get("offset"));
    model.addAttribute("roleName",
        Map.of("OBSERVER", "观察者", "EXPERT", "鉴定专家", "RANGER", "调查队员",
            "MANAGER", "带队人", "ADMIN", "管理员"));
    model.addAttribute("applies", nature.applies(request));
    return "admin-accounts";
  }

  /** 停用 / 恢复账号。 */
  @PostMapping("/admin/accounts/{id}/toggle")
  public String toggle(HttpServletRequest request, @PathVariable String id,
      @RequestParam boolean disable, RedirectAttributes redirect) {
    nature.toggleAccount(request, id, Map.of("disabled", disable));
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

  /** 样本管理：待鉴定样本 + 全量列表 + 筛选（物种/介质）+ 批量删除。 */
  @GetMapping("/admin/samples")
  public String samples(HttpServletRequest request,
      @RequestParam(defaultValue = "") String species,
      @RequestParam(defaultValue = "") String media,
      @RequestParam(defaultValue = "0") int offset, Model model) {
    Accounts.require(request, "ADMIN");
    model.addAttribute("section", "admin");
    model.addAttribute("species", species);
    model.addAttribute("media", media);
    model.addAttribute("stats", knowledge.stats());
    List<Map<String, Object>> items =
        (List<Map<String, Object>>) knowledge.samples(species, media, offset).get("items");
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

  /** 专家申请审核（from=accounts 时处理完回账号管理页）。 */
  @PostMapping("/admin/applies/{id}/review")
  public String reviewApply(HttpServletRequest request, @PathVariable long id,
      @RequestParam boolean approve, @RequestParam(defaultValue = "") String note,
      @RequestParam(defaultValue = "") String from, RedirectAttributes redirect) {
    nature.reviewApply(request, id, Map.of("approve", approve, "note", note));
    redirect.addFlashAttribute("flash", approve ? "已授权为鉴定专家。" : "申请已退回。");
    return "accounts".equals(from) ? "redirect:/admin/accounts" : "redirect:/admin";
  }

  /** 审核物种条目修改建议：通过则更新公开资料，退回则记录原因。 */
  @PostMapping("/admin/suggestions/{id}/review")
  public String reviewSuggestion(HttpServletRequest request, @PathVariable long id,
      @RequestParam boolean approve, @RequestParam(defaultValue = "") String note,
      RedirectAttributes redirect) {
    Accounts.require(request, "ADMIN");
    List<Map<String, Object>> rows =
        db.queryForList("select * from species_suggestion where id=?", id);
    if (rows.isEmpty()) {
      throw Accounts.missing();
    }
    Map<String, Object> s = rows.get(0);
    if (!"PENDING".equals(s.get("state_code"))) {
      throw Accounts.conflict("该建议已处理");
    }
    if (approve) {
      // 只允许更新三个白名单字段，避免任意 SQL 拼接
      Map<String, String> columns = Map.of("clue", "clue", "habitat", "habitat", "source", "source");
      String column = columns.get(String.valueOf(s.get("field_name")));
      if (column != null) {
        db.update(
            "update species set " + column + "=? where id=?",
            s.get("new_text"), s.get("species_id"));
      }
      db.update("update species_suggestion set state_code='APPROVED' where id=?", id);
      redirect.addFlashAttribute("flash", "建议已采纳，物种资料已更新。");
    } else {
      db.update(
          "update species_suggestion set state_code='REJECTED',review_note=? where id=?",
          Accounts.text(note, 400), id);
      redirect.addFlashAttribute("flash", "建议已退回。");
    }
    return "redirect:/admin";
  }

  /** 角色授权（增加/删除权限）：委托 NatureApi.changeRole 统一校验并记录操作日志。 */
  @PostMapping("/admin/accounts/{id}/role")
  public String changeRole(HttpServletRequest request, @PathVariable String id,
      @RequestParam String roleCode, RedirectAttributes redirect) {
    nature.changeRole(request, id, Map.of("roleCode", roleCode));
    redirect.addFlashAttribute("flash", "权限已更新。");
    return "redirect:/admin/accounts";
  }

  /** 编辑账号资料（登录名、姓名、所属单位）：委托 NatureApi.updateAccount 校验并写操作日志。 */
  @PostMapping("/admin/accounts/{id}/update")
  public String updateAccount(HttpServletRequest request, @PathVariable String id,
      @RequestParam String username, @RequestParam String displayName,
      @RequestParam String orgCode, RedirectAttributes redirect) {
    nature.updateAccount(
        request, id,
        Map.of("username", username, "displayName", displayName, "orgCode", orgCode));
    redirect.addFlashAttribute("flash", "账号资料已更新。");
    return "redirect:/admin/accounts";
  }

  /** 新建单位。 */
  @PostMapping("/admin/units")
  public String createUnit(HttpServletRequest request, @RequestParam String orgCode,
      @RequestParam String name, @RequestParam(defaultValue = "") String intro,
      RedirectAttributes redirect) {
    Accounts.require(request, "ADMIN");
    if (!orgCode.matches("[A-Za-z0-9_-]{2,50}")) {
      throw Accounts.bad("单位代码用 2–50 位字母、数字、下划线或连字符");
    }
    try {
      db.update("insert into unit(org_code,name,intro) values(?,?,?)", orgCode, name,
          Accounts.text(intro, 300));
    } catch (org.springframework.dao.DuplicateKeyException e) {
      throw Accounts.conflict("单位代码已存在");
    }
    redirect.addFlashAttribute("flash", "单位已创建。");
    return "redirect:/admin";
  }

  /** 日志列表：按操作人 / 业务类型筛选（任务书 8(2)）。 操作日志页*/
  @GetMapping("/admin/logs")
  public String logs(HttpServletRequest request,
      @RequestParam(defaultValue = "") String who, @RequestParam(defaultValue = "") String action,
      @RequestParam(defaultValue = "0") int offset, Model model) {
    Accounts.require(request, "ADMIN");
    model.addAttribute("section", "admin");
    model.addAttribute("who", who);
    model.addAttribute("action", action);
    model.addAttribute("offset", offset);
    StringBuilder sql =
        new StringBuilder(
            "select id,who,action_name,request_path,"
                + " date_format(created_at,'%Y-%m-%d %H:%i:%s') as created"
                + " from operation_log where 1=1");
    List<Object> args = new ArrayList<>();
    if (!who.isBlank()) {
      sql.append(" and who like ?");
      args.add("%" + who + "%");
    }
    if (!action.isBlank()) {
      sql.append(" and action_name like ?");
      args.add("%" + action + "%");
    }
    int total = db.queryForObject("select count(*) from (" + sql + ") t", Integer.class, args.toArray());
    sql.append(" order by id desc limit 20 offset ?");
    args.add(Math.max(0, offset));
    model.addAttribute("items", db.queryForList(sql.toString(), args.toArray()));
    model.addAttribute("total", total);
    return "admin-logs";
  }

  /** 数据库浏览（每页 50 行，可翻页看全表）。 */
  @GetMapping("/admin/db")
  public String db(HttpServletRequest request,
      @RequestParam(defaultValue = "account") String table,
      @RequestParam(defaultValue = "0") int offset, Model model) {
    Accounts.require(request, "ADMIN");
    model.addAttribute("section", "admin");
    model.addAttribute("data", nature.dbView(request, table, offset));
    return "admin-db";
  }
}
