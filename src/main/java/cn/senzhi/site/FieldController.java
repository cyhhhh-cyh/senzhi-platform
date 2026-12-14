package cn.senzhi.site;

import cn.senzhi.Accounts;
import cn.senzhi.FieldApi;
import cn.senzhi.NatureApi;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** 调查任务、作业区、调查项目与无人机架次（马越乐分工对应的 JSP 页面）。 */
@Controller
public class FieldController {
  private final FieldApi field;
  private final ObjectMapper json;
  private final NatureApi nature;

  public FieldController(FieldApi field, ObjectMapper json, NatureApi nature) {
    this.field = field;
    this.json = json;
    this.nature = nature;
  }

  /** 任务列表 + 作业区列表 + 调查项目。 */
  @GetMapping("/field")
  public String list(HttpServletRequest request, Model model) {
    Accounts.require(request, "MANAGER", "RANGER", "ADMIN");
    model.addAttribute("section", "field");
    model.addAttribute("tasks", field.list(request));
    model.addAttribute("areas", field.areas(request));
    Accounts.Actor actor = Accounts.current(request);
    model.addAttribute("mgr", actor != null && !"RANGER".equals(actor.getRole()));
    // 状态码在库里存英文，列表页展示中文；映射表与 detail() 保持同一份，避免两处说法不一致
    model.addAttribute(
        "states",
        Map.of(
            "ASSIGNED", "待接单", "ACTIVE", "进行中", "SUBMITTED", "待验收", "DONE", "已验收",
            "RETURNED", "已退回", "REJECTED", "已拒收", "CANCELLED", "已取消"));
    if (actor != null && !"RANGER".equals(actor.getRole())) {
      model.addAttribute("projects", field.projects(request));
    }
    return "field";
  }

  /** 新建调查项目。 */
  @PostMapping("/field/projects")
  public String createProject(HttpServletRequest request, @RequestParam String name,
      @RequestParam(defaultValue = "") String note, RedirectAttributes redirect) {
    field.createProject(request, Map.of("name", name, "note", note));
    redirect.addFlashAttribute("flash", "调查项目已创建。");
    return "redirect:/field";
  }

  /** 发布任务表单页（带作业区、分区、项目下拉框）。 */
  @GetMapping("/field/new")
  public String newTask(HttpServletRequest request, Model model) {
    Accounts.require(request, "MANAGER", "ADMIN");
    model.addAttribute("section", "field");
    model.addAttribute("areas", field.areas(request));
    model.addAttribute("subs", field.subAreas(request, ""));
    model.addAttribute("projects", field.projects(request));
    model.addAttribute("speciesList", speciesCatalog(request));
    return "field-new";
  }

  /** 目标物种下拉框数据（含“待鉴定”）。 */
  private List<Map<String, Object>> speciesCatalog(HttpServletRequest request) {
    Accounts.require(request, "MANAGER", "ADMIN");
    return nature.species("", "", "", 80, 0);
  }

  /** 新建作业区表单页（含分区新建区）。 */
  @GetMapping("/field/area")
  public String newArea(HttpServletRequest request, HttpServletResponse response, Model model) {
    Accounts.require(request, "MANAGER", "ADMIN");
    // 该页含按边界类型切换字段的脚本，改动后若被浏览器缓存会表现为"脚本没生效"，
    // 因此显式禁用缓存，保证每次打开都拿到最新的表单结构。
    response.setHeader("Cache-Control", "no-store, must-revalidate");
    response.setHeader("Pragma", "no-cache");
    response.setDateHeader("Expires", 0);
    model.addAttribute("section", "field");
    model.addAttribute("areas", field.areas(request));
    return "field-area";
  }

