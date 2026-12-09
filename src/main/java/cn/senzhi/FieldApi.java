package cn.senzhi;

import static cn.senzhi.Accounts.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/field")
public class FieldApi {
  private final JdbcTemplate db;
  private final PhotoService photos;
  private final ObjectMapper json;

  public FieldApi(JdbcTemplate db, PhotoService photos, ObjectMapper json) {
    this.db = db;
    this.photos = photos;
    this.json = json;
  }

  private boolean supervises(Actor a) {
    return a.role().equals("MANAGER") || a.role().equals("ADMIN");
  }

  private Actor member(HttpServletRequest r) {
    return require(r, "MANAGER", "RANGER", "ADMIN");
  }

  @GetMapping("/areas")
  public List<?> areas(HttpServletRequest r) {
    var a = require(r, "MANAGER", "RANGER", "ADMIN");
    // 建档人取自 account.display_name；作业区与任务同理按单位隔离，管理员看全平台
    String base =
        "select w.id,w.name,w.org_code,w.habitat,w.center_lat,w.center_lng,w.boundary_json,"
            + " w.state_code,w.manager_id,acc.display_name as manager_name,"
            + " formatdatetime(w.created_at,'yyyy-MM-dd HH:mm') as created"
            + " from work_area w left join account acc on acc.id=w.manager_id"
            + " where w.deleted=false";
    if (a.role().equals("ADMIN"))
      return db.queryForList(base + " order by w.created_at desc");
    return db.queryForList(base + " and w.org_code=? order by w.created_at desc", a.org());
  }

  @PostMapping("/areas/batch-delete")
  @Transactional
  @Audited("批量归档作业区")
  public Map<String, Object> deleteAreas(
      HttpServletRequest r, @RequestBody Map<String, Object> b) {
    var a = require(r, "MANAGER", "ADMIN");
    Object ids = b.get("ids");
    if (!(ids instanceof List<?> list) || list.isEmpty() || list.size() > 200)
      throw bad("请先勾选要归档的作业区");
    var results = new ArrayList<Map<String, Object>>();
    int ok = 0;
    for (Object raw : list) {
      String id = text(raw, 50);
      var item = new LinkedHashMap<String, Object>();
      item.put("id", id);
      try {
        var rows =
            db.queryForList(
                "select * from work_area where id=? and deleted=false for update", id);
        if (rows.isEmpty()) throw missing();
        var wa = rows.get(0);
        if (!a.role().equals("ADMIN") && !a.org().equals(wa.get("org_code"))) throw denied();
        // 关联约束：仍被在办任务引用的作业区不允许归档，避免任务失去空间依据
        int live =
            db.queryForObject(
                "select count(*) from field_task where area_id=? and deleted=false and"
                    + " state_code<>'DONE'",
                Integer.class,
                id);
        if (live > 0) throw conflict("还有 " + live + " 个在办任务关联该作业区，请先完成或归档任务");
        int n = db.update("update work_area set deleted=true where id=? and deleted=false", id);
        if (n != 1) throw conflict("作业区不存在或已归档");
        db.update(
            "insert into field_event(task_id,actor_id,action_name,body)"
                + " select id,?,'归档作业区',? from field_task where area_id=? and deleted=false",
            a.id(),
            "关联作业区「" + text(wa.get("name"), 100) + "」已归档",
            id);
        item.put("ok", true);
        ok++;
      } catch (ResponseStatusException e) {
        item.put("ok", false);
        item.put("reason", e.getReason() == null ? "处理失败" : e.getReason());
      }
      results.add(item);
    }
    return Map.of("results", results, "okCount", ok, "failCount", results.size() - ok);
  }

  public record AreaForm(
      String name, String habitat, Double centerLat, Double centerLng, String boundary) {}

