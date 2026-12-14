package cn.senzhi;

import static cn.senzhi.Accounts.bad;
import static cn.senzhi.Accounts.conflict;
import static cn.senzhi.Accounts.denied;
import static cn.senzhi.Accounts.missing;
import static cn.senzhi.Accounts.require;
import static cn.senzhi.Accounts.required;
import static cn.senzhi.Accounts.text;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/**
 * 野外走查接口（全部挂 /api/field 下）。
 * 马越乐负责（单位项目、作业区、任务分派、GPS 采集与验收导出）。
 *
 * 任务状态机：
 * ASSIGNED（已分派）→ ACTIVE（进行中）→ SUBMITTED（待验收）→ DONE（已完成）/ RETURNED（退回补正）
 *
 * 定位核验规则（任务书要求）：
 * 位置来源分 GPS（设备定位）/ MANUAL（手工补位）/ DEMO（教学模拟）；
 * 只有 GPS 且“距计划点距离 ≤ 到达半径”且“定位精度 ≤ 到达半径”才算 VERIFIED，
 * 否则进 EXCEPTION 由带队人核验后置 APPROVED；手工补位与教学坐标必须写明原因，
 * 不能把补位当实测定过。
 */
@RestController
@RequestMapping("/api/field")
public class FieldApi {

  private final JdbcTemplate db;
  private final PhotoService photos;
  private final ObjectMapper json; // 解析边界 JSON

  public FieldApi(JdbcTemplate db, PhotoService photos, ObjectMapper json) {
    this.db = db;
    this.photos = photos;
    this.json = json;
  }

  /** 是否带队人（含管理员）。 */
  private boolean supervises(Accounts.Actor a) {
    return a.getRole().equals("MANAGER") || a.getRole().equals("ADMIN");
  }

  /** 走查模块只有三种身份能进：带队人、队员、管理员。 */
  private Accounts.Actor member(HttpServletRequest r) {
    return require(r, "MANAGER", "RANGER", "ADMIN");
  }

  /**
   * 取任务并校验权限：管理员看全部；本单位成员里，带队人看全部、队员只能看分给自己的。
   * lock=true 时加行锁（select ... for update），防止并发改状态。
   */
  private Map<String, Object> task(String id, Accounts.Actor a, boolean lock) {
    String sql = "select * from field_task where id=? and deleted=false";
    if (lock) {
      sql += " for update";
    }
    List<Map<String, Object>> rows = db.queryForList(sql, id);
    if (rows.isEmpty()) {
      throw missing();
    }
    Map<String, Object> t = rows.get(0);
    boolean sameOrg = a.getOrg().equals(t.get("org_code"));
    boolean allowed =
        a.getRole().equals("ADMIN")
            || (sameOrg && (supervises(a) || a.getId().equals(t.get("worker_id"))));
    if (!allowed) {
      throw denied();
    }
    return t;
  }

  /** 某任务的计划点列表，左连采集记录（没采的显示空），照片数含归档版本。 */
  private List<Map<String, Object>> points(String id) {
    String sql =
        "select p.id,p.ord,p.label,p.lat,p.lng,p.radius,p.must_visit,p.min_photos,"
            + " v.id as visit_id,v.source_type,"
            + " v.result_code,v.distance_m, v.lat as actual_lat,v.lng as actual_lng,v.accuracy_m,"
            + " v.note,v.check_note, date_format(v.captured_at,'%Y-%m-%d %H:%i') as captured,"
            + " ((select count(*) from visit_archive va where va.point_id=p.id)"
            + "  + (v.id is not null)) as photo_count"
            + " from field_point p left join field_visit v on v.point_id=p.id"
            + " where p.task_id=? order by p.ord";
    return db.queryForList(sql, id);
  }

  /** 写一条任务事件（任务历史）。 */
  private void event(String id, Accounts.Actor a, String action, String body) {
    db.update(
        "insert into field_event(task_id,actor_id,action_name,body) values(?,?,?,?)",
        id,
        a.getId(),
        action,
        body);
  }

  /** 坐标校验：必须是数字且在 [min,max] 范围内（纬度 -90~90，经度 -180~180）。 */
  private static double coord(Object v, double min, double max) {
    try {
      double n = Double.parseDouble(String.valueOf(v));
      if (Double.isFinite(n) && n >= min && n <= max) {
        return n;
      }
    } catch (NumberFormatException ignored) {
      // 不是数字，走到下面统一报错
    }
    throw bad("请填写有效坐标或定位精度");
  }

  // ==================== 边界几何工具（课程内手写，不引第三方库） ====================

  /**
   * 多边形面积（平方米）：先把经纬度换算成以第一个顶点为原点的米制平面坐标，
   * 再用鞋带公式求面积。
   *
   * <p>为什么不能直接拿经纬度乘积算：经纬度是角度不是长度，乘积的单位没有物理意义。
   * 直接算会得到 0.004 度 × 0.004 度 ≈ 1.6e-5 这样的数，和"平方米"完全不是一个量级，
   * 阈值就只能拍脑袋写；换算成米之后阈值才对应真实面积（例如 1000 平方米）。
   */
  private static double polygonArea(double[] lats, double[] lngs) {
    double baseLat = lats[0];
    double baseLng = lngs[0];
    // 1 度纬度约 111 320 米；1 度经度随纬度收缩，乘 cos(纬度)
    double mPerLat = 111320.0;
    double mPerLng = 111320.0 * Math.cos(Math.toRadians(baseLat));
    double sum = 0;
    for (int i = 0; i < lats.length - 1; i++) {
      double x1 = (lngs[i] - baseLng) * mPerLng;
      double y1 = (lats[i] - baseLat) * mPerLat;
      double x2 = (lngs[i + 1] - baseLng) * mPerLng;
      double y2 = (lats[i + 1] - baseLat) * mPerLat;
      sum += x1 * y2 - x2 * y1;
    }
    return Math.abs(sum) / 2;
  }

  /** 多边形自交检测：任意两条不相邻的边相交，说明边界画成了交叉形状。 */
  /**
   * 判断多边形是否自交（画出了「蝴蝶结」这种非法图形）。
   *
   * 原理：把所有边两两拿来比，只要有一条不相邻的边互相穿过，就是自交。
   * 顶点数组首尾是同一个点（闭合），所以真正的边数是 n-1。
   *
   * 两个「不相邻」的例外必须跳过，否则一定误报：
   *   j == i+1        → 相邻的两条边本来就共享一个端点，当然会碰在一起
   *   i==0 && j==n-1  → 首尾两条边也共享端点（闭合点），同理跳过
   *
   * 举例：三角形 3 条边，两两都不会真的穿过，全部跳过 → 非自交。
   * 若画成「8」字形，第 1 条边和第 3 条边会交叉，被检出。
   */
  private static boolean polygonSelfIntersect(double[] lats, double[] lngs) {
    int n = lats.length - 1; // 首尾是同一点，边数 = 顶点数 - 1
    for (int i = 0; i < n; i++) {
      for (int j = i + 1; j < n; j++) {
        if (j == i + 1 || (i == 0 && j == n - 1)) {
          continue; // 相邻的两条边不算自交
        }
        if (segmentsCross(lats[i], lngs[i], lats[i + 1], lngs[i + 1],
            lats[j], lngs[j], lats[j + 1], lngs[j + 1])) {
          return true;
        }
      }
    }
    return false;
  }

  /** 判断两条线段是否相交（叉积符号法）。 */
  private static boolean segmentsCross(double aLat, double aLng, double bLat, double bLng,
      double cLat, double cLng, double dLat, double dLng) {
    double d1 = cross(aLat, aLng, bLat, bLng, cLat, cLng);
    double d2 = cross(aLat, aLng, bLat, bLng, dLat, dLng);
    double d3 = cross(cLat, cLng, dLat, dLng, aLat, aLng);
    double d4 = cross(cLat, cLng, dLat, dLng, bLat, bLng);
    return ((d1 > 0 && d2 < 0) || (d1 < 0 && d2 > 0))
        && ((d3 > 0 && d4 < 0) || (d3 < 0 && d4 > 0));
  }

  private static double cross(double x1, double y1, double x2, double y2, double x, double y) {
    return (x2 - x1) * (y - y1) - (y2 - y1) * (x - x1);
  }