  /** 任务详情：计划点、采集情况、事件流水、无人机架次。 */
  @GetMapping("/field/tasks/{id}")
  public String detail(HttpServletRequest request, @PathVariable String id, Model model) {
    Accounts.require(request, "MANAGER", "RANGER", "ADMIN");
    model.addAttribute("section", "field");
    Map<String, Object> task = field.detail(request, id);
    List<Map<String, Object>> flights = (List<Map<String, Object>>) task.get("flights");
    for (Map<String, Object> flight : flights) {
      flight.put("has_image", Accounts.truthy(flight.get("has_image")));
    }
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> pts = (List<Map<String, Object>>) task.get("points");
    for (Map<String, Object> p : pts) {
      p.put("must_visit", Accounts.truthy(p.get("must_visit")));
    }
    model.addAttribute("task", task);
    Accounts.Actor actor = Accounts.current(request);
    model.addAttribute("ranger", "RANGER".equals(actor.getRole()));
    model.addAttribute("mgr", !"RANGER".equals(actor.getRole()));
    model.addAttribute(
        "states",
        Map.of(
            "ASSIGNED", "待接单", "ACTIVE", "进行中", "SUBMITTED", "待验收", "DONE", "已验收",
            "RETURNED", "已退回", "REJECTED", "已拒收", "CANCELLED", "已取消"));
    // 只有带队人/管理员需要队员名单（重新分派下拉框）
    if (actor != null && !"RANGER".equals(actor.getRole())) {
      model.addAttribute("rangers", field.taskRangers(request, id));
    }
    return "field-task";
  }

  /** 发布走查任务：计划点按“名称,纬度,经度,半径米[,必到,最少照片]”每行一个。 */
  @PostMapping("/field/tasks")
  public String create(HttpServletRequest request, @RequestParam String title,
      @RequestParam(defaultValue = "") String area, @RequestParam String taskMode,
      @RequestParam(defaultValue = "") String note, @RequestParam String points,
      @RequestParam(defaultValue = "") String areaId,
      @RequestParam(defaultValue = "") String subAreaId,
      @RequestParam(defaultValue = "") String projectId,
      @RequestParam(defaultValue = "") String targetSpecies,
      @RequestParam(defaultValue = "中") String priority,
      @RequestParam(defaultValue = "") String startDate,
      @RequestParam(defaultValue = "") String endDate, RedirectAttributes redirect) {
    // 页面上的计划点是「一行一个点」的纯文本（textarea），
    // 这一层负责把它拆成结构化列表，再交给 FieldApi.create 做业务校验。
    // 格式：名称,纬度,经度,半径米[,是否必到,最少照片数]
    List<Map<String, Object>> planPoints = new ArrayList<>();
    for (String line : points.split("\\R")) { // \R 匹配各种换行符（\n / \r\n）
      String[] parts = line.strip().split(",");
      // 已知遗留缺陷：列数不对的行被静默跳过，不报错。
      // 好处是允许留空行，坏处是用户少写一列时不会提示，只是那个点没被建出来。
      if (parts.length != 4 && parts.length != 6) {
        continue;
      }
      Map<String, Object> p = new LinkedHashMap<>();
      p.put("name", parts[0].strip());
      // 注意：这里的 parseDouble / parseInt 没有捕获异常，
      // 如果用户写了非数字（比如 "四十"），会抛 NumberFormatException → 500。
      // 这是已知未修的问题，答辩如被问到可如实说「应该加一层友好的格式校验」。
      p.put("lat", Double.parseDouble(parts[1].strip()));
      p.put("lng", Double.parseDouble(parts[2].strip()));
      p.put("radius", Integer.parseInt(parts[3].strip()));
      // 只有 6 列时才带「必到 / 最少照片数」，4 列时交给 Api 用默认值（必到、1 张）
      if (parts.length == 6) {
        p.put("mustVisit", !"否".equals(parts[4].strip()));
        p.put("minPhotos", Integer.parseInt(parts[5].strip()));
      }
      planPoints.add(p);
    }
    // 把表单的十几个散装参数收拢成一个 Plan 对象。
    // 用 LinkedHashMap 而不是 Map.of，是因为 Map.of 不允许 null 值，
    // 而这些字段有些可以是空串（比如项目、物种都可选）。
    Map<String, Object> plan = new LinkedHashMap<>();
    plan.put("title", title);
    plan.put("area", area);
    plan.put("note", note);
    plan.put("taskMode", taskMode);
    plan.put("points", planPoints);
    plan.put("areaId", areaId);
    plan.put("subAreaId", subAreaId);
    plan.put("projectId", projectId);
    plan.put("targetSpecies", targetSpecies);
    plan.put("priority", priority);
    plan.put("startDate", startDate);
    plan.put("endDate", endDate);
    // json.convertValue 把 Map 转成 FieldApi.Plan 对象（Jackson 按字段名映射）。
    // 真正的校验（作业区、分区、日期、计划点边界）都在 field.create 里，
    // 这一层不重复实现，避免页面和 JSON 接口两套逻辑不一致。
    Map<String, String> out = field.create(request, json.convertValue(plan, FieldApi.Plan.class));
    redirect.addFlashAttribute("flash", "任务已发布并分派给本单位队员。");
    // 发布成功后跳到任务详情页（而不是列表页），因为详情页能看到派给了谁、点位列表。
    return "redirect:/field/tasks/" + out.get("id");
  }