  @PostMapping("/areas")
  @Transactional
  @Audited("新建作业区")
  public Map<String, String> createArea(HttpServletRequest r, @RequestBody AreaForm f) {
    var a = require(r, "MANAGER", "ADMIN");
    String name = required(f.name(), 100, "请填写作业区名称");
    String habitat = text(f.habitat(), 200);
    double lat = coord(f.centerLat(), -90, 90);
    double lng = coord(f.centerLng(), -180, 180);
    String raw = required(f.boundary(), 1000, "请填写边界参数");

    JsonNode b;
    try {
      b = json.readTree(raw);
    } catch (Exception e) {
      throw bad("边界不是有效的 JSON");
    }
    if (b == null || !b.isObject()) throw bad("边界必须是 JSON 对象");
    String type = text(b.path("type").asText(""), 20);
    if (!Set.of("rect", "circle", "polygon").contains(type))
      throw bad("边界类型只能是 rect / circle / polygon");

    switch (type) {
      case "rect" -> {
        double lat1 = coord(b.path("lat1").asText(null), -90, 90);
        double lng1 = coord(b.path("lng1").asText(null), -180, 180);
        double lat2 = coord(b.path("lat2").asText(null), -90, 90);
        double lng2 = coord(b.path("lng2").asText(null), -180, 180);
        if (lat1 == lat2 || lng1 == lng2) throw bad("矩形的两个对角点不能重合");
      }
      case "circle" -> {
        double radius;
        try {
          radius = Double.parseDouble(b.path("radius").asText());
        } catch (NumberFormatException e) {
          throw bad("圆形边界需填写半径");
        }
        if (!(radius >= 10 && radius <= 5000)) throw bad("半径需在 10–5000 米");
      }
      case "polygon" -> {
        var vs = b.path("vertices");
        if (!vs.isArray() || vs.size() < 3) throw bad("多边形至少需要 3 个顶点");
        if (vs.size() > 64) throw bad("多边形顶点数不能超过 64");
        var ring = new ArrayList<double[]>();
        for (var v : vs) {
          double vLat = coord(v.path("lat").asText(null), -90, 90);
          double vLng = coord(v.path("lng").asText(null), -180, 180);
          ring.add(new double[] {vLat, vLng});
        }
        var first = vs.get(0);
        var last = vs.get(vs.size() - 1);
        boolean closed =
            Math.abs(first.path("lat").asDouble() - last.path("lat").asDouble()) <= 1e-9
                && Math.abs(first.path("lng").asDouble() - last.path("lng").asDouble()) <= 1e-9;
        if (!closed) throw bad("多边形首尾点必须闭合");
        // 首尾闭合后去掉重复的收尾点，用纯环做几何判定
        ring.remove(ring.size() - 1);
        if (ring.size() < 3) throw bad("多边形至少需要 3 个不同顶点");
        if (ringSelfIntersects(ring)) throw bad("多边形的边不能自相交，请按顺时针或逆时针顺序描绘");
        if (Math.abs(ringArea(ring)) < 1e-13) throw bad("多边形面积过小，请检查顶点顺序");
      }
      default -> throw bad("未知的边界类型");
    }

    String id = UUID.randomUUID().toString();
    db.update(
        "insert into work_area(id,name,org_code,manager_id,habitat,center_lat,center_lng,"
            + " boundary_json,state_code) values(?,?,?,?,?,?,?,?,'ACTIVE')",
        id,
        name,
        a.org(),
        a.id(),
        habitat,
        lat,
        lng,
        raw);
    return Map.of("id", id);
  }

  /**
   * 判定闭合环是否存在自相交（8 字形）。相邻边共享端点属正常，跳过；非相邻边相交即为自交。 把经纬度当作平面坐标处理：作业区尺度在公里级以内，墨卡托形变对自交判定无影响。
   */
  private static boolean ringSelfIntersects(List<double[]> ring) {
    int n = ring.size();
    for (int i = 0; i < n; i++) {
      double[] a1 = ring.get(i), a2 = ring.get((i + 1) % n);
      for (int j = i + 2; j < n; j++) {
        if (i == 0 && j == n - 1) continue; // 首边与末边相邻
        double[] b1 = ring.get(j), b2 = ring.get((j + 1) % n);
        if (segmentsCross(a1, a2, b1, b2)) return true;
      }
    }
    return false;
  }