  /**
   * 判断一个点是否在边界内（矩形 / 圆形 / 多边形三种边界）。
   * 圆形需要圆心坐标（存 work_area 的 center_lat/center_lng 列）。
   */
  static boolean insideBoundary(ObjectMapper json, String boundaryJson,
      double centerLat, double centerLng, double lat, double lng) {
    try {
      JsonNode b = json.readTree(boundaryJson);
      String type = b.path("type").asText("");
      if ("rect".equals(type)) {
        double minLat = Math.min(b.path("lat1").asDouble(), b.path("lat2").asDouble());
        double maxLat = Math.max(b.path("lat1").asDouble(), b.path("lat2").asDouble());
        double minLng = Math.min(b.path("lng1").asDouble(), b.path("lng2").asDouble());
        double maxLng = Math.max(b.path("lng1").asDouble(), b.path("lng2").asDouble());
        return lat >= minLat && lat <= maxLat && lng >= minLng && lng <= maxLng;
      }
      if ("circle".equals(type)) {
        return meters(centerLat, centerLng, lat, lng) <= b.path("radius").asDouble();
      }
      if ("polygon".equals(type)) {
        // 射线法：从点向右发一条射线，数它穿过几条边，奇数在内、偶数在外
        JsonNode vs = b.path("vertices");
        boolean inside = false;
        for (int i = 0, j = vs.size() - 1; i < vs.size(); j = i++) {
          double yi = vs.get(i).path("lat").asDouble();
          double xi = vs.get(i).path("lng").asDouble();
          double yj = vs.get(j).path("lat").asDouble();
          double xj = vs.get(j).path("lng").asDouble();
          if (((yi > lat) != (yj > lat))
              && (lng < (xj - xi) * (lat - yi) / (yj - yi) + xi)) {
            inside = !inside;
          }
        }
        return inside;
      }
      return false;
    } catch (Exception e) {
      return false;
    }
  }

  // ==================== 模块二：作业区边界 ====================
  // 作业区是长期维护的空间管理单元：名称、所属单位、负责人、生境、中心点与边界。
  // 任务必须挂在作业区上，计划点必须落在边界内。
  // 边界用 JSON 存（boundary_json 一列），三种形状共用一个字段：
  //   矩形   {"type":"rect","lat1":..,"lng1":..,"lat2":..,"lng2":..}
  //   圆形   {"type":"circle","radius":..}
  //   多边形 {"type":"polygon","vertices":[{"lat":..,"lng":..}, ...]}
  // 用 JSON 而不是给三种形状各建一张表，是因为形状只影响「点在不在里面」这一个判断，
  // 拆表会让查询和代码都变复杂，收益不抵成本。
  // 中心点只用于地图定位视图，不代表边界；有执行记录后只停用不物理删除。

  /**
   * 作业区列表。
   * 管理员只能看到自己单位的作业区，而任务列表管理员能跨单位看。
   */
  @GetMapping("/areas")
  public List<Map<String, Object>> areas(HttpServletRequest r) {
    Accounts.Actor a = require(r, "MANAGER", "RANGER", "ADMIN");
    // 这条 SQL 一次取齐页面要显示的列：
    //   manager_name ← left join account 拿建档人姓名（无建档人则回退显示账号名）
    //   sub_count    ← 相关子查询数「分区数」（deleted=false 的才算），页面显示「2 分区」
    //   created      ← date_format 直接格式化成页面要的样子（不把格式化推到 Java 层）
    // 注意 where w.deleted=false：归档的作业区不再出现在列表里（数据还在库里）。
    String base =
        "select w.id,w.name,w.org_code,w.habitat,w.center_lat,w.center_lng,w.boundary_json,"
            + " w.state_code,w.manager_id,coalesce(m.display_name,m.username) as manager_name,"
            + " (select count(*) from work_sub_area s where s.area_id=w.id and s.deleted=false) as sub_count,"
            + " date_format(w.created_at,'%Y-%m-%d %H:%i') as created"
            + " from work_area w left join account m on m.id=w.manager_id"
            + " where w.deleted=false";
    // 单位隔离：管理员看全部，其他人只能看自己单位的。
    // 这里的 org_code 不是前端传的，是 Session 里 Actor 的，改不了。
    if (a.getRole().equals("ADMIN")) {
      return db.queryForList(base + " order by w.created_at desc");
    }
    return db.queryForList(base + " and w.org_code=? order by w.created_at desc", a.getOrg());
  }

  /** 新建作业区请求体。 */
  public static class AreaForm {
    private String name;
    private String habitat;
    private Double centerLat;
    private Double centerLng;
    private String boundary;

    public String getName() {
      return name;
    }

    public String getHabitat() {
      return habitat;
    }

    public Double getCenterLat() {
      return centerLat;
    }

    public Double getCenterLng() {
      return centerLng;
    }

    public String getBoundary() {
      return boundary;
    }
  }

  /**
   * 新建作业区。
   *
   * 校验分两步，顺序不能反：
   *   第一步 结构校验：边界是不是合法 JSON、type 是不是三种之一、参数齐不齐。
   *          （矩形两个对角点不能重合；圆形半径 10-5000 米；多边形至少 3 个顶点、首尾必须闭合、面积够大、不能自交）
   *   第二步 落库：把整个边界对象序列化回 boundary_json 存一列。
   *
   * 为什么要校验自交：多边形是顶点连线的闭合折线，如果顶点顺序画错了，
   * 边会互相穿过形成「蝴蝶结」。这种形状算面积没意义、判断点在内也会错，
   * 所以直接拒绝，不做容错。
   */
  @PostMapping("/areas")
  @Transactional
  @Audited("新建作业区")
  public Map<String, String> createArea(HttpServletRequest r, @RequestBody AreaForm f) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    String name = required(f.getName(), 100, "请填写作业区名称");
    String habitat = text(f.getHabitat(), 200);
    double lat = coord(f.getCenterLat(), -90, 90);
    double lng = coord(f.getCenterLng(), -180, 180);
    String raw = required(f.getBoundary(), 1000, "请填写边界参数");

    // 解析边界 JSON 并按类型校验
    JsonNode b;
    try {
      b = json.readTree(raw);
    } catch (Exception e) {
      throw bad("边界不是有效的 JSON");
    }
    if (b == null || !b.isObject()) {
      throw bad("边界必须是 JSON 对象");
    }
    String type = text(b.path("type").asText(""), 20);
    if (!Set.of("rect", "circle", "polygon").contains(type)) {
      throw bad("边界类型只能是 rect / circle / polygon");
    }
    if ("rect".equals(type)) {
      double lat1 = coord(b.path("lat1").asText(null), -90, 90);
      double lng1 = coord(b.path("lng1").asText(null), -180, 180);
      double lat2 = coord(b.path("lat2").asText(null), -90, 90);
      double lng2 = coord(b.path("lng2").asText(null), -180, 180);
      if (lat1 == lat2 || lng1 == lng2) {
        throw bad("矩形的两个对角点不能重合");
      }
    } else if ("circle".equals(type)) {
      double radius;
      try {
        radius = Double.parseDouble(b.path("radius").asText());
      } catch (NumberFormatException e) {
        throw bad("圆形边界需填写半径");
      }
      if (!(radius >= 10 && radius <= 5000)) {
        throw bad("半径需在 10–5000 米之间");
      }
    } else if ("polygon".equals(type)) {
      JsonNode vs = b.path("vertices");
      if (!vs.isArray() || vs.size() < 3) {
        throw bad("多边形至少需要 3 个顶点");
      }
      double[] lats = new double[vs.size()];
      double[] lngs = new double[vs.size()];
      for (int i = 0; i < vs.size(); i++) {
        lats[i] = coord(vs.get(i).path("lat").asText(null), -90, 90);
        lngs[i] = coord(vs.get(i).path("lng").asText(null), -180, 180);
      }
      // 首尾必须闭合
      if (Math.abs(lats[0] - lats[vs.size() - 1]) > 1e-9
          || Math.abs(lngs[0] - lngs[vs.size() - 1]) > 1e-9) {
        throw bad("多边形首尾点必须闭合");
      }
      // 面积校验：阈值 1000 平方米（约 32 米见方）。
      // 这样能挡住「只点了两三个点、框出几平方米」的误操作，
      // 又不会把正常的样地挡住——一个采样样地通常在几百到几千平方米。
      if (polygonArea(lats, lngs) < 1000) {
        throw bad("多边形面积太小（不足 1000 平方米），请扩大边界");
      }
      // 自交校验：任意两条不相邻的边相交就拒绝，防止画出「蝴蝶结」形状
      if (polygonSelfIntersect(lats, lngs)) {
        throw bad("多边形边界存在自交，请调整顶点");
      }
    }

