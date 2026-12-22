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
import java.util.Set;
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

  /** 任务列表 + 作业区列表 + 调查项目（支持分页、搜索、状态/方式/区域筛选）。 */
  @GetMapping("/field")
  public String list(HttpServletRequest request, Model model,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "10") int size,
      @RequestParam(defaultValue = "") String keyword,
      @RequestParam(defaultValue = "") String state,
      @RequestParam(defaultValue = "") String mode,
      @RequestParam(defaultValue = "") String areaId,
      @RequestParam(defaultValue = "1") int areaPage,
      @RequestParam(defaultValue = "") String areaKeyword,
      @RequestParam(defaultValue = "") String areaState,
      @RequestParam(defaultValue = "") String view) {
    Accounts.require(request, "MANAGER", "RANGER", "ADMIN");
    model.addAttribute("section", "field");
    Map<String, Object> taskPage =
        field.list(request, page, size, keyword, state, mode, areaId);
    Map<String, Object> areaPageData =
        field.areas(request, areaPage, 8, areaKeyword, areaState);
    model.addAttribute("taskPage", taskPage);
    model.addAttribute("tasks", taskPage.get("items"));
    model.addAttribute("areaPage", areaPageData);
    model.addAttribute("areas", areaPageData.get("items"));
    // 作业区地图视图的数据（与名录视图同一份接口结果，口径一致）
    try {
      model.addAttribute("areasJson", json.writeValueAsString(areaPageData.get("items")));
    } catch (Exception e) {
      model.addAttribute("areasJson", "[]");
    }
    model.addAttribute("filters", filtersOf(
        keyword, state, mode, areaId, areaKeyword, areaState, view.isBlank() ? "list" : view));
    Accounts.Actor actor = Accounts.current(request);
    model.addAttribute("mgr", actor != null && !"RANGER".equals(actor.getRole()));
    // 状态码在库里存英文，列表页展示中文；映射表与 detail() 保持同一份，避免两处说法不一致。
    // 任务书 7(5)：草稿/待接收/待开始/进行中/待验收/已完成/需补正/已取消。
    model.addAttribute("states", STATES);
    if (actor != null && !"RANGER".equals(actor.getRole())) {
      model.addAttribute("projects", field.projects(request));
    }
    return "field";
  }

  /** 任务状态中文映射（列表页与详情页共用；任务书 7(5) 的「需补正」对应 RETURNED）。 */
  static final Map<String, String> STATES =
      Map.of(
          "DRAFT", "草稿", "ASSIGNED", "待接收", "PENDING_START", "待开始", "ACTIVE", "进行中",
          "SUBMITTED", "待验收", "DONE", "已完成", "RETURNED", "需补正", "REJECTED", "已拒收",
          "CANCELLED", "已取消");

  /**
   * 列表筛选条件：原值用于回显输入框，*U 是 URL 编码后的值，专门拼分页/切换视图的链接。
   * 为什么编码：关键词是用户输入，里面可能有 &、空格、中文、引号，不编码会把查询串截断，
   * 拼进 href 还可能被当成 HTML 属性注入，所以链接里只放编码后的值。
   */
  private Map<String, String> filtersOf(
      String keyword, String state, String mode, String areaId,
      String areaKeyword, String areaState, String view) {
    Map<String, String> f = new LinkedHashMap<>();
    f.put("keyword", keyword);
    f.put("state", state);
    f.put("mode", mode);
    f.put("areaId", areaId);
    f.put("areaKeyword", areaKeyword);
    f.put("areaState", areaState);
    f.put("view", view);
    f.put("keywordU", enc(keyword));
    f.put("stateU", enc(state));
    f.put("modeU", enc(mode));
    f.put("areaIdU", enc(areaId));
    f.put("areaKeywordU", enc(areaKeyword));
    f.put("areaStateU", enc(areaState));
    f.put("viewU", enc(view));
    return f;
  }

  /** URL 编码（UTF-8）；输入为 null 时按空串处理。 */
  private static String enc(String s) {
    return java.net.URLEncoder.encode(s == null ? "" : s, java.nio.charset.StandardCharsets.UTF_8);
  }

  /** 新建调查项目。 */
  @PostMapping("/field/projects")
  public String createProject(HttpServletRequest request, @RequestParam String name,
      @RequestParam(defaultValue = "") String note, RedirectAttributes redirect) {
    field.createProject(request, Map.of("name", name, "note", note));
    redirect.addFlashAttribute("flash", "调查项目已创建。");
    return "redirect:/field";
  }

  /** 调查项目详情：成员、关联作业区、项目任务；外单位访问由 FieldApi.project() 拒绝（403）。 */
  @GetMapping("/field/projects/{id}")
  public String projectDetail(HttpServletRequest request, @PathVariable String id, Model model) {
    Accounts.require(request, "MANAGER", "RANGER", "ADMIN");
    model.addAttribute("section", "field");
    Map<String, Object> data = field.projectDetail(request, id);
    model.addAttribute("projectData", data);
    model.addAttribute("project", data.get("project"));
    model.addAttribute("members", data.get("members"));
    model.addAttribute("linkedAreas", data.get("areas"));
    model.addAttribute("candidateMembers", data.get("candidateMembers"));
    model.addAttribute("candidateAreas", data.get("candidateAreas"));
    model.addAttribute("projectTasks", data.get("tasks"));
    model.addAttribute("states", STATES);
    Accounts.Actor actor = Accounts.current(request);
    model.addAttribute("mgr", actor != null && !"RANGER".equals(actor.getRole()));
    return "field-project";
  }

  /** 把本单位有效账号加入项目。 */
  @PostMapping("/field/projects/{id}/members")
  public String addProjectMember(HttpServletRequest request, @PathVariable String id,
      @RequestParam String accountId, RedirectAttributes redirect) {
    field.addProjectMember(request, id, Map.of("accountId", accountId));
    redirect.addFlashAttribute("flash", "成员已加入项目。");
    return "redirect:/field/projects/" + id;
  }

  /** 把成员移出项目。 */
  @PostMapping("/field/projects/{id}/members/{accountId}/remove")
  public String removeProjectMember(HttpServletRequest request, @PathVariable String id,
      @PathVariable String accountId, RedirectAttributes redirect) {
    field.removeProjectMember(request, id, accountId);
    redirect.addFlashAttribute("flash", "成员已移出项目。");
    return "redirect:/field/projects/" + id;
  }

  /** 把本单位作业区关联到项目。 */
  @PostMapping("/field/projects/{id}/areas")
  public String addProjectArea(HttpServletRequest request, @PathVariable String id,
      @RequestParam String areaId, RedirectAttributes redirect) {
    field.addProjectArea(request, id, Map.of("areaId", areaId));
    redirect.addFlashAttribute("flash", "作业区已关联到项目。");
    return "redirect:/field/projects/" + id;
  }

  /** 解除项目与作业区的关联。 */
  @PostMapping("/field/projects/{id}/areas/{areaId}/remove")
  public String removeProjectArea(HttpServletRequest request, @PathVariable String id,
      @PathVariable String areaId, RedirectAttributes redirect) {
    field.removeProjectArea(request, id, areaId);
    redirect.addFlashAttribute("flash", "作业区已解除关联。");
    return "redirect:/field/projects/" + id;
  }

  /** 发布任务表单页（带作业区、分区、项目、执行人、物种下拉框与区域边界 JSON）。 */
  @GetMapping("/field/new")
  public String newTask(HttpServletRequest request, Model model,
      @RequestParam(defaultValue = "") String editTaskId, RedirectAttributes redirect) {
    Accounts.require(request, "MANAGER", "ADMIN");
    model.addAttribute("section", "field");
    Map<String, Object> areaData = field.areas(request, 1, 50, "", "ACTIVE");
    model.addAttribute("areas", areaData.get("items"));
    try {
      model.addAttribute("areasJson", json.writeValueAsString(areaData.get("items")));
      model.addAttribute("subsJson", json.writeValueAsString(field.subAreas(request, "", "")));
    } catch (Exception e) {
      model.addAttribute("areasJson", "[]");
      model.addAttribute("subsJson", "[]");
    }
    model.addAttribute("subs", field.subAreas(request, "", ""));
    model.addAttribute("projects", field.projects(request));
    model.addAttribute("speciesList", speciesCatalog(request));
    // 执行人下拉：仅本单位有效队员（任务书 7(5) 要求管理者显式指定执行人）
    model.addAttribute("rangers", field.orgRangers(request));
    // 重开后的草稿：?editTaskId=xxx 时把任务原计划还原到同一张设计表单
    if (!editTaskId.isBlank()) {
      Map<String, Object> t = field.detail(request, editTaskId);
      if (!"DRAFT".equals(t.get("state_code"))) {
        redirect.addFlashAttribute("flash", "只有重开后的草稿任务可以编辑计划；请先在任务页点「重开计划」。");
        return "redirect:/field/tasks/" + editTaskId;
      }
      model.addAttribute("editTask", t);
      model.addAttribute("editPointsText", planPointsText(t.get("points")));
      model.addAttribute("editTaskBoundaryText", verticesText(t.get("task_boundary_json")));
      model.addAttribute("editCensusText", verticesText(t.get("survey_boundary_json")));
      model.addAttribute("editFlightLinesText", flightLinesText(t.get("flight_lines")));
      model.addAttribute("editLineName", firstFlightLineName(t.get("flight_lines")));
      model.addAttribute("editStartDate", dateText(t.get("start_date")));
      model.addAttribute("editEndDate", dateText(t.get("end_date")));
    }
    return "field-new";
  }

  /** 目标物种下拉框数据（含“待鉴定”）。 */
  private List<Map<String, Object>> speciesCatalog(HttpServletRequest request) {
    Accounts.require(request, "MANAGER", "ADMIN");
    return nature.species("", "", "", 80, 0);
  }

  /** 新建作业区表单页（含分区新建区、编辑作业区与分区）。 */
  @GetMapping("/field/area")
  public String newArea(HttpServletRequest request, HttpServletResponse response, Model model,
      @RequestParam(defaultValue = "") String editId,
      @RequestParam(defaultValue = "") String editSubId) {
    Accounts.require(request, "MANAGER", "ADMIN");
    // 该页含按边界类型切换字段的脚本，改动后若被浏览器缓存会表现为"脚本没生效"，
    // 因此显式禁用缓存，保证每次打开都拿到最新的表单结构。
    response.setHeader("Cache-Control", "no-store, must-revalidate");
    response.setHeader("Pragma", "no-cache");
    response.setDateHeader("Expires", 0);
    model.addAttribute("section", "field");
    Map<String, Object> areaData = field.areas(request, 1, 50, "", "");
    model.addAttribute("areas", areaData.get("items"));
    // 地图参考图层的数据源：把已有作业区（含 boundary_json）序列化成 JSON 字符串。
    model.addAttribute("areasJson", areasJson(request));
    Object ea = null;
    if (!editId.isBlank()) {
      try {
        Map<String, Object> all = field.areas(request, 1, 200, "", "");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> list = (List<Map<String, Object>>) all.get("items");
        for (Map<String, Object> a : list) {
          if (editId.equals(a.get("id"))) {
            ea = a; model.addAttribute("editArea", a);
            model.addAttribute("editAreaJson", json.writeValueAsString(a));
            break;
          }
        }
      } catch (Exception ignored) { }
    }
    // 新建分区时的负责人下拉：本单位有效账号
    model.addAttribute("managers", field.orgManagers(request));
    // 分区列表：编辑作业区时只取该区，编辑分区时下面再收窄到它所在的父区
    List<Map<String, Object>> subList =
        field.subAreas(request, ea == null ? "" : editId, "");
    Map<String, Object> editSub = null; if (!editSubId.isBlank()) {
      for (Map<String, Object> s : subList) {
        if (editSubId.equals(s.get("id"))) {
          editSub = s;
          model.addAttribute("editSub", s);
          try { model.addAttribute("editSubJson", json.writeValueAsString(s)); }
          catch (Exception ignored) { model.addAttribute("editSubJson", "{}"); }
          break;
        }
      }
    }
    if (ea == null && editSub != null) {
      String aid = String.valueOf(editSub.get("area_id")); subList.removeIf(s -> !aid.equals(s.get("area_id")));
    }
    model.addAttribute("subs", subList);
    model.addAttribute("subList", subList);
    model.addAttribute("subAreaScoped", ea != null || editSub != null);
    return "field-area";
  }

  /** 作业区列表的 JSON 版本（只给地图参考轮廓用）。 */
  @SuppressWarnings("unchecked")
  private String areasJson(HttpServletRequest request) {
    try {
      Map<String, Object> page = field.areas(request, 1, 200, "", "");
      return json.writeValueAsString(page.get("items"));
    } catch (Exception e) {
      // 序列化失败不应让整个页面打不开：
      // 退化成"没有参考轮廓"，表单仍可手工填写经纬度。
      return "[]";
    }
  }

  /** 任务详情：计划点、采集情况、事件流水、无人机架次、验收记录。 */
  @GetMapping("/field/tasks/{id}")
  public String detail(HttpServletRequest request, @PathVariable String id, Model model) {
    Accounts.require(request, "MANAGER", "RANGER", "ADMIN");
    model.addAttribute("section", "field");
    Map<String, Object> task = field.detail(request, id);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> flights = (List<Map<String, Object>>) task.get("flights");
    for (Map<String, Object> flight : flights) {
      flight.put("has_image", Accounts.truthy(flight.get("has_image")));
    }
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> pts = (List<Map<String, Object>>) task.get("points");
    for (Map<String, Object> p : pts) {
      p.put("must_visit", Accounts.truthy(p.get("must_visit")));
      p.put("obs_pending", Accounts.truthy(p.get("obs_pending")));
    }
    // 任务点位、边界、当前计划点画到详情页地图上（计划与执行对照）
    try {
      model.addAttribute("planJson", json.writeValueAsString(task));
    } catch (Exception e) {
      model.addAttribute("planJson", "{}");
    }
    model.addAttribute("task", task);
    Accounts.Actor actor = Accounts.current(request);
    model.addAttribute("ranger", "RANGER".equals(actor.getRole()));
    model.addAttribute("mgr", !"RANGER".equals(actor.getRole()));
    model.addAttribute("states", STATES);
    // 只有带队人/管理员需要队员名单（重新分派下拉框）
    if (actor != null && !"RANGER".equals(actor.getRole())) {
      model.addAttribute("rangers", field.taskRangers(request, id));
    }
    return "field-task";
  }

  /**
   * 发布走查任务：计划点按“名称,纬度,经度,半径米[,是否必到,最少照片数[,现场说明]]”每行一个。
   * 任何一行格式/数字不合法都直接报错并指出行号，不再静默跳过——静默跳过会让用户以为发成功了，
   * 结果少建了点位。发布成功后跳到任务详情，页面会显示执行人、计划版本与点位。
   */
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
      @RequestParam(defaultValue = "") String endDate,
      @RequestParam(defaultValue = "") String workerId,
      @RequestParam(defaultValue = "") String taskNo,
      @RequestParam(defaultValue = "") String surveyGoal,
      @RequestParam(defaultValue = "") String materialReq,
      @RequestParam(defaultValue = "") String taskBoundary,
      @RequestParam(defaultValue = "") String censusBoundary,
      @RequestParam(defaultValue = "") String takeoffLat,
      @RequestParam(defaultValue = "") String takeoffLng,
      @RequestParam(defaultValue = "") String flightLines,
      @RequestParam(defaultValue = "") String imageReq,
      @RequestParam(defaultValue = "") String execTime,
      @RequestParam(defaultValue = "") String sampleReq,
      @RequestParam(defaultValue = "") String editTaskId,
      RedirectAttributes redirect) {
    boolean drone = "DRONE".equals(taskMode);
    List<Map<String, Object>> planPoints = parsePlanPoints(points, drone);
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
    plan.put("workerId", workerId);
    plan.put("taskNo", taskNo);
    plan.put("surveyGoal", surveyGoal);
    plan.put("materialReq", materialReq);
    plan.put("taskBoundary", taskBoundaryJson(taskBoundary));
    // 无人机巡查计划（任务书 7(7)）：普查多边形复用 boundary_json 结构；样线按「样线编号,纬度,经度」
    // 的文本行转成 [{name, vertices:[{lat,lng}]}]；起降点为空时传 null 交给后端报 400。
    plan.put("censusBoundary", polygonJson(censusBoundary, "普查区域"));
    plan.put("takeoffLat", takeoffLat.isBlank() ? null : parseNumber(takeoffLat, "起降点纬度"));
    plan.put("takeoffLng", takeoffLng.isBlank() ? null : parseNumber(takeoffLng, "起降点经度"));
    plan.put("flightLines", parseFlightLines(flightLines));
    plan.put("imageReq", imageReq);
    plan.put("execTime", execTime);
    plan.put("sampleReq", sampleReq);
    // 编辑重开后的草稿：同一个表单带 editTaskId 时走 updatePlan；新建任务仍走 create。
    // 真正的校验（作业区、分区、日期、执行人、计划点边界、物种）都在 FieldApi 里。
    if (!editTaskId.isBlank()) {
      Map<String, Object> out =
          field.updatePlan(request, editTaskId, json.convertValue(plan, FieldApi.Plan.class));
      redirect.addFlashAttribute(
          "flash", "计划已修改（仍为草稿，计划 v" + out.get("planVersion") + "），确认无误后点「发布任务」重新发布。");
      return "redirect:/field/tasks/" + editTaskId;
    }
    Map<String, String> out = field.create(request, json.convertValue(plan, FieldApi.Plan.class));
    redirect.addFlashAttribute(
        "flash", "任务已发布（编号 " + out.get("taskNo") + "），等待执行人接收。");
    return "redirect:/field/tasks/" + out.get("id");
  }

  /**
   * 解析计划点文本：每行「名称,纬度,经度,半径米[,是否必到,最少照片数[,现场说明]]」。
   * 允许空行；列数只能 4 / 6 / 7；数字不合法、列数不对都抛 400 并给出行号与期望格式。
   * 无人机任务（任务书 7(5)/(7)）可以没有走查点，因此 allowEmpty=true 时允许整段为空。
   */
  private List<Map<String, Object>> parsePlanPoints(String points, boolean allowEmpty) {
    List<Map<String, Object>> list = new ArrayList<>();
    String[] lines = points.split("\\R", -1);
    for (int i = 0; i < lines.length; i++) {
      String line = lines[i].strip();
      if (line.isEmpty()) {
        continue;
      }
      String[] parts = line.split(",", -1);
      if (parts.length != 4 && parts.length != 6 && parts.length != 7) {
        throw Accounts.bad(
            "计划点第 " + (i + 1) + " 行应为「名称,纬度,经度,半径米[,是否必到,最少照片数[,现场说明]]」");
      }
      Map<String, Object> p = new LinkedHashMap<>();
      p.put("name", parts[0].strip());
      p.put("lat", parseNumber(parts[1], "第 " + (i + 1) + " 行纬度"));
      p.put("lng", parseNumber(parts[2], "第 " + (i + 1) + " 行经度"));
      p.put("radius", parseInt(parts[3], "第 " + (i + 1) + " 行到达半径"));
      if (parts.length >= 6) {
        String must = parts[4].strip();
        if (!Set.of("是", "否").contains(must)) {
          throw Accounts.bad("第 " + (i + 1) + " 行「是否必到」只能填「是」或「否」");
        }
        p.put("mustVisit", "是".equals(must));
        p.put("minPhotos", parseInt(parts[5], "第 " + (i + 1) + " 行最低照片数"));
      }
      if (parts.length == 7) {
        p.put("note", parts[6].strip());
      }
      list.add(p);
    }
    if (list.isEmpty() && !allowEmpty) {
      throw Accounts.bad("请至少填写 1 个计划点");
    }
    return list;
  }

  /**
   * 解析计划样线文本（任务书 7(7)）：每行「样线编号,纬度,经度」，同一编号的连续行按顺序连成一条样线。
   * 例：
   *   L1,40.00195,116.33895
   *   L1,40.00245,116.33945
   *   L2,40.00240,116.33890
   * 空文本返回空列表（无人机任务的「至少 1 条」校验由 FieldApi.create 统一报 400）。
   */
  private List<Map<String, Object>> parseFlightLines(String flightLines) {
    List<Map<String, Object>> lines = new ArrayList<>();
    if (flightLines == null || flightLines.isBlank()) {
      return lines;
    }
    Map<String, List<Map<String, Double>>> grouped = new LinkedHashMap<>();
    String[] rows = flightLines.split("\\R", -1);
    for (int i = 0; i < rows.length; i++) {
      String row = rows[i].strip();
      if (row.isEmpty()) {
        continue;
      }
      String[] parts = row.split("[,，\\s]+");
      if (parts.length != 3) {
        throw Accounts.bad(
            "计划样线第 " + (i + 1) + " 行应为「样线编号,纬度,经度」，例如 L1,40.00195,116.33895");
      }
      String name = parts[0].strip();
      if (name.isEmpty()) {
        throw Accounts.bad("计划样线第 " + (i + 1) + " 行缺少样线编号");
      }
      Map<String, Double> v = new LinkedHashMap<>();
      v.put("lat", parseNumber(parts[1], "样线第 " + (i + 1) + " 行纬度"));
      v.put("lng", parseNumber(parts[2], "样线第 " + (i + 1) + " 行经度"));
      grouped.computeIfAbsent(name, k -> new ArrayList<>()).add(v);
    }
    for (Map.Entry<String, List<Map<String, Double>>> e : grouped.entrySet()) {
      Map<String, Object> line = new LinkedHashMap<>();
      line.put("name", e.getKey());
      line.put("vertices", e.getValue());
      lines.add(line);
    }
    return lines;
  }

  /** 多边形文本转 boundary_json 结构；空文本返回空串（是否需要登记由 FieldApi 校验）。 */
  private String polygonJson(String vertices, String label) {
    if (vertices == null || vertices.isBlank()) {
      return "";
    }
    try {
      Map<String, Object> boundary = new LinkedHashMap<>();
      boundary.put("type", "polygon");
      boundary.put("vertices", parseVertices(vertices));
      return json.writeValueAsString(boundary);
    } catch (Exception e) {
      throw Accounts.bad(label + "格式不正确：" + e.getMessage());
    }
  }

  /** 表单数值解析：非数字不抛 500，统一转成 400 并说明是哪一行的哪个字段。 */
  private double parseNumber(String raw, String label) {
    try {
      double d = Double.parseDouble(raw.strip());
      if (!Double.isFinite(d)) {
        throw new NumberFormatException();
      }
      return d;
    } catch (NumberFormatException e) {
      throw Accounts.bad(label + " 必须是数字，收到「" + raw.strip() + "」");
    }
  }

  private int parseInt(String raw, String label) {
    try {
      return Integer.parseInt(raw.strip());
    } catch (NumberFormatException e) {
      throw Accounts.bad(label + " 必须是整数，收到「" + raw.strip() + "」");
    }
  }

  /** 队员接收任务（待接收 → 待开始）。 */
  @PostMapping("/field/tasks/{id}/receive")
  public String receive(HttpServletRequest request, @PathVariable String id, RedirectAttributes redirect) {
    field.receive(request, id);
    redirect.addFlashAttribute("flash", "已接收任务，查看计划后请点击「开始执行」。");
    return "redirect:/field/tasks/" + id;
  }

  /** 队员开始执行（待开始 → 进行中）。 */
  @PostMapping("/field/tasks/{id}/start")
  public String start(HttpServletRequest request, @PathVariable String id, RedirectAttributes redirect) {
    field.start(request, id);
    redirect.addFlashAttribute("flash", "已开始执行，任务进入进行中。");
    return "redirect:/field/tasks/" + id;
  }

  /**
   * 提交点位采集（GPS / 地图选点 / 手工输入 / 测试模拟）。
   * 多张照片（files）、音频（audio）、观察记录字段、坐标系与原始坐标、补位原因都原样转给 FieldApi。
   * 缺经纬度或数字格式不对会由 Spring 的异常处理器转成 400 提示，不再 500。
   */
  @PostMapping("/field/tasks/{id}/points/{point}/visit")
  public String visit(HttpServletRequest request, @PathVariable String id,
      @PathVariable String point, @RequestParam String source,
      @RequestParam(required = false) Double lat,
      @RequestParam(required = false) Double lng,
      @RequestParam(required = false) Double accuracy,
      @RequestParam(required = false, defaultValue = "") String note,
      @RequestParam(required = false, defaultValue = "WGS84") String crs,
      @RequestParam(required = false, defaultValue = "") String locatedAt,
      @RequestParam(required = false, defaultValue = "") String fixReason,
      @RequestParam(required = false) MultipartFile file,
      @RequestParam(required = false) MultipartFile[] files,
      @RequestParam(required = false) MultipartFile audio,
      @RequestParam(required = false) String sample,
      @RequestParam(required = false, defaultValue = "") String obsDate,
      @RequestParam(required = false, defaultValue = "") String obsHabitat,
      @RequestParam(required = false) Integer obsQuantity,
      @RequestParam(required = false, defaultValue = "") String obsBehavior,
      @RequestParam(required = false, defaultValue = "") String obsSpecies,
      @RequestParam(required = false, defaultValue = "false") boolean obsPending,
      RedirectAttributes redirect) {
    Map<String, Object> out =
        field.visit(request, id, point, source, lat, lng, accuracy, note, crs, locatedAt,
            fixReason, file, files, audio, sample, obsDate, obsHabitat, obsQuantity,
            obsBehavior, obsSpecies, obsPending);
    redirect.addFlashAttribute(
        "flash",
        "已提交点位材料（" + out.get("result") + "，距计划点 " + out.get("distance")
            + " 米，照片 " + out.get("photo_count") + " 张）。");
    return "redirect:/field/tasks/" + id;
  }

  /** 重开任务计划（计划版本 +1，回到草稿），并直接进入编辑计划页。 */
  @PostMapping("/field/tasks/{id}/reopen")
  public String reopen(HttpServletRequest request, @PathVariable String id, RedirectAttributes redirect) {
    Map<String, Object> out = field.reopen(request, id);
    redirect.addFlashAttribute(
        "flash", "计划已重开，版本升为 v" + out.get("planVersion") + "；请在下方修改计划后保存，再重新发布。");
    return "redirect:/field/new?editTaskId=" + id;
  }

  /** 发布草稿（必须已指定执行人）。 */
  @PostMapping("/field/tasks/{id}/publish")
  public String publish(HttpServletRequest request, @PathVariable String id, RedirectAttributes redirect) {
    field.publish(request, id);
    redirect.addFlashAttribute("flash", "草稿已发布，等待执行人接收。");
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

  /** 记录无人机架次（任务书 7(7)：起止时间、说明、异常与原始影像）。 */
  @PostMapping("/field/tasks/{id}/flights")
  public String addFlight(HttpServletRequest request, @PathVariable String id,
      @RequestParam String start, @RequestParam String end, @RequestParam String note,
      @RequestParam(defaultValue = "") String abnormal,
      @RequestParam(required = false) MultipartFile file, RedirectAttributes redirect) {
    field.addFlight(request, id, start, end, note, abnormal, file);
    redirect.addFlashAttribute("flash", "架次已记录。");
    return "redirect:/field/tasks/" + id;
  }

  /** 填写无人机任务现场总结（任务书 7(7)/(8)）。 */
  @PostMapping("/field/tasks/{id}/summary")
  public String saveSummary(HttpServletRequest request, @PathVariable String id,
      @RequestParam String summary, RedirectAttributes redirect) {
    field.saveSummary(request, id, Map.of("summary", summary));
    redirect.addFlashAttribute("flash", "现场总结已保存。");
    return "redirect:/field/tasks/" + id;
  }

  /** 队员为本任务的某条架次样本申请专家复核（任务书 7(7)）。 */
  @PostMapping("/field/tasks/{id}/samples/{sid}/request")
  public String requestSampleReview(HttpServletRequest request, @PathVariable String id,
      @PathVariable String sid, @RequestParam(defaultValue = "") String why,
      RedirectAttributes redirect) {
    field.requestSampleReview(request, id, sid, Map.of("why", why));
    redirect.addFlashAttribute("flash", "已提交专家复核。");
    return "redirect:/field/tasks/" + id;
  }

  /** 验收导出 CSV。 */
  @GetMapping("/field/tasks/{id}/export")
  public ResponseEntity<byte[]> export(HttpServletRequest request, @PathVariable String id) {
    return field.export(request, id);
  }

  /**
   * 新建或编辑作业区（矩形 / 圆形 / 多边形边界）。
   * 传了 id 就转编辑接口（版本 +1）；没传就是新建。
   * 边界参数解析失败统一抛 400 并说明哪个字段不对，不再出现 500。
   */
  @PostMapping("/field/areas")
  public String createArea(HttpServletRequest request, @RequestParam String name,
      @RequestParam(defaultValue = "") String habitat, @RequestParam String type,
      @RequestParam(defaultValue = "") String centerLat,
      @RequestParam(defaultValue = "") String centerLng,
      @RequestParam(defaultValue = "") String lat1, @RequestParam(defaultValue = "") String lng1,
      @RequestParam(defaultValue = "") String lat2, @RequestParam(defaultValue = "") String lng2,
      @RequestParam(defaultValue = "") String radius,
      @RequestParam(defaultValue = "") String vertices,
      @RequestParam(defaultValue = "") String keySpecies,
      @RequestParam(defaultValue = "") String adminRegion,
      @RequestParam(defaultValue = "") String managerId,
      @RequestParam(defaultValue = "") String id,
      RedirectAttributes redirect) {
    Map<String, Object> boundary = new LinkedHashMap<>();
    boundary.put("type", type);
    if ("rect".equals(type)) {
      // 矩形：两个对角点。隐藏的圆形/多边形字段为空串，这里不能碰，否则解析会报错。
      boundary.put("lat1", parseNumber(lat1, "矩形对角点1纬度"));
      boundary.put("lng1", parseNumber(lng1, "矩形对角点1经度"));
      boundary.put("lat2", parseNumber(lat2, "矩形对角点2纬度"));
      boundary.put("lng2", parseNumber(lng2, "矩形对角点2经度"));
    } else if ("circle".equals(type)) {
      // 圆形：半径（圆心在表单中心经纬度字段里，不进 boundary）。
      boundary.put("radius", parseNumber(radius, "圆形半径"));
    } else if ("polygon".equals(type)) {
      boundary.put("vertices", parseVertices(vertices));
    } else {
      throw Accounts.bad("边界类型只能是矩形/圆形/多边形");
    }
    if (parseNumber(centerLat, "中心纬度") < -90 || parseNumber(centerLat, "中心纬度") > 90
        || parseNumber(centerLng, "中心经度") < -180 || parseNumber(centerLng, "中心经度") > 180) {
      throw Accounts.bad("中心点经纬度超出合法范围");
    }
    Map<String, Object> form = new LinkedHashMap<>();
    form.put("name", name);
    form.put("habitat", habitat);
    form.put("keySpecies", keySpecies);
    form.put("adminRegion", adminRegion);
    form.put("managerId", managerId);
    form.put("centerLat", parseNumber(centerLat, "中心纬度"));
    form.put("centerLng", parseNumber(centerLng, "中心经度"));
    try {
      form.put("boundary", json.writeValueAsString(boundary));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
    // 几何合法性（对角点重合、半径范围、首尾闭合、面积、自交）全部由 Api 判断。
    if (id.isBlank()) {
      field.createArea(request, json.convertValue(form, FieldApi.AreaForm.class));
      redirect.addFlashAttribute("flash", "作业区已建档。");
    } else {
      field.updateArea(request, id, json.convertValue(form, FieldApi.AreaForm.class));
      redirect.addFlashAttribute("flash", "作业区已更新，边界版本 +1。");
    }
    return "redirect:/field/area";
  }

  /**
   * 任务边界多边形：页面输入是每行「纬度,经度」的文本，这里转成和作业区一致的
   * boundary_json 结构（{"type":"polygon","vertices":[...]}）。
   * 留空表示不额外限制（整个所选作业区/分区都是执行范围）；几何合法性由 Service 层校验。
   */
  private String taskBoundaryJson(String taskBoundary) {
    if (taskBoundary == null || taskBoundary.isBlank()) {
      return "";
    }
    Map<String, Object> boundary = new LinkedHashMap<>();
    boundary.put("type", "polygon");
    boundary.put("vertices", parseVertices(taskBoundary));
    try {
      return json.writeValueAsString(boundary);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  /** 解析多边形顶点文本：每行「纬度,经度」；格式不对直接报 400 并给出行号。 */
  private List<Map<String, Double>> parseVertices(String vertices) {
    List<Map<String, Double>> vs = new ArrayList<>();
    String[] lines = vertices.split("\\R");
    for (int i = 0; i < lines.length; i++) {
      String line = lines[i].strip();
      if (line.isEmpty()) {
        continue;
      }
      // 兼容中英文逗号/空白分隔（页面与粘贴数据来源不统一）
      String[] parts = line.split("[,，\\s]+");
      if (parts.length != 2) {
        throw Accounts.bad("多边形第 " + (i + 1) + " 行应为「纬度,经度」");
      }
      Map<String, Double> v = new LinkedHashMap<>();
      v.put("lat", parseNumber(parts[0], "多边形第 " + (i + 1) + " 行纬度"));
      v.put("lng", parseNumber(parts[1], "多边形第 " + (i + 1) + " 行经度"));
      vs.add(v);
    }
    if (vs.size() < 3) {
      throw Accounts.bad("多边形至少需要 3 个顶点（首尾闭合需重复第一点）");
    }
    return vs;
  }

  /** 编辑作业区页面：把要编辑的作业区传给同一个表单（带 ?editId=）。 */
  @GetMapping("/field/area/edit/{id}")
  public String editArea(HttpServletRequest request, @PathVariable String id, RedirectAttributes redirect) {
    Accounts.require(request, "MANAGER", "ADMIN");
    return "redirect:/field/area?editId=" + id;
  }

  /** 停用 / 启用作业区。 */
  @PostMapping("/field/areas/{id}/state")
  public String setAreaState(HttpServletRequest request, @PathVariable String id,
      @RequestParam String state, RedirectAttributes redirect) {
    field.setAreaState(request, id, Map.of("state", state));
    redirect.addFlashAttribute(
        "flash", "ACTIVE".equals(state) ? "作业区已启用。" : "作业区已停用，历史任务与证据保留。");
    return "redirect:/field/area";
  }

  /** 批量归档作业区。 */
  @PostMapping("/field/areas/batch-delete")
  public String archiveAreas(HttpServletRequest request,
      @RequestParam(required = false) List<String> ids, RedirectAttributes redirect) {
    Map<String, Object> out = field.archiveAreas(request, Map.of("ids", ids == null ? List.of() : ids));
    redirect.addFlashAttribute(
        "flash", "已归档 " + out.get("okCount") + " 个，失败 " + out.get("failCount") + " 个。" + batchFailures(out));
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

  /** 新建作业区分区（编号、负责人、边界必须在父作业区内，重叠需确认）。 */
  @PostMapping("/field/subareas")
  public String createSubArea(HttpServletRequest request, @RequestParam String name,
      @RequestParam String areaId, @RequestParam String type,
      @RequestParam(defaultValue = "") String lat1, @RequestParam(defaultValue = "") String lng1,
      @RequestParam(defaultValue = "") String lat2, @RequestParam(defaultValue = "") String lng2,
      @RequestParam(defaultValue = "") String vertices,
      @RequestParam(defaultValue = "") String code,
      @RequestParam(defaultValue = "") String habitat,
      @RequestParam(defaultValue = "") String managerId,
      @RequestParam(defaultValue = "false") boolean confirmOverlap,
      RedirectAttributes redirect) {
    Map<String, Object> form = subAreaForm(
        name, areaId, type, lat1, lng1, lat2, lng2, vertices, code, habitat, managerId,
        confirmOverlap);
    field.createSubArea(request, json.convertValue(form, FieldApi.AreaSubForm.class));
    redirect.addFlashAttribute("flash", "分区已建档。");
    return "redirect:/field/area";
  }

  /** 保存分区修改（边界变更只升分区版本，不覆盖已发布任务的计划快照）。 */
  @PostMapping("/field/subareas/{id}/update")
  public String updateSubArea(HttpServletRequest request, @PathVariable String id,
      @RequestParam String name, @RequestParam String areaId, @RequestParam String type,
      @RequestParam(defaultValue = "") String lat1, @RequestParam(defaultValue = "") String lng1,
      @RequestParam(defaultValue = "") String lat2, @RequestParam(defaultValue = "") String lng2,
      @RequestParam(defaultValue = "") String vertices,
      @RequestParam(defaultValue = "") String code,
      @RequestParam(defaultValue = "") String habitat,
      @RequestParam(defaultValue = "") String managerId,
      @RequestParam(defaultValue = "false") boolean confirmOverlap,
      RedirectAttributes redirect) {
    Map<String, Object> form = subAreaForm(
        name, areaId, type, lat1, lng1, lat2, lng2, vertices, code, habitat, managerId,
        confirmOverlap);
    field.updateSubArea(request, id, json.convertValue(form, FieldApi.AreaSubForm.class));
    redirect.addFlashAttribute("flash", "分区已更新（版本 +1，已发布任务的计划快照不受影响）。");
    return "redirect:/field/area?editSubId=" + id;
  }

  /** 停用 / 启用分区。 */
  @PostMapping("/field/subareas/{id}/state")
  public String setSubAreaState(HttpServletRequest request, @PathVariable String id,
      @RequestParam String state, RedirectAttributes redirect) {
    field.setSubAreaState(request, id, Map.of("state", state));
    redirect.addFlashAttribute(
        "flash", "ACTIVE".equals(state) ? "分区已启用。" : "分区已停用，历史任务与证据保留。");
    return "redirect:/field/area";
  }

  /** 把分区表单参数整理成一个 AreaSubForm 对应的 Map（新建与编辑共用）。 */
  private Map<String, Object> subAreaForm(
      String name, String areaId, String type, String lat1, String lng1, String lat2,
      String lng2, String vertices, String code, String habitat, String managerId,
      boolean confirmOverlap) {
    Map<String, Object> boundary = new LinkedHashMap<>();
    boundary.put("type", type);
    if ("rect".equals(type)) {
      boundary.put("lat1", parseNumber(lat1, "分区矩形纬度1"));
      boundary.put("lng1", parseNumber(lng1, "分区矩形经度1"));
      boundary.put("lat2", parseNumber(lat2, "分区矩形纬度2"));
      boundary.put("lng2", parseNumber(lng2, "分区矩形经度2"));
    } else if ("polygon".equals(type)) {
      boundary.put("vertices", parseVertices(vertices));
    } else {
      throw Accounts.bad("分区边界只支持矩形或多边形");
    }
    Map<String, Object> form = new LinkedHashMap<>();
    form.put("name", name);
    form.put("areaId", areaId);
    form.put("code", code);
    form.put("habitat", habitat);
    form.put("managerId", managerId);
    form.put("confirmOverlap", confirmOverlap);
    try {
      form.put("boundary", json.writeValueAsString(boundary));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
    return form;
  }

  /** 单位成员页（任务书 7(1)：单位管理者管理本单位成员，管理员给单位授权管理者）。 */
  @GetMapping("/field/members")
  public String members(HttpServletRequest request, Model model,
      @RequestParam(defaultValue = "") String orgCode) {
    Accounts.Actor actor = Accounts.require(request, "MANAGER", "ADMIN");
    model.addAttribute("section", "field");
    model.addAttribute("mgr", true);
    Map<String, Object> data = field.members(request, orgCode);
    model.addAttribute("data", data);
    model.addAttribute("members", data.get("members"));
    model.addAttribute("units", data.get("units"));
    model.addAttribute("managers", data.get("managers"));
    model.addAttribute("orgCode", data.get("orgCode"));
    model.addAttribute("isAdmin", data.get("isAdmin"));
    model.addAttribute(
        "roleName",
        Map.of("OBSERVER", "观察者", "EXPERT", "鉴定专家", "RANGER", "调查队员",
            "MANAGER", "带队人", "ADMIN", "管理员"));
    model.addAttribute("selfId", actor.getId());
    return "field-members";
  }

  /** 调整单位成员关系：把账号加入本单位 / 移出到公共账号池（管理员可跨单位）。 */
  @PostMapping("/field/members/{id}/org")
  public String moveMember(HttpServletRequest request, @PathVariable String id,
      @RequestParam String orgCode, @RequestParam(defaultValue = "") String backOrg,
      RedirectAttributes redirect) {
    field.moveMember(request, id, orgCode);
    redirect.addFlashAttribute("flash", "成员所属单位已调整。");
    return "redirect:/field/members" + (backOrg.isBlank() ? "" : "?orgCode=" + backOrg);
  }

  /** 管理员给单位授权 / 取消管理者。 */
  @PostMapping("/field/units/{code}/manager")
  public String setUnitManager(HttpServletRequest request, @PathVariable String code,
      @RequestParam(defaultValue = "") String managerId, RedirectAttributes redirect) {
    field.setUnitManager(request, code, managerId);
    redirect.addFlashAttribute(
        "flash", managerId.isBlank() ? "已取消该单位的管理者授权。" : "单位管理者已授权。");
    return "redirect:/field/members";
  }

  /** 统计报表页（六维统计 + 六类导出 + 批次任务结果）。 */
  @GetMapping("/field/report")
  public String report(HttpServletRequest request, Model model,
      @RequestParam(defaultValue = "") String areaId,
      @RequestParam(defaultValue = "") String subAreaId,
      @RequestParam(defaultValue = "") String mode,
      @RequestParam(defaultValue = "") String from,
      @RequestParam(defaultValue = "") String to,
      @RequestParam(defaultValue = "") String workerId,
      @RequestParam(defaultValue = "") String species) {
    Accounts.require(request, "MANAGER", "RANGER", "ADMIN");
    model.addAttribute("section", "field");
    model.addAttribute("report",
        field.report(request, areaId, subAreaId, mode, from, to, workerId, species));
    model.addAttribute("states", STATES);
    // 六维统计表的标题与键（在 Java 里列好，JSP 只管遍历，避免在 EL 里写字面量列表）
    List<Map<String, String>> dims = new ArrayList<>();
    dims.add(Map.of("key", "byArea", "title", "按作业区", "col", "作业区"));
    dims.add(Map.of("key", "bySubArea", "title", "按分区", "col", "分区"));
    dims.add(Map.of("key", "byMode", "title", "按执行方式", "col", "执行方式"));
    dims.add(Map.of("key", "byDate", "title", "按月份", "col", "月份"));
    dims.add(Map.of("key", "byWorker", "title", "按执行人", "col", "执行人"));
    dims.add(Map.of("key", "bySpecies", "title", "按目标物种", "col", "目标物种"));
    model.addAttribute("reportDims", dims);
    return "field-report";
  }

  /** 批量归档任务。 */
  @PostMapping("/field/tasks/batch-delete")
  public String archiveTasks(HttpServletRequest request,
      @RequestParam(required = false) List<String> ids, RedirectAttributes redirect) {
    Map<String, Object> out = field.deleteTasks(request, Map.of("ids", ids == null ? List.of() : ids));
    redirect.addFlashAttribute(
        "flash", "已归档 " + out.get("okCount") + " 个，失败 " + out.get("failCount") + " 个。" + batchFailures(out));
    return "redirect:/field";
  }

  /** 归档调查项目（软删除；项目下还有未归档任务时拒绝，提示先归档任务）。 */
  @PostMapping("/field/projects/{id}/archive")
  public String archiveProject(HttpServletRequest request, @PathVariable String id,
      RedirectAttributes redirect) {
    field.archiveProject(request, id);
    redirect.addFlashAttribute("flash", "项目已归档，历史任务与证据保留。");
    return "redirect:/field";
  }

  // ---- 重开计划后编辑草稿：把数据库里的计划还原成表单文本 ----

  /** 计划点（List<Map>）→ 表单文本（名称,纬度,经度,半径,是否必到,最少照片数,现场说明）。 */
  private String planPointsText(Object raw) {
    if (!(raw instanceof List)) {
      return "";
    }
    StringBuilder sb = new StringBuilder();
    for (Object o : (List<?>) raw) {
      if (!(o instanceof Map)) {
        continue;
      }
      Map<?, ?> p = (Map<?, ?>) o;
      boolean must = Accounts.truthy(p.get("must_visit"));
      Object min = p.get("min_photos");
      String note =
          p.get("note") == null ? "" : String.valueOf(p.get("note")).replace(',', '，');
      if (sb.length() > 0) {
        sb.append('\n');
      }
      sb.append(p.get("label"))
          .append(',')
          .append(p.get("lat"))
          .append(',')
          .append(p.get("lng"))
          .append(',')
          .append(p.get("radius"))
          .append(',')
          .append(must ? "是" : "否")
          .append(',')
          .append(min == null ? 1 : min)
          .append(',')
          .append(note);
    }
    return sb.toString();
  }

  /** 边界 JSON（type=polygon, vertices）→ 每行「纬度,经度」。 */
  private String verticesText(Object raw) {
    if (raw == null || String.valueOf(raw).isBlank()) {
      return "";
    }
    try {
      Map<String, Object> b =
          json.readValue(String.valueOf(raw), new TypeReference<Map<String, Object>>() {});
      Object vs = b == null ? null : b.get("vertices");
      if (!(vs instanceof List)) {
        return "";
      }
      StringBuilder sb = new StringBuilder();
      for (Object o : (List<?>) vs) {
        if (!(o instanceof Map)) {
          continue;
        }
        Map<?, ?> v = (Map<?, ?>) o;
        if (sb.length() > 0) {
          sb.append('\n');
        }
        sb.append(v.get("lat")).append(',').append(v.get("lng"));
      }
      return sb.toString();
    } catch (Exception e) {
      return "";
    }
  }

  /** 计划样线（[{name, vertices}]）→ 每行「样线编号,纬度,经度」。 */
  private String flightLinesText(Object raw) {
    if (!(raw instanceof List)) {
      return "";
    }
    StringBuilder sb = new StringBuilder();
    for (Object o : (List<?>) raw) {
      if (!(o instanceof Map)) {
        continue;
      }
      Map<?, ?> line = (Map<?, ?>) o;
      Object vs = line.get("vertices");
      if (!(vs instanceof List)) {
        continue;
      }
      for (Object vo : (List<?>) vs) {
        if (!(vo instanceof Map)) {
          continue;
        }
        Map<?, ?> v = (Map<?, ?>) vo;
        if (sb.length() > 0) {
          sb.append('\n');
        }
        sb.append(line.get("name"))
            .append(',')
            .append(v.get("lat"))
            .append(',')
            .append(v.get("lng"));
      }
    }
    return sb.toString();
  }

  private String firstFlightLineName(Object raw) {
    if (raw instanceof List && !((List<?>) raw).isEmpty()) {
      Object first = ((List<?>) raw).get(0);
      if (first instanceof Map) {
        Object name = ((Map<?, ?>) first).get("name");
        if (name != null && !String.valueOf(name).isBlank()) {
          return String.valueOf(name);
        }
      }
    }
    return "L1";
  }

  private String dateText(Object raw) {
    if (raw == null) {
      return "";
    }
    String s = String.valueOf(raw);
    return s.length() >= 10 ? s.substring(0, 10) : s;
  }

  /** 批量归档项目（任务书统一批量删除规范）。 */
  @PostMapping("/field/projects/batch-delete")
  public String archiveProjects(HttpServletRequest request,
      @RequestParam(required = false) List<String> ids, RedirectAttributes redirect) {
    Map<String, Object> out =
        field.archiveProjects(request, Map.of("ids", ids == null ? List.of() : ids));
    redirect.addFlashAttribute(
        "flash", "已归档 " + out.get("okCount") + " 个项目，失败 " + out.get("failCount") + " 个。" + batchFailures(out));
    return "redirect:/field";
  }

  /** 汇总批量归档的失败原因（最多 3 条），没有失败返回空串。 */
  private String batchFailures(Map<String, Object> out) {
    Object rows = out.get("results");
    if (!(rows instanceof List)) {
      return "";
    }
    List<String> reasons = new ArrayList<>();
    for (Object row : (List<?>) rows) {
      if (!(row instanceof Map)) {
        continue;
      }
      Map<?, ?> item = (Map<?, ?>) row;
      Object reason = item.get("reason");
      if (!Boolean.TRUE.equals(item.get("ok")) && reason != null) {
        String message = String.valueOf(reason);
        if (!reasons.contains(message)) {
          reasons.add(message);
        }
      }
    }
    if (reasons.isEmpty()) {
      return "";
    }
    StringBuilder sb = new StringBuilder(" 失败原因：");
    for (int i = 0; i < reasons.size() && i < 3; i++) {
      if (i > 0) {
        sb.append("；");
      }
      sb.append(reasons.get(i));
    }
    return sb.toString();
  }
}