  /** 两条线段是否真交叉（不含仅在端点相触的外包情形，端点接触按相交处理以从严）。 */
  private static boolean segmentsCross(double[] p1, double[] p2, double[] p3, double[] p4) {
    double d1 = cross(p3, p4, p1), d2 = cross(p3, p4, p2);
    double d3 = cross(p1, p2, p3), d4 = cross(p1, p2, p4);
    if (((d1 > 0 && d2 < 0) || (d1 < 0 && d2 > 0))
        && ((d3 > 0 && d4 < 0) || (d3 < 0 && d4 > 0))) return true;
    return (d1 == 0 && onSegment(p3, p4, p1))
        || (d2 == 0 && onSegment(p3, p4, p2))
        || (d3 == 0 && onSegment(p1, p2, p3))
        || (d4 == 0 && onSegment(p1, p2, p4));
  }

  /** 三点叉积：>0 逆时针，<0 顺时针，=0 共线。参数为 [lat, lng]。 */
  private static double cross(double[] o, double[] a, double[] b) {
    return (a[1] - o[1]) * (b[0] - o[0]) - (a[0] - o[0]) * (b[1] - o[1]);
  }

  /** 共线时判断点 p 是否落在线段 ab 的包围盒内。 */
  private static boolean onSegment(double[] a, double[] b, double[] p) {
    return Math.min(a[0], b[0]) <= p[0]
        && p[0] <= Math.max(a[0], b[0])
        && Math.min(a[1], b[1]) <= p[1]
        && p[1] <= Math.max(a[1], b[1]);
  }

  /** 鞋带公式算环面积（经纬度平面近似），用于挡掉面积趋近于 0 的退化多边形。 */
  private static double ringArea(List<double[]> ring) {
    double sum = 0;
    int n = ring.size();
    for (int i = 0; i < n; i++) {
      double[] cur = ring.get(i), nxt = ring.get((i + 1) % n);
      sum += cur[1] * nxt[0] - nxt[1] * cur[0];
    }
    return sum / 2;
  }

  /** 判断一个坐标是否落在作业区边界内，支持 rect / circle / polygon 三类。 */
  private boolean insideBoundary(JsonNode b, double cLat, double cLng, double lat, double lng) {
    if (b == null || !b.isObject()) return true; // 边界缺失时不拦截，避免历史数据无法发布
    String type = b.path("type").asText("");
    switch (type) {
      case "rect" -> {
        double lat1 = b.path("lat1").asDouble(), lat2 = b.path("lat2").asDouble();
        double lng1 = b.path("lng1").asDouble(), lng2 = b.path("lng2").asDouble();
        return lat >= Math.min(lat1, lat2)
            && lat <= Math.max(lat1, lat2)
            && lng >= Math.min(lng1, lng2)
            && lng <= Math.max(lng1, lng2);
      }
      case "circle" -> {
        double radius = b.path("radius").asDouble();
        return meters(cLat, cLng, lat, lng) <= radius;
      }
      case "polygon" -> {
        var vs = b.path("vertices");
        var ring = new ArrayList<double[]>();
        for (var v : vs) ring.add(new double[] {v.path("lat").asDouble(), v.path("lng").asDouble()});
        if (!ring.isEmpty()) {
          var first = ring.get(0);
          var last = ring.get(ring.size() - 1);
          if (Math.abs(first[0] - last[0]) <= 1e-9 && Math.abs(first[1] - last[1]) <= 1e-9)
            ring.remove(ring.size() - 1);
        }
        if (ring.size() < 3) return true;
        // 射线法：从被测点向右发水平射线，统计与各边的交点个数，奇数则在内部
        boolean inside = false;
        for (int i = 0, j = ring.size() - 1; i < ring.size(); j = i++) {
          double[] pi = ring.get(i), pj = ring.get(j);
          boolean straddles = (pi[0] > lat) != (pj[0] > lat);
          if (straddles) {
            double x = (pj[1] - pi[1]) * (lat - pi[0]) / (pj[0] - pi[0]) + pi[1];
            if (lng < x) inside = !inside;
          }
        }
        return inside;
      }
      default -> {
        return true; // 未知类型不拦截
      }
    }
  }