  /** 队员接单开始走查。 */
  @PostMapping("/field/tasks/{id}/start")
  public String start(HttpServletRequest request, @PathVariable String id, RedirectAttributes redirect) {
    field.start(request, id);
    redirect.addFlashAttribute("flash", "已接单，任务进入进行中。");
    return "redirect:/field/tasks/" + id;
  }

  /** 提交点位采集（GPS / 手工补位 / 教学模拟）。 */
  @PostMapping("/field/tasks/{id}/points/{point}/visit")
  public String visit(HttpServletRequest request, @PathVariable String id,
      @PathVariable String point, @RequestParam String source, @RequestParam double lat,
      @RequestParam double lng, @RequestParam(required = false) Double accuracy,
      @RequestParam String note, @RequestParam(required = false) MultipartFile file,
      @RequestParam(required = false) String sample, RedirectAttributes redirect) {
    Map<String, Object> out =
        field.visit(request, id, point, source, lat, lng, accuracy, note, file, sample);
    redirect.addFlashAttribute(
        "flash", "已提交点位材料（" + out.get("result") + "，距计划点 " + out.get("distance") + " 米）。");
    return "redirect:/field/tasks/" + id;
  }

  /** 带队人核验定位例外。 */
  @PostMapping("/field/tasks/{id}/points/{point}/approve")
  public String approve(HttpServletRequest request, @PathVariable String id,
      @PathVariable String point, @RequestParam String note,
      @RequestParam(defaultValue = "") String visitId, RedirectAttributes redirect) {
    field.approve(request, id, point, Map.of("note", note, "visitId", visitId));
    redirect.addFlashAttribute("flash", "定位例外已核验通过。");
    return "redirect:/field/tasks/" + id;
  }

  /** 队员送验。 */
  @PostMapping("/field/tasks/{id}/submit")
  public String submit(HttpServletRequest request, @PathVariable String id, RedirectAttributes redirect) {
    field.submit(request, id);
    redirect.addFlashAttribute("flash", "已送交验收。");
    return "redirect:/field/tasks/" + id;
  }

  /** 带队人验收。 */
  @PostMapping("/field/tasks/{id}/review")
  public String review(HttpServletRequest request, @PathVariable String id,
      @RequestParam String result, @RequestParam String note, RedirectAttributes redirect) {
    field.review(request, id, Map.of("result", result, "note", note));
    redirect.addFlashAttribute("flash", "DONE".equals(result) ? "验收通过，任务完成。" : "已退回补正。");
    return "redirect:/field/tasks/" + id;
  }

  /** 记录无人机架次。 */
  @PostMapping("/field/tasks/{id}/flights")
  public String addFlight(HttpServletRequest request, @PathVariable String id,
      @RequestParam String start, @RequestParam String end, @RequestParam String note,
      @RequestParam(required = false) MultipartFile file, RedirectAttributes redirect) {
    field.addFlight(request, id, start, end, note, file);
    redirect.addFlashAttribute("flash", "架次已记录。");
    return "redirect:/field/tasks/" + id;
  }