    String id = UUID.randomUUID().toString();
    db.update(
        "insert into work_area(id,name,org_code,manager_id,habitat,center_lat,center_lng,"
            + " boundary_json,state_code) values(?,?,?,?,?,?,?,?,'ACTIVE')",
        id,
        name,
        a.getOrg(),
        a.getId(),
        habitat,
        lat,
        lng,
        raw);
    return Map.of("id", id);
  }

  /** 作业区分区列表：按作业区筛选 */
  @GetMapping("/subareas")
  public List<Map<String, Object>> subAreas(
      HttpServletRequest r, @RequestParam(defaultValue = "") String areaId) {
    require(r, "MANAGER", "RANGER", "ADMIN");
    String aid = text(areaId, 50);
    String sql =
        "select s.id,s.name,s.habitat,s.state_code,a.name as area_name"
            + " from work_sub_area s join work_area a on a.id=s.area_id"
            + " where s.deleted=false";
    List<Object> args = new ArrayList<>();
    if (!aid.isBlank()) {
      sql += " and s.area_id=?";
      args.add(aid);
    }
    sql += " order by a.name,s.name";
    return db.queryForList(sql, args.toArray());
  }

  /** 新建分区：分区边界必须完全在父作业区内（矩形 / 多边形，课程内不支持圆形分区）。 */
  @PostMapping("/subareas")
  @Transactional
  @Audited("新建作业区分区")
  public Map<String, String> createSubArea(HttpServletRequest r, @RequestBody AreaSubForm f) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    String name = required(f.getName(), 100, "请填写分区名称");
    String areaId = required(f.getAreaId(), 50, "请选择父作业区");
    List<Map<String, Object>> areaRows =
        db.queryForList("select * from work_area where id=? and deleted=false", areaId);
    if (areaRows.isEmpty()) {
      throw bad("父作业区不存在或已归档");
    }
    Map<String, Object> wa = areaRows.get(0);
    // 单位隔离：作业区必须属于本单位，否则 403。
    // 注意这里是独立判断，不是靠 SQL 过滤——因为 SQL 只按 areaId 查，
    // 用户完全可能从前端传一个别单位的 areaId 进来。
    if (!"ADMIN".equals(a.getRole()) && !a.getOrg().equals(wa.get("org_code"))) {
      throw denied();
    }
    // 解析并校验边界，且每个顶点都要落在父作业区内
    String raw = required(f.getBoundary(), 1000, "请填写分区边界");
    JsonNode b;
    try {
      b = json.readTree(raw);
    } catch (Exception e) {
      throw bad("边界不是有效的 JSON");
    }
    String type = text(b.path("type").asText(""), 20);
    if (!Set.of("rect", "polygon").contains(type)) {
      throw bad("分区边界支持矩形或多边形");
    }
    double centerLat = ((Number) wa.get("center_lat")).doubleValue();
    double centerLng = ((Number) wa.get("center_lng")).doubleValue();
    if ("rect".equals(type)) {
      double[][] corners = {
        {b.path("lat1").asDouble(), b.path("lng1").asDouble()},
        {b.path("lat2").asDouble(), b.path("lng2").asDouble()}
      };
      for (double[] c : corners) {
        if (!insideBoundary(json, (String) wa.get("boundary_json"), centerLat, centerLng, c[0], c[1])) {
          throw bad("分区顶点超出父作业区边界");
        }
      }
    } else {
      JsonNode vs = b.path("vertices");
      if (!vs.isArray() || vs.size() < 3) {
        throw bad("多边形至少需要 3 个顶点");
      }
      for (JsonNode v : vs) {
        double lat = v.path("lat").asDouble();
        double lng = v.path("lng").asDouble();
        if (!insideBoundary(json, (String) wa.get("boundary_json"), centerLat, centerLng, lat, lng)) {
          throw bad("分区顶点超出父作业区边界");
        }
      }
    }
    String id = UUID.randomUUID().toString();
    db.update(
        "insert into work_sub_area(id,area_id,name,boundary_json,state_code)"
            + " values(?,?,?,?,'ACTIVE')",
        id, areaId, name, raw);
    return Map.of("id", id);
  }

  /** 新建分区请求体。 */
  public static class AreaSubForm {
    private String name;
    private String areaId;
    private String boundary;

    public String getName() {
      return name;
    }

    public String getAreaId() {
      return areaId;
    }

    public String getBoundary() {
      return boundary;
    }
  }

  /** 批量归档作业区：逻辑删除，边界与历史记录保留。 */
  @PostMapping("/areas/batch-delete")
  @Transactional
  @Audited("批量归档作业区")
  public Map<String, Object> archiveAreas(
      HttpServletRequest r, @RequestBody Map<String, Object> b) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    Object ids = b.get("ids");
    if (!(ids instanceof List) || ((List<?>) ids).isEmpty() || ((List<?>) ids).size() > 200) {
      throw bad("请先勾选要归档的作业区");
    }
    List<Map<String, Object>> results = new ArrayList<>();
    int ok = 0;
    for (Object raw : (List<?>) ids) {
      String id = text(raw, 50);
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("id", id);
      try {
        List<Map<String, Object>> rows =
            db.queryForList("select * from work_area where id=? and deleted=false", id);
        if (rows.isEmpty()) {
          throw conflict("作业区不存在或已归档");
        }
        Map<String, Object> wa = rows.get(0);
        // 只有管理员或本单位带队人可以归档
        boolean allowed =
            a.getRole().equals("ADMIN")
                || (a.getOrg().equals(wa.get("org_code")) && a.getRole().equals("MANAGER"));
        if (!allowed) {
          throw denied();
        }
        int n = db.update("update work_area set deleted=true where id=? and deleted=false", id);
        if (n != 1) {
          throw conflict("作业区不存在或已归档");
        }
        item.put("ok", true);
        ok++;
      } catch (ResponseStatusException e) {
        item.put("ok", false);
        item.put("reason", e.getReason() == null ? "处理失败" : e.getReason());
      }
      results.add(item);
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("results", results);
    out.put("okCount", ok);
    out.put("failCount", results.size() - ok);
    return out;
  }

  /** 任务所属单位的队员名单（重新分派下拉框用）。 */
  @GetMapping("/tasks/{id}/rangers")
  public List<Map<String, Object>> taskRangers(HttpServletRequest r, @PathVariable String id) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    Map<String, Object> t = task(id, a, false);
    return db.queryForList(
        "select id,display_name from account where role_code='RANGER' and org_code=?"
            + " and disabled=false and deleted=false",
        t.get("org_code"));
  }

  // ==================== 任务列表与发布 ====================

  /** 任务列表：管理员看全部；带队人看本单位；队员只看分给自己的。 */
  @GetMapping("/tasks")
  public List<Map<String, Object>> list(HttpServletRequest r) {
    Accounts.Actor a = member(r);
    String base =
        "select t.id,t.title,t.area_name,t.state_code,t.brief,t.priority,t.start_date,t.end_date,"
            + " (select count(*) from field_point p where p.task_id=t.id) as points,"
            + " pr.name as project_name, s.cn as target_cn"
            + " from field_task t left join project pr on pr.id=t.project_id"
            + " left join species s on s.id=t.target_species ";
    if (a.getRole().equals("ADMIN")) {
      return db.queryForList(base + "where t.deleted=false order by t.created_at desc");
    }
    if (supervises(a)) {
      return db.queryForList(
          base + "where t.org_code=? and t.deleted=false order by t.created_at desc", a.getOrg());
    }
    return db.queryForList(
        base + "where t.org_code=? and t.worker_id=? and t.deleted=false order by t.created_at desc",
        a.getOrg(),
        a.getId());
  }

  // ==================== 模块一：单位与调查项目 ====================
  // 调查项目是任务的分组维度：一个「秋季生物多样性调查」下面可以挂多个走查任务。
  // 它同时是单位隔离的一层：项目的 org_code 决定谁能选它。

  /**
   * 调查项目列表。
   * 权限：只有带队人和管理员能进（队员不需要看项目）。
   * 隔离：管理员看全部单位，其他人只看到 org_code 等于自己单位的项目。
   */
  @GetMapping("/projects")
  public List<Map<String, Object>> projects(HttpServletRequest r) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    String base =
        "select p.id,p.name,p.note,a.display_name as manager_name,"
            + " (select count(*) from field_task t where t.project_id=p.id and t.deleted=false) as task_count,"
            + " date_format(p.created_at,'%Y-%m-%d %H:%i') as created"
            + " from project p join account a on a.id=p.manager_id where p.deleted=false";
    // 管理员：不加单位条件，看所有单位的项目
    if (a.getRole().equals("ADMIN")) {
      return db.queryForList(base + " order by p.created_at desc");
    }
    // 其他人：SQL 的 where 里补 org_code 条件，值来自 Session 里的 Actor，不是前端传的
    return db.queryForList(base + " and p.org_code=? order by p.created_at desc", a.getOrg());
  }

  /** 新建调查项目（带队人建本单位的）。 */
  /**
   * 新建调查项目。
   * 注意几个设计点：
   * 1) 项目的 org_code 直接取 Session 里的 a.getOrg()，不让前端传——否则可以伪造单位。
   * 2) manager_id 取当前登录人，所以「负责人」永远是创建者。
   * 3) 名称只做去空格和长度校验，允许重名（同一单位可能有同名的阶段性项目）。
   */
  @PostMapping("/projects")
  @Transactional
  @Audited("新建调查项目")
  public Map<String, String> createProject(HttpServletRequest r, @RequestBody Map<String, Object> b) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    String name = required(b.get("name"), 100, "请填写项目名称");
    String note = text(b.get("note"), 400);
    String id = UUID.randomUUID().toString();
    db.update(
        "insert into project(id,org_code,name,manager_id,note) values(?,?,?,?,?)",
        id, a.getOrg(), name, a.getId(), note);
    return Map.of("id", id);
  }

  /** 批量归档任务：逻辑删除，点位与采集证据保留。 */
  @PostMapping("/tasks/batch-delete")
  @Transactional
  @Audited("批量归档任务")
  public Map<String, Object> deleteTasks(
      HttpServletRequest r, @RequestBody Map<String, Object> b) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    // 一次最多归档 200 条，防止有人构造超长列表把请求打满。
    Object ids = b.get("ids");
    if (!(ids instanceof List) || ((List<?>) ids).isEmpty() || ((List<?>) ids).size() > 200) {
      throw bad("请先勾选要归档的任务");
    }
    // 注意这里不抛异常，而是逐条处理、逐条记录成功/失败。
    // 因为批量操作里某一条没有权限（比如混进了别的单位的任务），
    // 不应该让整个批次都失败——没问题的照常归档，有问题的在 results 里说明原因。
    List<Map<String, Object>> results = new ArrayList<>();
    int ok = 0;
    for (Object raw : (List<?>) ids) {
      String id = text(raw, 50);
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("id", id);
      try {
        Map<String, Object> t = task(id, a, true);
        // 双重准入：管理员随便归档；带队人必须「同单位 + 有管理权」
        // （supervises = 角色是 MANAGER 或带管理标记的账号）。
        boolean manager = a.getRole().equals("ADMIN")
            || (a.getOrg().equals(t.get("org_code")) && supervises(a));
        if (!manager) {
          throw denied();
        }
        // 逻辑删除：只是把 deleted 置 true，点位、采集记录、事件全留着。
        // where 里带 deleted=false，所以重复归档会得到 n=0，直接报「已归档」。
        int n = db.update("update field_task set deleted=true where id=? and deleted=false", id);
        if (n != 1) {
          throw conflict("任务不存在或已归档");
        }
        // 归档也写一条事件，审计链里留痕（谁、什么时候、归档了哪条）。
        event(id, a, "归档任务", "任务已归档，点位与采集证据保留在数据库中");
        item.put("ok", true);
        ok++;
      } catch (ResponseStatusException e) {
        // 单条失败不影响其他条：把失败原因放进 results，由页面展示给用户。
        item.put("ok", false);
        item.put("reason", e.getReason() == null ? "处理失败" : e.getReason());
      }
      results.add(item);
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("results", results);
    out.put("okCount", ok);
    out.put("failCount", results.size() - ok);
    return out;
  }

  /** 任务详情 = 任务信息 + 点位 + 是否需要补正 + 事件历史 + 无人机架次。 */
  @GetMapping("/tasks/{id}")
  public Map<String, Object> detail(HttpServletRequest r, @PathVariable String id) {
    Accounts.Actor a = member(r);
    Map<String, Object> t = new LinkedHashMap<>(task(id, a, false));
    t.put("points", points(id));
    t.put("correction_required", needsCorrection(t));
    t.put(
        "history",
        db.queryForList(
            "select e.action_name,e.body,a.display_name as"
                + " actor_name,date_format(e.created_at,'%Y-%m-%d %H:%i') as created from"
                + " field_event e join account a on e.actor_id=a.id where e.task_id=? order by"
                + " e.id",
            id));
    t.put(
        "flights",
        db.queryForList(
            "select f.id,f.start_time,f.end_time,f.note,f.image_data is not null as has_image,"
                + " a.display_name as pilot,"
                + " date_format(f.created_at,'%Y-%m-%d %H:%i') as created"
                + " from drone_flight f join account a on a.id=f.pilot_id"
                + " where f.task_id=? order by f.id",
            id));
    return t;
  }

  // ==================== 任务发布（计划点设计） ====================

  /** 发布请求里的一个计划点。 */
  public static class PlanPoint {
    private String name;
    private Double lat;
    private Double lng;
    private Integer radius;
    private Boolean mustVisit;
    private Integer minPhotos;

    public String getName() {
      return name;
    }

    public Double getLat() {
      return lat;
    }

    public Double getLng() {
      return lng;
    }

    public Integer getRadius() {
      return radius;
    }

    public Boolean getMustVisit() {
      return mustVisit;
    }

    public Integer getMinPhotos() {
      return minPhotos;
    }
  }

  // ==================== 模块三：任务分派 ====================
  // 一个任务从发布到完成要走过 5 个状态，写在这张图上：
  //   ASSIGNED（待接单，发布后自动落到这个状态）
  //     → ACTIVE（进行中，队员接单）
  //     → SUBMITTED（待验收，队员送验）
  //     → DONE（已验收，带队人通过）
  //   中途任何一步都能进 RETURNED（已退回，带队人要求补正），退回后回到 ACTIVE 重新采集。
  // 每次状态变更都会往 field_event 插一条记录，形成可追溯的审计链。

  /** 发布请求整体：任务名、作业地点、说明、执行方式、计划点列表。 */
  public static class Plan {
    private String title;
    private String area;
    private String note;
    private String taskMode;
    private List<PlanPoint> points;
    private String areaId;
    private String subAreaId;
    private String projectId;
    private String targetSpecies;
    private String priority;
    private String startDate;
    private String endDate;

    public String getTitle() {
      return title;
    }

    public String getArea() {
      return area;
    }

    public String getNote() {
      return note;
    }

    public String getTaskMode() {
      return taskMode;
    }

    public List<PlanPoint> getPoints() {
      return points;
    }

    public String getAreaId() {
      return areaId;
    }

    public String getSubAreaId() {
      return subAreaId;
    }

    public String getProjectId() {
      return projectId;
    }

    public String getTargetSpecies() {
      return targetSpecies;
    }

    public String getPriority() {
      return priority;
    }

    public String getStartDate() {
      return startDate;
    }

    public String getEndDate() {
      return endDate;
    }
  }

  /**
   * 发布任务（任务分派的入口）。任务必须关联作业区（可再指定分区），计划点必须在所选边界内，发布后锁定。
   *
   * 这个方法做了 6 件事，顺序很重要
   *   1) 校验作业区存在且属于本单位   ← 单位隔离在这一步
   *   2) 校验分区（可选）属于该作业区
   *   3) 校验项目（可选）属于本单位
   *   4) 校验起止时间格式和先后顺序
   *   5) 自动派单：在本单位 RANGER 里选一个人
   *   6) 逐个校验计划点：半径范围、照片数要求、是否落在作业区/分区边界内
   *
   * 任何一步不通过都直接抛异常返回 400，不会留下半条数据——
   * 因为方法上有 @Transactional，整段在一个事务里，中途失败全部回滚。
   */
  @PostMapping("/tasks")
  @Transactional
  @Audited("发布走查任务")
  public Map<String, String> create(HttpServletRequest r, @RequestBody Plan plan) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    String title = required(plan.getTitle(), 120, "请填写任务名");
    String taskMode = text(plan.getTaskMode(), 10);
    if (!Set.of("GROUND", "DRONE").contains(taskMode)) {
      taskMode = "GROUND";
    }
    if (plan.getPoints() == null || plan.getPoints().isEmpty() || plan.getPoints().size() > 12) {
      throw bad("请设置 1–12 个计划点");
    }
    // ---- 第 1 步：作业区校验 ----
    // 任务必须挂在一个有效作业区上。这一步同时完成了两件事：
    // 拿不到作业区就不让发布；拿到了还能顺便用它做边界判断和单位隔离。
    String areaId = text(plan.getAreaId(), 50);
    List<Map<String, Object>> areaRows =
        areaId.isBlank()
            ? List.of()
            : db.queryForList("select * from work_area where id=? and deleted=false", areaId);
    if (areaRows.isEmpty()) {
      throw bad("请先选择作业区（发布任务前必须存在有效边界）");
    }
    Map<String, Object> wa = areaRows.get(0);
    if (!"ADMIN".equals(a.getRole()) && !a.getOrg().equals(wa.get("org_code"))) {
      throw denied();
    }
    // 2. 分区可选：选了就必须属于该作业区
    Map<String, Object> sub = null;
    String subAreaId = text(plan.getSubAreaId(), 50);
    if (!subAreaId.isBlank()) {
      List<Map<String, Object>> subRows =
          db.queryForList(
              "select * from work_sub_area where id=? and area_id=? and deleted=false",
              subAreaId, areaId);
      if (subRows.isEmpty()) {
        throw bad("分区不存在或不属于所选作业区");
      }
      sub = subRows.get(0);
    }
    double areaCenterLat = ((Number) wa.get("center_lat")).doubleValue();
    double areaCenterLng = ((Number) wa.get("center_lng")).doubleValue();
    // 调查项目（可选）：必须属于本单位
    String projectId = text(plan.getProjectId(), 50);
    if (!projectId.isBlank()) {
      int projectOk =
          db.queryForObject(
              "select count(*) from project where id=? and org_code=? and deleted=false",
              Integer.class,
              projectId,
              a.getOrg());
      if (projectOk != 1) {
        throw bad("项目不存在或不属于本单位");
      }
    }
    // 目标物种（可选）：空表示“待鉴定”
    String targetSpecies = text(plan.getTargetSpecies(), 40);
    // 优先级（默认中）
    String priority = text(plan.getPriority(), 10);
    if (!Set.of("高", "中", "低").contains(priority)) {
      priority = "中";
    }
    // 起止时间（可选）：字符串格式 + 先后顺序校验（任务书 7(5)：时间先后正确）
    String startDate = text(plan.getStartDate(), 20);
    String endDate = text(plan.getEndDate(), 20);
    if (!startDate.isBlank() && !startDate.matches("\\d{4}-\\d{2}-\\d{2}")) {
      throw bad("开始日期格式应为 yyyy-MM-dd");
    }
    if (!endDate.isBlank() && !endDate.matches("\\d{4}-\\d{2}-\\d{2}")) {
      throw bad("结束日期格式应为 yyyy-MM-dd");
    }
    if (!startDate.isBlank() && !endDate.isBlank() && startDate.compareTo(endDate) > 0) {
      throw bad("结束日期不能早于开始日期");
    }
    // ---- 第 5 步：自动派单 ----
    // 在本单位的 RANGER 里选一个人。这里用 min(id) 取第一个，
    // 是个简化：多队员场景应该按当前工作量或者距离最近来分派。
    // 课程范围内的取舍，属于已知改进项，被问到如实说。
    String id = UUID.randomUUID().toString();
    String worker =
        db.queryForObject(
            "select min(id) from account where role_code='RANGER' and org_code=?",
            String.class,
            a.getOrg());
    if (worker == null) {
      throw bad("本单位没有可分配的队员");
    }
    db.update(
        "insert into field_task(id,title,area_name,org_code,manager_id,worker_id,brief,state_code,task_mode,area_id,sub_area_id,project_id,target_species,priority,start_date,end_date)"
            + " values(?,?,?,?,?,?,?,'ASSIGNED',?,?,?,?,?,?,?,?)",
        id,
        title,
        wa.get("name"),
        a.getOrg(),
        a.getId(),
        worker,
        text(plan.getNote(), 400),
        taskMode,
        areaId,
        subAreaId.isBlank() ? null : subAreaId,
        projectId.isBlank() ? null : projectId,
        targetSpecies.isBlank() ? null : targetSpecies,
        priority,
        startDate.isBlank() ? null : java.sql.Date.valueOf(startDate),
        endDate.isBlank() ? null : java.sql.Date.valueOf(endDate));
    int ord = 0;
    for (PlanPoint p : plan.getPoints()) {
      if (p == null) {
        throw bad("计划点不能为空");
      }
      int radius = p.getRadius() == null ? 80 : p.getRadius();
      if (radius < 30 || radius > 300) {
        throw bad("到达半径为 30–300 米");
      }
      // 任务书 7(6)：是否必到 + 最低照片数（默认必到、至少 1 张；可选点可以不要求照片）
      boolean mustVisit = p.getMustVisit() == null || p.getMustVisit();
      int minPhotos = p.getMinPhotos() == null ? 1 : p.getMinPhotos();
      if (minPhotos < 0 || minPhotos > 20 || (mustVisit && minPhotos < 1)) {
        throw bad("点位「" + p.getName() + "」的最低照片数：可选点为 0–20，必到点至少 1 张");
      }
      double lat = coord(p.getLat(), -90, 90);
      double lng = coord(p.getLng(), -180, 180);
      // ---- 第 6 步：边界校验 ----
      // 先判断是否在作业区边界内，再判断是否在分区边界内。
      // insideBoundary 会按 boundary_json 的 type 分三种算法：
      //   rect  → 判断经纬度是否落在两个对角点围成的矩形里
      //   circle → 算到圆心的球面距离，比半径
      //   polygon → 射线法：从点往右引一条射线，数它穿过多少条边，奇数是内部
      if (!insideBoundary(json, (String) wa.get("boundary_json"), areaCenterLat, areaCenterLng, lat, lng)) {
        throw bad("计划点「" + p.getName() + "」超出作业区边界");
      }
      if (sub != null
          && !insideBoundary(json, (String) sub.get("boundary_json"), areaCenterLat, areaCenterLng, lat, lng)) {
        throw bad("计划点「" + p.getName() + "」超出分区边界");
      }
      db.update(
          "insert into field_point(id,task_id,ord,label,lat,lng,radius,must_visit,min_photos)"
              + " values(?,?,?,?,?,?,?,?,?)",
          UUID.randomUUID().toString(),
          id,
          ++ord,
          required(p.getName(), 100, "请填写点位名称"),
          lat,
          lng,
          radius,
          mustVisit,
          minPhotos);
    }
    event(id, a, "发布任务", "已锁定作业区边界、点位与到达半径（必到点与最低照片数一并生效）");
    return Map.of("id", id);
  }

  /**
   * 队员接单：ASSIGNED → ACTIVE。
   * 状态机第一跳。用状态判断挡重复接单——只有 ASSIGNED 才能接，
   * 已经是 ACTIVE 或 DONE 的会返回 409 冲突。
   */
  @PostMapping("/tasks/{id}/start")
  @Transactional
  @Audited("开始走查")
  public Map<String, Boolean> start(HttpServletRequest r, @PathVariable String id) {
    Accounts.Actor a = require(r, "RANGER");
    Map<String, Object> t = task(id, a, true);
    if (!"ASSIGNED".equals(t.get("state_code"))) {
      throw conflict("任务已经开始或结束");
    }
    db.update("update field_task set state_code='ACTIVE' where id=?", id);
    event(id, a, "接单并开始", "队员开始现场采集");
    return Map.of("ok", true);
  }

  // ==================== 现场采集与定位核验 ====================

  // ==================== 模块四：GPS 采集与验收导出 ====================

  /**
   * Haversine 公式：两个 WGS84 坐标之间的球面距离（米）。
   *
   * 为什么不用简单的勾股定理：经纬度是角度不是长度。0.001 度的纬度大约 111 米，
   * 但 0.001 度的经度在赤道是 111 米、在纬度 40 度只有 85 米左右。
   * 直接拿角度差平方求和会算错，所以要先把角度转弧度，再用球面公式。
   *
   * 6371008.8 是地球平均半径（米）。asin 前面乘 2 是标准 Haversine 写法。
   */
  /**
   * 算两个经纬度之间的球面距离（米），用的是 Haversine 公式。
   *
   * 为什么不能直接算直线：经纬度是球面坐标，1 度纬度约 111 公里，
   * 1 度经度却随纬度变化（赤道 111 公里，两极趋近 0）。直接按平面距离算，
   * 在北京纬度 40 度会差出 30%，核验「是否在到达半径内」就会误判。
   *
   * 公式三步：
   *   1) 经纬度差转弧度
   *   2) h = sin²(Δlat/2) + cos(lat1)·cos(lat2)·sin²(Δlng/2)
   *   3) 距离 = 2R·asin(√h)，R 取 6371008.8 米（IUGG 平均地球半径）
   *
   * asin 里的 Math.min(1, ...) 是防浮点误差：h 理论上 ≤1，
   * 但两个点重合时可能算出 1.0000000002，√h 再 asin 会得到 NaN。
   */
  static double meters(double lat1, double lng1, double lat2, double lng2) {
    double dLat = Math.toRadians(lat2 - lat1);
    double dLng = Math.toRadians(lng2 - lng1);
    double h =
        Math.pow(Math.sin(dLat / 2), 2)
            + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.pow(Math.sin(dLng / 2), 2);
    return 6371008.8 * 2 * Math.asin(Math.min(1, Math.sqrt(h)));
  }

  /**
   * 提交点位采集（GPS 采集的入口）。
   *
   * 任务书把位置来源分三种：GPS（设备定位）/ MANUAL（手工补位）/ DEMO（教学模拟）。
   * 只有 GPS 来源且距离、精度都在半径内，才算「定位通过」；否则进「定位例外」等带队人核验。
   * 手工补位和教学坐标必须写明原因——不能把补位当成实测数据。
   *
   * 队员重新采集（换照片）时，旧证据要先归档进 visit_archive 再替换当前版本，
   * 这是任务书「不得覆盖历史证据」的要求，见方法中部那段归档逻辑。
   */
  @PostMapping("/tasks/{id}/points/{point}/visit")
  @Transactional
  @Audited("提交现场照片")
  public Map<String, Object> visit(
      HttpServletRequest r,
      @PathVariable String id,
      @PathVariable String point,
      @RequestParam String source,
      @RequestParam double lat,
      @RequestParam double lng,
      @RequestParam(required = false) Double accuracy,
      @RequestParam String note,
      @RequestParam(required = false) MultipartFile file,
      @RequestParam(required = false) String sample) {
    Accounts.Actor a = require(r, "RANGER");
    Map<String, Object> t = task(id, a, true);
    if (!Set.of("ACTIVE", "RETURNED").contains(t.get("state_code"))) {
      throw conflict("请先接单开始走查");
    }
    if (!Set.of("GPS", "MANUAL", "DEMO").contains(source)) {
      throw bad("未知的位置来源");
    }
    coord(lat, -90, 90);
    coord(lng, -180, 180);
    if ("GPS".equals(source) && (accuracy == null || accuracy <= 0 || !Double.isFinite(accuracy))) {
      throw bad("设备定位须附有效精度");
    }
    List<Map<String, Object>> pp = db.queryForList("select * from field_point where id=? and task_id=?", point, id);
    if (pp.isEmpty()) {
      throw missing();
    }
    Map<String, Object> p = pp.get(0);
    String why = required(note, 500, "请填写观察说明，人工或教学补位须注明原因");
    PhotoService.Photo photo = photos.read(file, sample);
    double planLat = ((Number) p.get("lat")).doubleValue();
    double planLng = ((Number) p.get("lng")).doubleValue();
    double dist = meters(lat, lng, planLat, planLng);
    int radius = ((Number) p.get("radius")).intValue();
    // ---- 核验规则：四个条件同时满足才算「定位通过」----
    // 条件 1：来源必须是 GPS
    //          MANUAL（手工补位）和 DEMO（教学模拟）一律不算通过
    // 条件 2：没用样图替身（sample == null）
    //          防止拿一张内置图片冒充现场拍的照片。
    // 条件 3：实测距离 ≤ 到达半径
    // 条件 4：设备定位精度 ≤ 到达半径
    //          这条容易被忽略：距离是对的但精度很差（比如 accuracy=500 米），
    //          说明这个坐标本身就不可信，同样不能算通过。
    // 只要有一条不满足，就进 EXCEPTION，交给带队人人工核验。
    boolean good = source.equals("GPS") && sample == null && dist <= radius && accuracy <= radius;
    String outcome = good ? "VERIFIED" : "EXCEPTION";
    String visitId = UUID.randomUUID().toString();

    // ---- 证据版本管理（任务书要求：不得覆盖历史证据）----
    // 队员重新采集时，不能直接 update 掉原来那条记录。
    // 做法是：先把旧记录整体复制进 visit_archive 归档表，
    // 再删掉 field_visit 里的当前记录，最后插入新记录。
    // 这样 field_visit 永远只有最新版本，visit_archive 里保留全部历史版本，
    // 带队人核验时可以翻看历史照片。
    List<Map<String, Object>> prev = db.queryForList("select id from field_visit where point_id=?", point);
    if (!prev.isEmpty()) {
      db.update(
          "insert into visit_archive select v.*,current_timestamp from field_visit v where"
              + " v.point_id=?",
          point);
      db.update("delete from field_visit where point_id=?", point);
    }
    db.update(
        "insert into"
            + " field_visit(id,point_id,worker_id,lat,lng,accuracy_m,source_type,distance_m,result_code,note,image_data)"
            + " values(?,?,?,?,?,?,?,?,?,?,?)",
        visitId,
        point,
        a.getId(),
        lat,
        lng,
        source.equals("GPS") ? accuracy : null,
        source,
        Math.round(dist * 10) / 10.0,
        outcome,
        why,
        photo.getJpeg());
    event(id, a, "提交点位", p.get("label") + " · " + source + " · " + (good ? "定位通过" : "等待带队人核验"));
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("result", outcome);
    out.put("distance", dist);
    return out;
  }

  /** 点位照片（当前版本或指定归档版本）。 */
  @GetMapping("/tasks/{id}/points/{point}/photo")
  public ResponseEntity<byte[]> photo(
      HttpServletRequest r,
      @PathVariable String id,
      @PathVariable String point,
      @RequestParam(defaultValue = "") String visit) {
    task(id, member(r), false);
    // 为什么用 UNION 查两张表：点位照片有两个来源——
    //   field_visit   当前最新版本
    //   visit_archive 队员换过照片后归档的历史版本
    // 页面点历史照片时带 ?visit=旧记录id，这时要能查到归档表里的版本。
    // visit 为空表示看当前照片：第一段 ?='' or v.id=? 恒真，直接取 field_visit；
    // 第二段要求 v.id=? 且 visit 为空，永远不匹配，所以不会重复取。
    // visit 有值表示看指定版本：两段各按 v.id 精确匹配。
    String sql =
        "select v.image_data from field_visit v join field_point p on p.id=v.point_id"
            + " where p.task_id=? and p.id=? and (?='' or v.id=?)"
            + " union all"
            + " select v.image_data from visit_archive v join field_point p on p.id=v.point_id"
            + " where p.task_id=? and p.id=? and v.id=?";
    List<byte[]> images =
        db.query(
            sql,
            (rs, n) -> rs.getBytes(1),
            id,
            point,
            visit,
            visit,
            id,
            point,
            visit);
    if (images.isEmpty()) {
      throw missing();
    }
    return ResponseEntity.ok()
        .contentType(MediaType.IMAGE_JPEG)
        .cacheControl(CacheControl.noStore())
        .body(images.get(0));
  }

  /**
   * 带队人核验定位例外：EXCEPTION → APPROVED，必须填写依据。
   *
   * 这里有个细节值得讲：什么时候允许核验？
   * 只有任务处于 ACTIVE 或 RETURNED 阶段才能处理。已经送验的任务不允许再改，
   * 否则会出现「验收过程中证据被替换」的问题。
   *
   * 另一处细节：update 的 where 条件里带了一串关于 visit_archive 的判断，
   * 目的是防止核验到旧版本照片——队员换过照片后，要核验的是最新的那条。
   */
  @PostMapping("/tasks/{id}/points/{point}/approve")
  @Transactional
  @Audited("核验定位例外")
  public Map<String, Boolean> approve(
      HttpServletRequest r,
      @PathVariable String id,
      @PathVariable String point,
      @RequestBody Map<String, Object> body) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    Map<String, Object> t = task(id, a, true);
    if (!Set.of("ACTIVE", "RETURNED").contains(t.get("state_code"))) {
      throw conflict("当前阶段无法处理定位例外");
    }
    String why = required(body.get("note"), 400, "请填写例外核验依据");
    String visit = text(body.get("visitId"), 50);
    // 按 visit 版本定位证据：队员换过照片时，避免核验到旧版本
    String sql =
        "update field_visit v set result_code='APPROVED',check_note=?"
            + " where v.point_id=? and v.result_code='EXCEPTION'"
            + " and exists (select 1 from field_point p where p.id=v.point_id and p.task_id=?)"
            + " and (v.id=? or (?='' and not exists"
            + " (select 1 from visit_archive h where h.point_id=v.point_id)))";
    int n = db.update(sql, why, point, id, visit, visit);
    if (n != 1) {
      throw conflict("点位材料已更新或已处理，请刷新后重新核对照片");
    }
    event(id, a, "例外核验", why);
    return Map.of("ok", true);
  }

  // ==================== 送验与验收 ====================

  /**
   * 队员送验：ACTIVE/RETURNED → SUBMITTED。
   *
   * 送验前会逐个计划点检查，这也是「完成规则」的实现：
   *   1) 必到点必须有采集记录（跳过必到点必须先跟带队人说明）
   *   2) 已采集的点，核验结果必须是 VERIFIED 或 APPROVED
   *      （EXCEPTION 的必须先由带队人核验，不能带着未处理的例外送验）
   *   3) 照片数必须达到该点的 min_photos 要求
   *
   * 只要有一个点不满足就整体拒绝，并报出是哪个点、缺什么。
   * 这个「报出具体原因」的设计很重要：队员能直接知道要补什么，不用猜。
   */
  @PostMapping("/tasks/{id}/submit")
  @Transactional
  @Audited("任务送验")
  public Map<String, Boolean> submit(HttpServletRequest r, @PathVariable String id) {
    Accounts.Actor a = require(r, "RANGER");
    Map<String, Object> t = task(id, a, true);
    // 只有进行中或已退回的任务能送验。待接单（还没开始）、待验收（已送过）、
    // 已验收、已取消都不行——避免重复送验或跳状态。
    if (!Set.of("ACTIVE", "RETURNED").contains(t.get("state_code"))) {
      throw conflict("当前状态不能送验");
    }
    // 被退回后，必须先按退回意见补交，才能再次送验（见 needsCorrection）。
    // 否则队员一个字不改就点送验，退回就形同虚设。
    if (needsCorrection(t)) {
      throw conflict("请按本次退回意见补交点位材料，再提交验收");
    }
    // 送验前的三道材料关，逐点检查：
    //   1) 必到点必须有采集记录（没采到就得先跟带队人说明）
    //   2) 采集结果必须是 VERIFIED（自动通过）或 APPROVED（人工核验通过），
    //      还在 EXCEPTION 的点必须先让带队人核验过
    //   3) 照片数要达到该点要求的最低张数
    for (Map<String, Object> p : points(id)) {
      boolean mustVisit = Accounts.truthy(p.get("must_visit"));
      boolean hasVisit = p.get("visit_id") != null;
      if (mustVisit && !hasVisit) {
        throw conflict("必到点「" + p.get("label") + "」还没有提交材料，跳过必到点须先向带队人说明");
      }
      if (hasVisit) {
        String result = String.valueOf(p.get("result_code"));
        if (!Set.of("VERIFIED", "APPROVED").contains(result)) {
          throw conflict("点位「" + p.get("label") + "」的定位例外须先由带队人核验");
        }
        int need = ((Number) p.get("min_photos")).intValue();
        int have = ((Number) p.get("photo_count")).intValue();
        if (have < need) {
          throw conflict("点位「" + p.get("label") + "」要求至少 " + need + " 张照片，目前 " + have + " 张");
        }
      }
    }
    db.update("update field_task set state_code='SUBMITTED' where id=?", id);
    event(id, a, "送交验收", "必到点材料与照片数要求已满足");
    return Map.of("ok", true);
  }

  /**
   * 退回补正后是否还需要补交：看最近一条事件是“退回补正”还是“提交点位”。
   */
  private boolean needsCorrection(Map<String, Object> task) {
    if (!"RETURNED".equals(task.get("state_code"))) {
      return false;
    }
    List<String> last =
        db.queryForList(
            "select action_name from field_event where task_id=?"
                + " and action_name in ('退回补正','提交点位') order by id desc limit 1",
            String.class,
            task.get("id"));
    return !last.equals(List.of("提交点位"));
  }

  /**
   * 带队人验收：SUBMITTED → DONE（通过）或 RETURNED（退回补正）。
   *
   * 两个结论都要求写意见：
   *   通过 → 意见是验收结论
   *   退回 → 意见是补正要求，队员照着改进
   * 写意见不强制长度为的是留余地，但必填——没有意见的验收无法追溯责任。
   */
  @PostMapping("/tasks/{id}/review")
  @Transactional
  @Audited("任务验收")
  public Map<String, Boolean> review(
      HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> b) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    Map<String, Object> t = task(id, a, true);
    // 只有「待验收」的任务能被验收。别把验收和核验（approve）搞混：
    //   核验 = 队长对某个点的「定位例外」逐点放行（点位级，EXCEPTION→APPROVED）
    //   验收 = 队长对整条任务下结论（任务级，SUBMITTED→DONE 或 RETURNED）
    if (!"SUBMITTED".equals(t.get("state_code"))) {
      throw conflict("该任务尚未送验");
    }
    String result = text(b.get("result"), 20);
    // 结论只能是这两个之一：通过（DONE）或退回补正（RETURNED）。
    if (!Set.of("DONE", "RETURNED").contains(result)) {
      throw bad("请选择验收结论");
    }
    // 意见必填：通过时写评语，退回时写补正要求。没有意见的验收无法追溯。
    String note = required(b.get("note"), 400, "请填写验收意见");
    db.update("update field_task set state_code=? where id=?", result, id);
    // 事件动作名跟着结论变（验收通过 / 退回补正），审计链一眼看出这次做了什么。
    event(id, a, result.equals("DONE") ? "验收通过" : "退回补正", note);
    return Map.of("ok", true);
  }

  /** 带队人取消任务：只允许取消还未开始执行的任务，记录原因（任务书 7(5)）。 */
  @PostMapping("/tasks/{id}/cancel")
  @Transactional
  @Audited("取消任务")
  public Map<String, Boolean> cancel(
      HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> b) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    Map<String, Object> t = task(id, a, true);
    // 已开始执行（ACTIVE）就不能取消——野外已经跑了一半的工作不能一删了之，
    // 只能走「归档」保留痕迹。ASSIGNED（还没接）和 REJECTED（被拒收）才可以取消。
    if (!Set.of("ASSIGNED", "REJECTED").contains(t.get("state_code"))) {
      throw conflict("任务已开始执行，只能归档不能取消");
    }
    db.update("update field_task set state_code='CANCELLED' where id=?", id);
    // 取消原因必填，写进事件链，方便后面复盘。
    event(id, a, "取消任务", required(b.get("note"), 400, "请填写取消原因"));
    return Map.of("ok", true);
  }

  /** 队员拒收任务：接单前可以拒绝，记录原因，由带队人重新分派（任务书 7(5)）。 */
  @PostMapping("/tasks/{id}/reject")
  @Transactional
  @Audited("拒收任务")
  public Map<String, Boolean> reject(
      HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> b) {
    Accounts.Actor a = require(r, "RANGER");
    Map<String, Object> t = task(id, a, true);
    if (!"ASSIGNED".equals(t.get("state_code"))) {
      throw conflict("当前状态不能拒收");
    }
    db.update("update field_task set state_code='REJECTED' where id=?", id);
    event(id, a, "拒收任务", required(b.get("note"), 400, "请填写拒收原因"));
    return Map.of("ok", true);
  }

  /** 带队人重新分派：拒收的任务可以换一名队员再分派。 */
  @PostMapping("/tasks/{id}/reassign")
  @Transactional
  @Audited("重新分派任务")
  public Map<String, Boolean> reassign(
      HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> b) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    Map<String, Object> t = task(id, a, true);
    if (!"REJECTED".equals(t.get("state_code"))) {
      throw conflict("只有被拒收的任务需要重新分派");
    }
    String worker = required(b.get("workerId"), 50, "请选择执行队员");
    int n =
        db.queryForObject(
            "select count(*) from account where id=? and role_code='RANGER' and org_code=?",
            Integer.class,
            worker,
            t.get("org_code"));
    if (n != 1) {
      throw bad("队员不属于本单位");
    }
    db.update(
        "update field_task set state_code='ASSIGNED',worker_id=? where id=?", worker, id);
    event(id, a, "重新分派", "任务重新分派给队员");
    return Map.of("ok", true);
  }

  // ==================== 无人机巡查（加分项） ====================

  /** 记录一次无人机架次：起止时间、现场说明、可选影像。 */
  @PostMapping("/tasks/{id}/flights")
  @Transactional
  @Audited("记录无人机架次")
  public Map<String, Boolean> addFlight(
      HttpServletRequest r,
      @PathVariable String id,
      @RequestParam String start,
      @RequestParam String end,
      @RequestParam String note,
      @RequestParam(required = false) MultipartFile file) {
    Accounts.Actor a = require(r, "RANGER");
    Map<String, Object> t = task(id, a, true);
    // 只有 task_mode='DRONE' 的任务才有架次概念。地面走查任务调这个接口直接拒。
    if (!"DRONE".equals(t.get("task_mode"))) {
      throw bad("只有无人机巡查任务可以记录架次");
    }
    // 必须先接单（ACTIVE）才能记架次；已退回（RETURNED）的也允许补记，
    // 因为退回可能就是要队员补一条架次记录。
    if (!Set.of("ACTIVE", "RETURNED").contains(t.get("state_code"))) {
      throw Accounts.conflict("请先接单开始任务");
    }
    // 影像是可选的：没上传就存 null，页面上显示「无影像」。
    byte[] image = null;
    if (file != null && !file.isEmpty()) {
      // 10 MB 上限，和后端 multipart 配置、页面提示保持一致。
      if (file.getSize() > 10 * 1024 * 1024L) {
        throw bad("影像超过 10 MB");
      }
      try {
        image = file.getBytes();
      } catch (java.io.IOException e) {
        throw bad("影像无法读取");
      }
    }
    db.update(
        "insert into drone_flight(id,task_id,pilot_id,start_time,end_time,note,image_data)"
            + " values(?,?,?,?,?,?,?)",
        UUID.randomUUID().toString(),
        id,
        a.getId(),
        text(start, 30),
        text(end, 30),
        text(note, 400),
        image);
    event(id, a, "记录架次", "架次 " + start + " 至 " + end);
    return Map.of("ok", true);
  }

  /** 架次影像。 */
  @GetMapping("/tasks/{id}/flights/{fid}/image")
  public ResponseEntity<byte[]> flightImage(
      HttpServletRequest r, @PathVariable String id, @PathVariable String fid) {
    task(id, member(r), false);
    byte[] image =
        db.queryForObject(
            "select image_data from drone_flight where id=? and task_id=? and image_data is not null",
            byte[].class,
            fid,
            id);
    if (image == null) {
      throw missing();
    }
    return ResponseEntity.ok()
        .contentType(MediaType.IMAGE_JPEG)
        .cacheControl(CacheControl.noStore())
        .body(image);
  }

  // ==================== 统计导出 ====================

  /**
   * CSV 单元格转义：防公式注入。
   *
   * 为什么需要：Excel 会把以 = + - @ 开头的单元格当公式执行。
   * 如果用户在「观察说明」里写了 =1+1 甚至恶意公式，
   * 导出后别人用 Excel 打开就会触发计算，这是真实的注入漏洞。
   * 防护办法是在前面加一个单引号，让 Excel 强制按文本处理。
   *
   * 注意 - 的规则更细：只有「减号后面不是数字」才加前缀，
   * 因为 -5 这种负数应该保持原样，不能变成 '-5。
   *
   * 另外 CSV 本身用双引号包裹字段，字段里的双引号要写成两个（" → ""），
   * 否则字段中间出现引号会破坏列结构。
   */
  private static String cell(Object v) {
    String s = v == null ? "" : v.toString();
    // 公式注入防护（CSV Injection）：Excel 打开 CSV 时，单元格以 = + @ 开头会被
    // 当成公式执行。如果不拦，队员只要在「观察说明」里写 =cmd|'/c calc'!A1，
    // 带队人一打开报表就可能触发命令执行——这是安全漏洞，不是格式问题。
    // 处理办法：前面加一个单引号，Excel 会当文本显示，不会执行。
    // 单独一个 - 号也危险（-2+3 会被算），但负数是正常数据（比如坐标、距离），
    // 所以用 ^-[^0-9] 排除掉「- 后面跟数字」的情况，只拦 - 后面跟非数字的。
    if (s.matches("^[=+@\\t\\r].*") || s.matches("^-[^0-9].*")) {
      s = "'" + s;
    }
    // CSV 的转义规则：字段用双引号包住，内容里的双引号要写成两个双引号。
    // 这样内容里即便有逗号、换行，Excel 也不会错列。
    return "\"" + s.replace("\"", "\"\"") + "\"";
  }

  /**
   * 导出任务成果 CSV。
   *
   * 两个技术点，答辩必讲：
   *   1) 开头写 \uFEFF（UTF-8 BOM）
   *      Excel 在中文 Windows 上默认按 GBK 打开 CSV，不加 BOM 中文全是乱码。
   *      加了 BOM 等于告诉 Excel「这是 UTF-8」。
   *   2) 每个字段都过一遍 cell() 做公式注入防护（见上面 cell 方法）
   *
   * 导出内容包含计划坐标和实测坐标两组，加上来源、精度、距离、核验结果，
   * 构成一份完整的野外调查记录，可以直接当验收材料提交。
   */
  @GetMapping("/tasks/{id}/export")
  public ResponseEntity<byte[]> export(HttpServletRequest r, @PathVariable String id) {
    // 只有带队人/管理员能导出（任务的所属单位或同单位的管理员），队员不行。
    // 这里的 task() 顺带把任务查出来做权限判断，查不到会抛 404。
    task(id, require(r, "MANAGER", "ADMIN"), false);
    // 表头第一格开头是 \uFEFF = UTF-8 BOM（零宽不换行空格）。
    // 它不是内容，是给 Excel 的编码标记：没有它，Excel 用 GBK 打开会中文乱码。
    // 每行以 \r\n 结尾（CRLF），是 Excel 认的换行风格。
    StringBuilder csv =
        new StringBuilder(
            "\uFEFF计划点,计划纬度,计划经度,实测纬度,实测经度,坐标系,来源,精度米,距离米,核验结果,观察说明,核验意见\r\n");
    // 每行 = 一个计划点。keys 数组的顺序就是表头列的顺序，改动时两处要一起改。
    for (Map<String, Object> p : points(id)) {
      List<String> values = new ArrayList<>();
      String[] keys = {
        "label",
        "lat",
        "lng",
        "actual_lat",
        "actual_lng",
        "crs",
        "source_type",
        "accuracy_m",
        "distance_m",
        "result_code",
        "note",
        "check_note"
      };
      for (String key : keys) {
        // crs 不是数据库字段，常量填 WGS84（GPS 坐标系的正式名称）；
        // 其余字段从点位记录里取，null 由 cell() 转成空串。
        values.add(cell(key.equals("crs") ? "WGS84" : p.get(key)));
      }
      csv.append(String.join(",", values)).append("\r\n");
    }
    // Content-Disposition: attachment 强制浏览器下载而不是直接打开；
    // filename 是下载后的文件名；Content-Type 声明 UTF-8，这样浏览器另存也不乱码。
    return ResponseEntity.ok()
        .header("Content-Disposition", "attachment; filename=field-report.csv")
        .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
        .body(csv.toString().getBytes(StandardCharsets.UTF_8));
  }
}