  private Map<String, Object> task(String id, Actor a, boolean lock) {
    var rows =
        db.queryForList(
            "select * from field_task where id=? and deleted=false" + (lock ? " for update" : ""),
            id);
    if (rows.isEmpty()) throw missing();
    var t = rows.get(0);
    if (!a.role().equals("ADMIN")
        && !(a.org().equals(t.get("org_code"))
            && (supervises(a) || a.id().equals(t.get("worker_id"))))) throw denied();
    return t;
  }

  private List<Map<String, Object>> points(String id) {
    return db.queryForList(
        """
select p.id,p.ord,p.label,p.lat,p.lng,p.radius,v.id as visit_id,v.source_type,v.result_code,v.distance_m,
 v.lat as actual_lat,v.lng as actual_lng,v.accuracy_m,v.note,v.check_note,
 formatdatetime(v.captured_at,'yyyy-MM-dd HH:mm') as captured
from field_point p left join field_visit v on v.point_id=p.id where p.task_id=? order by p.ord
""",
        id);
  }

  private void event(String id, Actor a, String action, String body) {
    db.update(
        "insert into field_event(task_id,actor_id,action_name,body) values(?,?,?,?)",
        id,
        a.id(),
        action,
        body);
  }

  private static double coord(Object v, double min, double max) {
    try {
      double n = Double.parseDouble(String.valueOf(v));
      if (Double.isFinite(n) && n >= min && n <= max) return n;
    } catch (NumberFormatException ignored) {
    }
    throw bad("请填写有效坐标或定位精度");
  }

  @GetMapping("/tasks")
  public List<?> list(HttpServletRequest r) {
    var a = member(r);
    String base =
        "select t.id,t.title,t.area_name,t.state_code,t.brief,(select count(*) from field_point p"
            + " where p.task_id=t.id) as points from field_task t ";
    if (a.role().equals("ADMIN"))
      return db.queryForList(base + "where t.deleted=false order by t.created_at desc");
    return supervises(a)
        ? db.queryForList(base + "where t.org_code=? and t.deleted=false order by t.created_at desc", a.org())
        : db.queryForList(
            base + "where t.org_code=? and t.worker_id=? and t.deleted=false order by t.created_at desc",
            a.org(),
            a.id());
  }

  @PostMapping("/tasks/batch-delete")
  @Transactional
  @Audited("批量归档任务")
  public Map<String, Object> deleteTasks(
      HttpServletRequest r, @RequestBody Map<String, Object> b) {
    var a = require(r, "MANAGER", "ADMIN");
    Object ids = b.get("ids");
    if (!(ids instanceof List<?> list) || list.isEmpty() || list.size() > 200)
      throw bad("请先勾选要归档的任务");
    var results = new ArrayList<Map<String, Object>>();
    int ok = 0;
    for (Object raw : list) {
      String id = text(raw, 50);
      var item = new LinkedHashMap<String, Object>();
      item.put("id", id);
      try {
        var t = task(id, a, true);
        if (!a.role().equals("ADMIN")
            && (!a.org().equals(t.get("org_code")) || !supervises(a))) throw denied();
        int n = db.update("update field_task set deleted=true where id=? and deleted=false", id);
        if (n != 1) throw conflict("任务不存在或已归档");
        event(id, a, "归档任务", "任务已归档，点位与采集证据保留在数据库中");
        item.put("ok", true);
        ok++;
      } catch (ResponseStatusException e) {
        item.put("ok", false);
        item.put("reason", e.getReason() == null ? "处理失败" : e.getReason());
      }
      results.add(item);
    }
    return Map.of("results", results, "okCount", ok, "failCount", results.size() - ok);
  }