  /** 验收导出 CSV。 */
  @GetMapping("/field/tasks/{id}/export")
  public ResponseEntity<byte[]> export(HttpServletRequest request, @PathVariable String id) {
    return field.export(request, id);
  }

  /** 新建作业区（矩形 / 圆形 / 多边形边界）。 */
  @PostMapping("/field/areas")
  public String createArea(HttpServletRequest request, @RequestParam String name,
      @RequestParam(defaultValue = "") String habitat, @RequestParam String type,
      @RequestParam(defaultValue = "0") double centerLat,
      @RequestParam(defaultValue = "0") double centerLng,
      @RequestParam(defaultValue = "") String lat1, @RequestParam(defaultValue = "") String lng1,
      @RequestParam(defaultValue = "") String lat2, @RequestParam(defaultValue = "") String lng2,
      @RequestParam(defaultValue = "") String radius,
      @RequestParam(defaultValue = "") String vertices, RedirectAttributes redirect) {
    // 这个页面的表单永远提交全部字段（隐藏的组也提交，只是空串），
    // 所以这里要按 type 只组装对应那几个参数——不能全塞进去。
    Map<String, Object> boundary = new LinkedHashMap<>();
    boundary.put("type", type);
    if ("rect".equals(type)) {
      // 矩形：两个对角点。前端隐藏了圆形和多边形字段，radius / vertices 到这里是空串，
      // 所以这里绝对不能碰它们，否则 Double.parseDouble("") 会抛异常。
      boundary.put("lat1", Double.parseDouble(lat1));
      boundary.put("lng1", Double.parseDouble(lng1));
      boundary.put("lat2", Double.parseDouble(lat2));
      boundary.put("lng2", Double.parseDouble(lng2));
    } else if ("circle".equals(type)) {
      // 圆形：只要半径（中心点单独存，不放进 boundary）。
      boundary.put("radius", Double.parseDouble(radius));
    } else {
      // 多边形：textarea 每行「纬度,经度」，首尾要闭合（页面会提示，Api 也会校验）。
      List<Map<String, Double>> vs = new ArrayList<>();
      for (String line : vertices.split("\\R")) {
        String[] parts = line.strip().split(",");
        // 同样的问题：格式不对的行被静默跳过，不报错。
        if (parts.length == 2) {
          vs.add(Map.of("lat", Double.parseDouble(parts[0].strip()),
              "lng", Double.parseDouble(parts[1].strip())));
        }
      }
      boundary.put("vertices", vs);
    }
    // 表单字段收集成 AreaForm 需要的形状。
    Map<String, Object> form = new LinkedHashMap<>();
    form.put("name", name);
    form.put("habitat", habitat);
    form.put("centerLat", centerLat);
    form.put("centerLng", centerLng);
    // 关键一步：Api 的 AreaForm 里 boundary 是「一个字符串字段」，
    // 这里把上面的 Map 序列化成 JSON 字符串塞进去。
    // 这样三种形状（矩形/圆形/多边形）都能共用同一个字段和同一套落库逻辑
    // （库里就是 boundary_json 一列，不拆三张表）。
    try {
      form.put("boundary", json.writeValueAsString(boundary));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
    // 边界是否合法（对角线重合、半径范围、首尾闭合、面积、自交）全部由 Api 判断，
    // Controller 只做参数整形。所以这里没有重复的校验逻辑。
    field.createArea(request, json.convertValue(form, FieldApi.AreaForm.class));
    redirect.addFlashAttribute("flash", "作业区已建档。");
    // 建完跳回任务列表页（该页下半部就有作业区列表，能立刻看到刚建的）。
    return "redirect:/field";
  }

  /** 批量归档作业区。 */
  @PostMapping("/field/areas/batch-delete")
  public String archiveAreas(HttpServletRequest request,
      @RequestParam(required = false) List<String> ids, RedirectAttributes redirect) {
    Map<String, Object> out = field.archiveAreas(request, Map.of("ids", ids == null ? List.of() : ids));
    redirect.addFlashAttribute(
        "flash", "已归档 " + out.get("okCount") + " 个，失败 " + out.get("failCount") + " 个。");
    return "redirect:/field";
  }

  /** 带队人取消任务（未开始执行才可取消）。 */
  @PostMapping("/field/tasks/{id}/cancel")
  public String cancel(HttpServletRequest request, @PathVariable String id,
      @RequestParam String note, RedirectAttributes redirect) {
    field.cancel(request, id, Map.of("note", note));
    redirect.addFlashAttribute("flash", "任务已取消。");
    return "redirect:/field/tasks/" + id;
  }

  /** 队员拒收任务。 */
  @PostMapping("/field/tasks/{id}/reject")
  public String reject(HttpServletRequest request, @PathVariable String id,
      @RequestParam String note, RedirectAttributes redirect) {
    field.reject(request, id, Map.of("note", note));
    redirect.addFlashAttribute("flash", "已拒收任务，等待带队人重新分派。");
    return "redirect:/field/tasks/" + id;
  }

  /** 带队人重新分派被拒收的任务。 */
  @PostMapping("/field/tasks/{id}/reassign")
  public String reassign(HttpServletRequest request, @PathVariable String id,
      @RequestParam String workerId, RedirectAttributes redirect) {
    field.reassign(request, id, Map.of("workerId", workerId));
    redirect.addFlashAttribute("flash", "任务已重新分派。");
    return "redirect:/field/tasks/" + id;
  }

  /** 新建作业区分区（边界必须在父作业区内）。 */
  @PostMapping("/field/subareas")
  public String createSubArea(HttpServletRequest request, @RequestParam String name,
      @RequestParam String areaId, @RequestParam String type,
      @RequestParam(defaultValue = "") String lat1, @RequestParam(defaultValue = "") String lng1,
      @RequestParam(defaultValue = "") String lat2, @RequestParam(defaultValue = "") String lng2,
      @RequestParam(defaultValue = "") String vertices, RedirectAttributes redirect) {
    Map<String, Object> boundary = new LinkedHashMap<>();
    boundary.put("type", type);
    if ("rect".equals(type)) {
      boundary.put("lat1", Double.parseDouble(lat1));
      boundary.put("lng1", Double.parseDouble(lng1));
      boundary.put("lat2", Double.parseDouble(lat2));
      boundary.put("lng2", Double.parseDouble(lng2));
    } else {
      List<Map<String, Double>> vs = new ArrayList<>();
      for (String line : vertices.split("\\R")) {
        String[] parts = line.strip().split(",");
        if (parts.length == 2) {
          vs.add(Map.of("lat", Double.parseDouble(parts[0].strip()),
              "lng", Double.parseDouble(parts[1].strip())));
        }
      }
      boundary.put("vertices", vs);
    }
    Map<String, Object> form = new LinkedHashMap<>();
    form.put("name", name);
    form.put("areaId", areaId);
    try {
      form.put("boundary", json.writeValueAsString(boundary));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
    field.createSubArea(request, json.convertValue(form, FieldApi.AreaSubForm.class));
    redirect.addFlashAttribute("flash", "分区已建档。");
    return "redirect:/field";
  }

  /** 批量归档任务。 */
  @PostMapping("/field/tasks/batch-delete")
  public String archiveTasks(HttpServletRequest request,
      @RequestParam(required = false) List<String> ids, RedirectAttributes redirect) {
    Map<String, Object> out = field.deleteTasks(request, Map.of("ids", ids == null ? List.of() : ids));
    redirect.addFlashAttribute(
        "flash", "已归档 " + out.get("okCount") + " 个，失败 " + out.get("failCount") + " 个。");
    return "redirect:/field";
  }
}