  @GetMapping("/tasks/{id}")
  public Map<String, Object> detail(HttpServletRequest r, @PathVariable String id) {
    var a = member(r);
    var t = new LinkedHashMap<>(task(id, a, false));
    t.put("points", points(id));
    t.put("correction_required", needsCorrection(t));
    t.put(
        "history",
        db.queryForList(
            "select e.action_name,e.body,a.display_name as"
                + " actor_name,formatdatetime(e.created_at,'yyyy-MM-dd HH:mm') as created from"
                + " field_event e join account a on e.actor_id=a.id where e.task_id=? order by"
                + " e.id",
            id));
    return t;
  }

  public record PlanPoint(String name, Double lat, Double lng, Integer radius) {}

  public record Plan(
      String title, String area, String note, List<PlanPoint> points, String areaId) {}

  @PostMapping("/tasks")
  @Transactional
  @Audited("发布走查任务")
  public Map<String, String> create(HttpServletRequest r, @RequestBody Plan plan) {
    var a = require(r, "MANAGER", "ADMIN");
    String title = required(plan.title(), 120, "请填写任务名"),
        area = required(plan.area(), 100, "请填写作业地点");
    if (plan.points() == null || plan.points().isEmpty() || plan.points().size() > 12)
      throw bad("请设置 1–12 个计划点");
    // 可选关联作业区：给了 areaId 就必须是本单位在档的作业区，且每个计划点都要落在边界内
    String areaId = text(plan.areaId(), 50);
    if (areaId != null) {
      var rows =
          db.queryForList(
              "select * from work_area where id=? and deleted=false and state_code='ACTIVE'",
              areaId);
      if (rows.isEmpty()) throw missing();
      var wa = rows.get(0);
      if (!a.role().equals("ADMIN") && !a.org().equals(wa.get("org_code"))) throw denied();
      JsonNode boundary;
      try {
        boundary = json.readTree(String.valueOf(wa.get("boundary_json")));
      } catch (Exception e) {
        throw bad("作业区边界数据已损坏，请先修复作业区");
      }
      double cLat = ((Number) wa.get("center_lat")).doubleValue();
      double cLng = ((Number) wa.get("center_lng")).doubleValue();
      for (var p : plan.points()) {
        if (p == null || p.lat() == null || p.lng() == null) continue;
        if (!insideBoundary(boundary, cLat, cLng, p.lat(), p.lng()))
          throw bad("计划点「" + text(p.name(), 100) + "」不在所选作业区边界内");
      }
    }
    String id = UUID.randomUUID().toString();
    String worker =
        db.queryForObject(
            "select min(id) from account where role_code='RANGER' and org_code=?",
            String.class,
            a.org());
    if (worker == null) throw bad("本单位没有可分配的队员");
    db.update(
        "insert into field_task(id,title,area_name,org_code,manager_id,worker_id,brief,state_code,area_id)"
            + " values(?,?,?,?,?,?,?,'ASSIGNED',?)",
        id,
        title,
        area,
        a.org(),
        a.id(),
        worker,
        text(plan.note(), 400),
        areaId);
    int ord = 0;
    for (var p : plan.points()) {
      if (p == null) throw bad("计划点不能为空");
      int radius = p.radius() == null ? 80 : p.radius();
      if (radius < 30 || radius > 300) throw bad("到达半径为 30–300 米");
      db.update(
          "insert into field_point values(?,?,?,?,?,?,?)",
          UUID.randomUUID().toString(),
          id,
          ++ord,
          required(p.name(), 100, "请填写点位名称"),
          coord(p.lat(), -90, 90),
          coord(p.lng(), -180, 180),
          radius);
    }
    event(
        id,
        a,
        "发布任务",
        areaId == null
            ? "已锁定本次走查的点位与到达半径"
            : "已锁定本次走查的点位与到达半径，并关联作业区");
    return Map.of("id", id);
  }

  @PostMapping("/tasks/{id}/start")
  @Transactional
  @Audited("开始走查")
  public Map<String, Boolean> start(HttpServletRequest r, @PathVariable String id) {
    var a = require(r, "RANGER");
    var t = task(id, a, true);
    if (!"ASSIGNED".equals(t.get("state_code"))) throw conflict("任务已经开始或结束");
    db.update("update field_task set state_code='ACTIVE' where id=?", id);
    event(id, a, "接单并开始", "队员开始现场采集");
    return Map.of("ok", true);
  }

  static double meters(double lat1, double lng1, double lat2, double lng2) {
    double dl = Math.toRadians(lat2 - lat1), dn = Math.toRadians(lng2 - lng1);
    double h =
        Math.pow(Math.sin(dl / 2), 2)
            + Math.cos(Math.toRadians(lat1))
                * Math.cos(Math.toRadians(lat2))
                * Math.pow(Math.sin(dn / 2), 2);
    return 6371008.8 * 2 * Math.asin(Math.min(1, Math.sqrt(h)));
  }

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
    var a = require(r, "RANGER");
    var t = task(id, a, true);
    if (!Set.of("ACTIVE", "RETURNED").contains(t.get("state_code"))) throw conflict("请先接单开始走查");
    if (!Set.of("GPS", "MANUAL", "DEMO").contains(source)) throw bad("未知的位置来源");
    coord(lat, -90, 90);
    coord(lng, -180, 180);
    if ("GPS".equals(source) && (accuracy == null || accuracy <= 0 || !Double.isFinite(accuracy)))
      throw bad("设备定位须附有效精度");
    var pp = db.queryForList("select * from field_point where id=? and task_id=?", point, id);
    if (pp.isEmpty()) throw missing();
    var p = pp.get(0);
    String why = required(note, 500, "请填写观察说明，人工或教学补位须注明原因");
    var photo = photos.read(file, sample);
    double dist =
        meters(
            lat, lng, ((Number) p.get("lat")).doubleValue(), ((Number) p.get("lng")).doubleValue());
    int radius = ((Number) p.get("radius")).intValue();
    boolean good = source.equals("GPS") && sample == null && dist <= radius && accuracy <= radius;
    String outcome = good ? "VERIFIED" : "EXCEPTION";
    String visitId = UUID.randomUUID().toString();
    // Preserve each submitted version and evidence in the task history before replacing the current
    // visit.
    var prev = db.queryForList("select id from field_visit where point_id=?", point);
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
        a.id(),
        lat,
        lng,
        source.equals("GPS") ? accuracy : null,
        source,
        Math.round(dist * 10) / 10.0,
        outcome,
        why,
        photo.jpeg());
    event(id, a, "提交点位", p.get("label") + " · " + source + " · " + (good ? "定位通过" : "等待带队人核验"));
    return Map.of("result", outcome, "distance", dist);
  }

  @GetMapping("/tasks/{id}/points/{point}/photo")
  public ResponseEntity<byte[]> photo(
      HttpServletRequest r,
      @PathVariable String id,
      @PathVariable String point,
      @RequestParam(defaultValue = "") String visit) {
    task(id, member(r), false);
    var images =
        db.query(
            """
            select v.image_data from field_visit v join field_point p on p.id=v.point_id
            where p.task_id=? and p.id=? and (?='' or v.id=?)
            union all
            select v.image_data from visit_archive v join field_point p on p.id=v.point_id
            where p.task_id=? and p.id=? and v.id=?
            """,
            (rs, n) -> rs.getBytes(1),
            id,
            point,
            visit,
            visit,
            id,
            point,
            visit);
    if (images.isEmpty()) throw missing();
    return ResponseEntity.ok()
        .contentType(MediaType.IMAGE_JPEG)
        .cacheControl(CacheControl.noStore())
        .body(images.get(0));
  }

  @PostMapping("/tasks/{id}/points/{point}/approve")
  @Transactional
  @Audited("核验定位例外")
  public Map<String, Boolean> approve(
      HttpServletRequest r,
      @PathVariable String id,
      @PathVariable String point,
      @RequestBody Map<String, Object> body) {
    var a = require(r, "MANAGER", "ADMIN");
    var t = task(id, a, true);
    if (!Set.of("ACTIVE", "RETURNED").contains(t.get("state_code"))) throw conflict("当前阶段无法处理定位例外");
    String why = required(body.get("note"), 400, "请填写例外核验依据");
    String visit = text(body.get("visitId"), 50);
    // Older clients sent only the point ID. That identifies the evidence until the first
    // replacement.
    int n =
        db.update(
            """
            update field_visit v set result_code='APPROVED',check_note=?
            where v.point_id=? and v.result_code='EXCEPTION'
              and exists (select 1 from field_point p where p.id=v.point_id and p.task_id=?)
              and (v.id=? or (?='' and not exists
                   (select 1 from visit_archive h where h.point_id=v.point_id)))
            """,
            why,
            point,
            id,
            visit,
            visit);
    if (n != 1) throw conflict("点位材料已更新或已处理，请刷新后重新核对照片");
    event(id, a, "例外核验", why);
    return Map.of("ok", true);
  }

  @PostMapping("/tasks/{id}/submit")
  @Transactional
  @Audited("任务送验")
  public Map<String, Boolean> submit(HttpServletRequest r, @PathVariable String id) {
    var a = require(r, "RANGER");
    var t = task(id, a, true);
    if (!Set.of("ACTIVE", "RETURNED").contains(t.get("state_code"))) throw conflict("当前状态不能送验");
    if (needsCorrection(t)) throw conflict("请按本次退回意见补交点位材料，再提交验收");
    if (points(id).stream()
        .anyMatch(
            p -> !Set.of("VERIFIED", "APPROVED").contains(String.valueOf(p.get("result_code")))))
      throw conflict("每个必到点都要有照片，定位例外须先由带队人核验");
    db.update("update field_task set state_code='SUBMITTED' where id=?", id);
    event(id, a, "送交验收", "所有计划点材料已提交");
    return Map.of("ok", true);
  }

  private boolean needsCorrection(Map<String, Object> task) {
    if (!"RETURNED".equals(task.get("state_code"))) return false;
    var last =
        db.queryForList(
            """
            select action_name from field_event where task_id=? and action_name in ('退回补正','提交点位')
            order by id desc limit 1
            """,
            String.class,
            task.get("id"));
    return !last.equals(List.of("提交点位"));
  }

  @PostMapping("/tasks/{id}/review")
  @Transactional
  @Audited("任务验收")
  public Map<String, Boolean> review(
      HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> b) {
    var a = require(r, "MANAGER", "ADMIN");
    var t = task(id, a, true);
    if (!"SUBMITTED".equals(t.get("state_code"))) throw conflict("该任务尚未送验");
    String result = text(b.get("result"), 20);
    if (!Set.of("DONE", "RETURNED").contains(result)) throw bad("请选择验收结论");
    String note = required(b.get("note"), 400, "请填写验收意见");
    db.update("update field_task set state_code=? where id=?", result, id);
    event(id, a, result.equals("DONE") ? "验收通过" : "退回补正", note);
    return Map.of("ok", true);
  }

  private static String cell(Object v) {
    String s = v == null ? "" : v.toString();
    if (s.matches("^[=+@\\t\\r].*") || s.matches("^-[^0-9].*")) s = "'" + s;
    return "\"" + s.replace("\"", "\"\"") + "\"";
  }

  @GetMapping("/tasks/{id}/export")
  public ResponseEntity<byte[]> export(HttpServletRequest r, @PathVariable String id) {
    task(id, require(r, "MANAGER", "ADMIN"), false);
    var csv = new StringBuilder("\uFEFF计划点,计划纬度,计划经度,实测纬度,实测经度,坐标系,来源,精度米,距离米,核验结果,观察说明,核验意见\r\n");
    for (var p : points(id)) {
      var values = new ArrayList<String>();
      for (String key :
          new String[] {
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
          }) values.add(cell(key.equals("crs") ? "WGS84" : p.get(key)));
      csv.append(String.join(",", values)).append("\r\n");
    }
    return ResponseEntity.ok()
        .header("Content-Disposition", "attachment; filename=field-report.csv")
        .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
        .body(csv.toString().getBytes(StandardCharsets.UTF_8));
  }
}
