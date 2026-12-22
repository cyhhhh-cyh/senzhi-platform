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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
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
 * 任务状态机（任务书 7(5)）：
 *   DRAFT（草稿）→ ASSIGNED（待接收）→ PENDING_START（待开始）→ ACTIVE（进行中）
 *   → SUBMITTED（待验收）→ DONE（已完成）；旁路 RETURNED（需补正）/ REJECTED（已拒收）/ CANCELLED（已取消）。
 *   拒收须写原因并由带队人重新分派；退回须写具体意见；取消也必须写原因。
 *
 * 定位核验规则（任务书要求）：
 * 位置来源分 GPS（设备定位）/ MAP（地图选点）/ MANUAL（手工补位）/ DEMO（教学模拟）；
 * 只有 GPS 且“距计划点距离 ≤ 到达半径”且“定位精度 ≤ 到达半径”才算 VERIFIED，
 * 否则进 EXCEPTION 由带队人核验后置 APPROVED；手工补位、地图选点与教学坐标必须写明原因，
 * 不能把补位当实测定过。其他坐标系（GCJ02/BD09）在入库前统一换算为 WGS84，
 * 原始坐标另存 raw_lat/raw_lng，人工修正值与修正说明另记。
 */
@RestController
@RequestMapping("/api/field")
public class FieldApi {

  private final JdbcTemplate db;
  private final PhotoService photos;
  private final ObjectMapper json; // 解析边界 JSON
  private final ClipClassifier classifier; // 无人机影像自动识别（任务样本中心）
  private final ObservationService observations; // 观察/复核记录的统一入口（识图与专家复核模块）

  public FieldApi(
      JdbcTemplate db,
      PhotoService photos,
      ObjectMapper json,
      ClipClassifier classifier,
      ObservationService observations) {
    this.db = db;
    this.photos = photos;
    this.json = json;
    this.classifier = classifier;
    this.observations = observations;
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

  /**
   * 某任务的计划点列表，左连采集记录（没采的显示空）。
   *
   * 照片数口径：当前版本看 field_visit_photo，历史版本看 visit_photo_archive；
   * 没有子表照片的旧数据回退为 image_data 记 1 张。三者相加就是页面显示的「已传 N 张」，
   * 汇总口径与送验校验、统计导出保持同一份 SQL，避免「页面 2 张、校验说 1 张」。
   */
  private List<Map<String, Object>> points(String id) {
    String sql =
        "select p.id,p.ord,p.label,p.lat,p.lng,p.radius,p.must_visit,p.min_photos,p.note,"
            + " v.id as visit_id,v.source_type,v.crs,v.located_at,v.raw_lat,v.raw_lng,"
            + " v.result_code,v.distance_m, v.lat as actual_lat,v.lng as actual_lng,v.accuracy_m,"
            + " v.note,v.check_note,v.obs_date,v.obs_habitat,v.obs_quantity,v.obs_behavior,"
            + " v.obs_species,v.obs_pending,v.plan_version as visit_plan_version,"
            + " date_format(v.captured_at,'%Y-%m-%d %H:%i') as captured,"
            + " ((select count(*) from visit_photo_archive ph join visit_archive va on va.id=ph.visit_id"
            + "   join field_point pp on pp.id=va.point_id where pp.id=p.id and ph.mime like 'image/%')"
            + "  + (select count(*) from field_visit_photo ph where ph.visit_id=v.id"
            + "     and ph.mime like 'image/%')"
            + "  + (case when v.id is not null and not exists"
            + "     (select 1 from field_visit_photo ph where ph.visit_id=v.id and ph.mime like 'image/%') then 1 else 0 end)"
            + " ) as photo_count,"
            + " (select count(*) from field_visit_photo ph where ph.visit_id=v.id"
            + "   and ph.mime not like 'image/%') as audio_count"
            + " from field_point p left join field_visit v on v.point_id=p.id"
            + " where p.task_id=? order by p.ord";
    List<Map<String, Object>> rows = db.queryForList(sql, id);
    for (Map<String, Object> p : rows) {
      // 当前版本的照片列表：页面要逐张显示，重采/多照片都靠它
      List<Map<String, Object>> photos = new ArrayList<>();
      if (p.get("visit_id") != null) {
        photos =
            db.queryForList(
                "select id,ord,mime from field_visit_photo where visit_id=? order by ord",
                p.get("visit_id"));
        if (photos.isEmpty()) {
          Map<String, Object> legacy = new LinkedHashMap<>();
          legacy.put("id", "");
          legacy.put("ord", 1);
          legacy.put("mime", "image/jpeg");
          photos.add(legacy);
        }
      }
      p.put("photos", photos);
      // 历史版本（重采后归档）：页面可以展开看旧证据，但核验只能核验当前版本
      List<Map<String, Object>> history = new ArrayList<>();
      if (p.get("visit_id") != null) {
        history =
            db.queryForList(
                "select va.id,va.result_code,va.source_type,"
                    + " date_format(va.captured_at,'%Y-%m-%d %H:%i') as captured,"
                    + " (select count(*) from visit_photo_archive ph where ph.visit_id=va.id) as photos"
                    + " from visit_archive va join field_point pp on pp.id=va.point_id"
                    + " where pp.id=? order by va.archived_at desc",
                p.get("id"));
      }
      p.put("history", history);
    }
    return rows;
  }

  /**
   * 把计划样线 JSON 解析回 [{name, vertices:[{lat,lng}]}]。
   * 坏数据返回空数组，页面只是不画样线、不显示列表，不影响其它内容。
   */
  private List<Map<String, Object>> parseFlightLines(Object raw) {
    String text = text(raw, 2000);
    if (text.isBlank()) {
      return List.of();
    }
    try {
      JsonNode arr = json.readTree(text);
      if (arr == null || !arr.isArray()) {
        return List.of();
      }
      List<Map<String, Object>> out = new ArrayList<>();
      for (JsonNode line : arr) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("name", line.path("name").asText(""));
        List<Map<String, Object>> vs = new ArrayList<>();
        for (JsonNode v : line.path("vertices")) {
          Map<String, Object> p = new LinkedHashMap<>();
          p.put("lat", v.path("lat").asDouble());
          p.put("lng", v.path("lng").asDouble());
          vs.add(p);
        }
        item.put("vertices", vs);
        out.add(item);
      }
      return out;
    } catch (Exception e) {
      return List.of();
    }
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
   * 作业区列表（分页 + 搜索 + 状态筛选）。
   *
   * 任务书 7(3) 要求作业区字段齐全、支持名录/地图两种视图、查询、分页、复选批量删除，
   * 并能点击「任务数量」跳到该作业区的任务列表。因此这里一并返回：
   *   key_species 重点动植物、admin_region 行政区划、version 边界版本、state_code ACTIVE/INACTIVE、
   *   task_count 在用任务数（deleted=false）、sub_count 分区数、boundary_json 供地图视图绘制。
   * 单位隔离：管理员看全部单位；其他角色只看自己单位的。
   */
  @GetMapping("/areas")
  public Map<String, Object> areas(
      HttpServletRequest r,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "10") int size,
      @RequestParam(defaultValue = "") String keyword,
      @RequestParam(defaultValue = "") String state) {
    Accounts.Actor a = require(r, "MANAGER", "RANGER", "ADMIN");
    int pageSize = Math.min(50, Math.max(1, size));
    int pageNo = Math.max(1, page);
    StringBuilder where = new StringBuilder("where w.deleted=false");
    List<Object> args = new ArrayList<>();
    if (!a.getRole().equals("ADMIN")) {
      where.append(" and w.org_code=?");
      args.add(a.getOrg());
    }
    if (!keyword.isBlank()) {
      where.append(
          " and (w.name like ? or w.admin_region like ? or w.key_species like ?"
              + " or w.habitat like ?)");
      String like = "%" + keyword.strip() + "%";
      args.add(like);
      args.add(like);
      args.add(like);
      args.add(like);
    }
    if (Set.of("ACTIVE", "INACTIVE").contains(state)) {
      where.append(" and w.state_code=?");
      args.add(state);
    }
    Integer total =
        db.queryForObject(
            "select count(*) from work_area w " + where, Integer.class, args.toArray());
    int totalCount = total == null ? 0 : total;
    int pages = Math.max(1, (totalCount + pageSize - 1) / pageSize);
    int current = Math.min(pageNo, pages);
    List<Object> pageArgs = new ArrayList<>(args);
    pageArgs.add(pageSize);
    pageArgs.add((current - 1) * pageSize);
    // 这条 SQL 一次取齐页面要显示的列：
    //   manager_name ← left join account 拿建档人姓名（无建档人则回退显示账号名）
    //   sub_count    ← 相关子查询数「分区数」（deleted=false 的才算），页面显示「2 分区」
    //   task_count   ← 在用任务数；点击它带 ?areaId= 进任务列表
    //   created      ← date_format 直接格式化成页面要的样子（不把格式化推到 Java 层）
    List<Map<String, Object>> items =
        db.queryForList(
            "select w.id,w.name,w.org_code,w.habitat,w.key_species,w.admin_region,"
                + " w.center_lat,w.center_lng,w.boundary_json,w.state_code,w.manager_id,"
                + " w.version,coalesce(m.display_name,m.username) as manager_name,"
                + " (select count(*) from work_sub_area s where s.area_id=w.id"
                + "   and s.deleted=false) as sub_count,"
                + " (select count(*) from field_task t where t.area_id=w.id"
                + "   and t.deleted=false) as task_count,"
                + " date_format(w.created_at,'%Y-%m-%d %H:%i') as created"
                + " from work_area w left join account m on m.id=w.manager_id "
                + where
                + " order by w.created_at desc, w.id desc limit ? offset ?",
            pageArgs.toArray());
    // 区域地图数据（任务书 7(4)：区域地图查看分区边界、计划点位、任务进度与关联样本）：
    // 名录视图不需要这些明细，只有地图视图会用到，但同一接口一并补齐，保证「切换区域列表和地图同条件」。
    // 权限：带队人看本单位全部；队员只能看到分给自己的任务计划点与进度（样本按任务归属）。
    boolean ranger = a.getRole().equals("RANGER");
    for (Map<String, Object> area : items) {
      String aid = String.valueOf(area.get("id"));
      Object centerLat = area.get("center_lat");
      Object centerLng = area.get("center_lng");
      List<Map<String, Object>> subs =
          db.queryForList(
              "select s.id,s.code,s.name,s.state_code,s.version,s.boundary_json,s.manager_id,"
                  + " coalesce(m.display_name,m.username) as manager_name"
                  + " from work_sub_area s left join account m on m.id=s.manager_id"
                  + " where s.area_id=? and s.deleted=false order by s.code,s.name",
              aid);
      area.put("subs", subs);
      area.put("center_lat", centerLat);
      area.put("center_lng", centerLng);

      // 计划点位：只列未归档任务的计划点；队员仅显示自己的任务
      List<Object> pArgs = new ArrayList<>();
      pArgs.add(aid);
      String pSql =
          "select p.id,p.label,p.lat,p.lng,p.ord,p.task_id,t.title,t.state_code,t.worker_id"
              + " from field_point p join field_task t on t.id=p.task_id"
              + " where t.area_id=? and t.deleted=false";
      if (ranger) {
        pSql += " and t.worker_id=?";
        pArgs.add(a.getId());
      }
      pSql += " order by t.created_at desc, p.ord";
      area.put("points", db.queryForList(pSql, pArgs.toArray()));

      // 任务进度与关联样本：任务数、已完成、计划点/已采/已核验、照片数、待鉴定数
      List<Object> argsForRanger = new ArrayList<>();
      argsForRanger.add(aid);
      if (ranger) {
        argsForRanger.add(a.getId());
      }
      String cond = "t.area_id=? and t.deleted=false" + (ranger ? " and t.worker_id=?" : "");
      Map<String, Object> progress = new LinkedHashMap<>();
      progress.put("tasks", count("select count(*) from field_task t where " + cond, argsForRanger));
      progress.put(
          "done",
          count(
              "select count(*) from field_task t where " + cond + " and t.state_code='DONE'",
              argsForRanger));
      progress.put(
          "points_total",
          count(
              "select count(*) from field_point p join field_task t on t.id=p.task_id where "
                  + cond,
              argsForRanger));
      progress.put(
          "visited",
          count(
              "select count(*) from field_point p join field_task t on t.id=p.task_id"
                  + " join field_visit v on v.point_id=p.id where " + cond,
              argsForRanger));
      progress.put(
          "verified",
          count(
              "select count(*) from field_point p join field_task t on t.id=p.task_id"
                  + " join field_visit v on v.point_id=p.id where " + cond
                  + " and v.result_code in ('VERIFIED','APPROVED')",
              argsForRanger));
      progress.put(
          "samples",
          count(
              "select count(*) from field_visit v join field_point p on p.id=v.point_id"
                  + " join field_task t on t.id=p.task_id where " + cond,
              argsForRanger));
      progress.put(
          "photos",
          count(
              "select count(*) from field_visit_photo ph join field_visit v on v.id=ph.visit_id"
                  + " join field_point p on p.id=v.point_id join field_task t on t.id=p.task_id"
                  + " where " + cond + " and ph.mime like 'image/%'",
              argsForRanger));
      progress.put(
          "pending",
          count(
              "select count(*) from field_visit v join field_point p on p.id=v.point_id"
                  + " join field_task t on t.id=p.task_id where " + cond + " and v.obs_pending=true",
              argsForRanger));
      area.put("progress", progress);
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("items", items);
    out.put("areas", items);
    out.put("total", totalCount);
    out.put("page", current);
    out.put("size", pageSize);
    out.put("pages", pages);
    out.put("keyword", keyword);
    out.put("state", state);
    return out;
  }

  /** 统计计数小工具：把 SQL 的 count(*) 结果转成 int，空值按 0。 */
  private int count(String sql, List<Object> args) {
    Integer n = db.queryForObject(sql, Integer.class, args.toArray());
    return n == null ? 0 : n;
  }

  /** 新建/编辑作业区请求体（编辑时忽略单位与创建人，不允许改归属）。 */
  public static class AreaForm {
    private String id;
    private String name;
    private String habitat;
    private String keySpecies;
    private String adminRegion;
    private Double centerLat;
    private Double centerLng;
    private String boundary;
    /** 负责人（任务书 7(3)）：必须是本单位有效账号；留空时新建取当前操作者、编辑保留原值。 */
    private String managerId;

    public String getId() {
      return id;
    }

    public String getName() {
      return name;
    }

    public String getHabitat() {
      return habitat;
    }

    public String getKeySpecies() {
      return keySpecies;
    }

    public String getAdminRegion() {
      return adminRegion;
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

    public String getManagerId() {
      return managerId;
    }
  }

  /**
   * 作业区边界的结构校验：三种形状的几何规则统一在这里做，新建与编辑共用。
   * 返回校验通过的边界 JSON 文本，保证入库前已经规范化过。
   */
  private String validateAreaBoundary(String raw) {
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
    } else {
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
      if (vs.size() < 4
          || Math.abs(lats[0] - lats[vs.size() - 1]) > 1e-9
          || Math.abs(lngs[0] - lngs[vs.size() - 1]) > 1e-9) {
        throw bad("多边形首尾点必须闭合（至少 4 个顶点，最后一点重复第一点）");
      }
      // 面积阈值 1000 平方米（约 32 米见方）：挡住误点的几平方米，又不误伤正常样地。
      if (polygonArea(lats, lngs) < 1000) {
        throw bad("多边形面积太小（不足 1000 平方米），请扩大边界");
      }
      if (polygonSelfIntersect(lats, lngs)) {
        throw bad("多边形边界存在自交，请调整顶点");
      }
    }
    return raw;
  }

  /**
   * 任务多边形校验（任务书 7(4)：可在所选范围内进一步绘制任务多边形）：
   * 必须是闭合、无自交、面积 ≥ 1000 ㎡ 的多边形；每个顶点都要落在
   * 所选作业区（及所选分区）边界内，防止画到执行范围之外。
   */
  private String validateTaskBoundary(
      String raw, Map<String, Object> wa, Map<String, Object> sub,
      double centerLat, double centerLng) {
    JsonNode b;
    try {
      b = json.readTree(raw);
    } catch (Exception e) {
      throw bad("任务多边形不是有效的 JSON");
    }
    if (b == null || !b.isObject() || !"polygon".equals(b.path("type").asText(""))) {
      throw bad("任务边界只支持多边形（type=polygon）");
    }
    String v = validateAreaBoundary(raw);
    for (double[] c : boundaryVertices(b)) {
      if (!insideBoundary(json, (String) wa.get("boundary_json"), centerLat, centerLng, c[0], c[1])) {
        throw bad("任务多边形超出作业区边界");
      }
      if (sub != null
          && !insideBoundary(
              json, (String) sub.get("boundary_json"), centerLat, centerLng, c[0], c[1])) {
        throw bad("任务多边形超出分区边界");
      }
    }
    return v;
  }

  /**
   * 普查多边形（任务书 7(7)）校验：必须是合法多边形（闭合、无自交、面积≥1000㎡），
   * 且每个顶点都落在所选执行范围（作业区或分区）以及任务多边形（若有）之内，
   * 避免「普查区域越出任务执行范围」。
   */
  private String validateCensusBoundary(
      String raw, Map<String, Object> wa, Map<String, Object> sub,
      double centerLat, double centerLng, String taskBoundary) {
    JsonNode b;
    try {
      b = json.readTree(raw);
    } catch (Exception e) {
      throw bad("普查区域不是有效的 JSON");
    }
    if (b == null || !b.isObject() || !"polygon".equals(b.path("type").asText(""))) {
      throw bad("普查区域只支持多边形（type=polygon）");
    }
    String v = validateAreaBoundary(raw);
    for (double[] c : boundaryVertices(b)) {
      if (!insideBoundary(json, (String) wa.get("boundary_json"), centerLat, centerLng, c[0], c[1])) {
        throw bad("普查区域超出作业区边界");
      }
      if (sub != null
          && !insideBoundary(
              json, (String) sub.get("boundary_json"), centerLat, centerLng, c[0], c[1])) {
        throw bad("普查区域超出分区边界");
      }
      if (taskBoundary != null
          && !taskBoundary.isBlank()
          && !insideBoundary(json, taskBoundary, centerLat, centerLng, c[0], c[1])) {
        throw bad("普查区域超出任务边界多边形");
      }
    }
    return v;
  }

  /**
   * 计划样线（任务书 7(7)）校验并规范化 JSON：
   *   1) 必须有至少 1 条样线，每条有名称、至少 2 个顶点；
   *   2) 每个顶点经纬度合法，且落在所选作业区/分区和任务多边形内；
   *   3) 起止点不能重合（零长度样线没有意义）。
   * 返回规范化后的 JSON 文本（[{name, vertices:[{lat,lng}]}]）。
   */
  private String validateFlightLines(
      List<FlightLine> lines, Map<String, Object> wa, Map<String, Object> sub,
      double centerLat, double centerLng, String taskBoundary) {
    if (lines == null || lines.isEmpty()) {
      throw bad("无人机任务至少需要 1 条计划样线");
    }
    if (lines.size() > 20) {
      throw bad("计划样线最多 20 条");
    }
    List<Map<String, Object>> out = new ArrayList<>();
    Set<String> names = new LinkedHashSet<>();
    int idx = 0;
    for (FlightLine line : lines) {
      idx++;
      if (line == null) {
        throw bad("样线不能为空");
      }
      String name = text(line.getName(), 30);
      if (name.isBlank()) {
        name = "L" + idx;
      }
      if (!names.add(name)) {
        throw bad("样线名称「" + name + "」重复，请为每条样线取不同名称");
      }
      if (line.getVertices() == null || line.getVertices().size() < 2) {
        throw bad("样线「" + name + "」至少需要 2 个坐标点");
      }
      if (line.getVertices().size() > 50) {
        throw bad("样线「" + name + "」最多 50 个坐标点");
      }
      List<Map<String, Object>> vs = new ArrayList<>();
      double firstLat = 0;
      double firstLng = 0;
      int i = 0;
      for (Vertex v : line.getVertices()) {
        i++;
        if (v == null) {
          throw bad("样线「" + name + "」第 " + i + " 个坐标点为空");
        }
        double lat = coord(v.getLat(), -90, 90);
        double lng = coord(v.getLng(), -180, 180);
        if (i == 1) {
          firstLat = lat;
          firstLng = lng;
        }
        if (i > 1 && Math.abs(lat - firstLat) < 1e-9 && Math.abs(lng - firstLng) < 1e-9) {
          throw bad("样线「" + name + "」的起点与终点重合，请调整坐标");
        }
        if (!insideBoundary(json, (String) wa.get("boundary_json"), centerLat, centerLng, lat, lng)) {
          throw bad("样线「" + name + "」的坐标超出作业区边界");
        }
        if (sub != null
            && !insideBoundary(json, (String) sub.get("boundary_json"), centerLat, centerLng, lat, lng)) {
          throw bad("样线「" + name + "」的坐标超出分区边界");
        }
        if (taskBoundary != null
            && !taskBoundary.isBlank()
            && !insideBoundary(json, taskBoundary, centerLat, centerLng, lat, lng)) {
          throw bad("样线「" + name + "」的坐标超出任务边界多边形");
        }
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("lat", lat);
        p.put("lng", lng);
        vs.add(p);
      }
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("name", name);
      item.put("vertices", vs);
      out.add(item);
    }
    try {
      String text = json.writeValueAsString(out);
      if (text.length() > 2000) {
        throw bad("计划样线坐标过多（保存后超过 2000 字符），请减少顶点数量");
      }
      return text;
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
  }

  /**
   * 新建作业区。
   * 字段来自任务书 7(3)：名称、负责人、生境、重点动植物、行政区划、中心经纬度、边界、状态、版本。
   * 版本初始为 1；之后编辑边界/信息时版本 +1，任务发布时把当时的 area_version 快照进任务。
   */
  @PostMapping("/areas")
  @Transactional
  @Audited("新建作业区")
  public Map<String, String> createArea(HttpServletRequest r, @RequestBody AreaForm f) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    String name = required(f.getName(), 100, "请填写作业区名称");
    String habitat = text(f.getHabitat(), 200);
    String keySpecies = text(f.getKeySpecies(), 200);
    String adminRegion = text(f.getAdminRegion(), 100);
    double lat = coord(f.getCenterLat(), -90, 90);
    double lng = coord(f.getCenterLng(), -180, 180);
    String raw = validateAreaBoundary(required(f.getBoundary(), 1000, "请填写边界参数"));
    // 新建时默认当前操作者，也可在下拉里指定同单位有效账号。
    String managerId = text(f.getManagerId(), 50);
    if (managerId.isBlank()) {
      managerId = a.getId();
    } else if (!sameOrgAccount(managerId, a.getOrg())) {
      throw bad("作业区负责人不属于本单位或已停用");
    }
    String id = UUID.randomUUID().toString();
    db.update(
        "insert into work_area(id,name,org_code,manager_id,habitat,key_species,admin_region,"
            + " center_lat,center_lng,boundary_json,state_code,version)"
            + " values(?,?,?,?,?,?,?,?,?,?,'ACTIVE',1)",
        id,
        name,
        a.getOrg(),
        managerId,
        habitat,
        keySpecies,
        adminRegion,
        lat,
        lng,
        raw);
    return Map.of("id", id);
  }

  /**
   * 编辑作业区：名称、生境、重点动植物、行政区划、中心点、边界可改；版本 +1。
   * 已发布任务里的边界快照不受影响（任务发布时已锁定 boundary_snapshot），
   * 这正是任务书「计划版本/边界快照」的意义：改区不悄悄改掉已发布的计划。
   */
  @PostMapping("/areas/{id}/update")
  @Transactional
  @Audited("编辑作业区")
  public Map<String, Object> updateArea(
      HttpServletRequest r, @PathVariable String id, @RequestBody AreaForm f) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    List<Map<String, Object>> rows =
        db.queryForList("select * from work_area where id=? and deleted=false", id);
    if (rows.isEmpty()) {
      throw missing();
    }
    Map<String, Object> wa = rows.get(0);
    if (!a.getRole().equals("ADMIN") && !a.getOrg().equals(wa.get("org_code"))) {
      throw denied();
    }
    String name = required(f.getName(), 100, "请填写作业区名称");
    String raw = validateAreaBoundary(required(f.getBoundary(), 1000, "请填写边界参数"));
    double centerLat = coord(f.getCenterLat(), -90, 90);
    double centerLng = coord(f.getCenterLng(), -180, 180);
    // 改边界前做反向校验（任务书 7(4)）：既有分区必须仍完整落在这个作业区边界内，
    // 否则改完作业区后原先合法的分区会变成越界分区，后续按分区校验就自相矛盾。
    List<Map<String, Object>> subs =
        db.queryForList(
            "select name,boundary_json from work_sub_area where area_id=? and deleted=false", id);
    for (Map<String, Object> sub : subs) {
      JsonNode sb;
      try {
        sb = json.readTree(String.valueOf(sub.get("boundary_json")));
      } catch (Exception e) {
        continue;
      }
      for (double[] c : boundaryVertices(sb)) {
        if (!insideBoundary(json, raw, centerLat, centerLng, c[0], c[1])) {
          throw bad(
              "修改后的作业区边界会使分区「"
                  + sub.get("name")
                  + "」越出作业区，请先调整分区或缩小边界");
        }
      }
    }
    // 负责人（任务书 7(3)）：可改，必须是本单位有效账号；留空则保留原负责人。
    String managerId = text(f.getManagerId(), 50);
    if (managerId.isBlank()) {
      managerId = String.valueOf(wa.get("manager_id"));
    } else if (!sameOrgAccount(managerId, String.valueOf(wa.get("org_code")))) {
      throw bad("作业区负责人不属于该作业区所属单位或已停用");
    }
    int version = ((Number) wa.get("version")).intValue() + 1;
    db.update(
        "update work_area set name=?,manager_id=?,habitat=?,key_species=?,admin_region=?,"
            + " center_lat=?,center_lng=?,boundary_json=?,version=? where id=?",
        name,
        managerId,
        text(f.getHabitat(), 200),
        text(f.getKeySpecies(), 200),
        text(f.getAdminRegion(), 100),
        centerLat,
        centerLng,
        raw,
        version,
        id);
    return Map.of("ok", true, "version", version);
  }

  /** 负责人账号校验：同单位、未禁用、未删除（作业区与分区共用）。 */
  private boolean sameOrgAccount(String accountId, String orgCode) {
    Integer n =
        db.queryForObject(
            "select count(*) from account where id=? and org_code=? and disabled=false"
                + " and deleted=false",
            Integer.class,
            accountId,
            orgCode);
    return n != null && n == 1;
  }

  /**
   * 停用 / 启用作业区（任务书 7(3) 状态字段）。
   * 停用只是不再允许新任务挂靠；已有任务、边界和证据都不受影响。
   */
  @PostMapping("/areas/{id}/state")
  @Transactional
  @Audited("变更作业区状态")
  public Map<String, Object> setAreaState(
      HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> b) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    List<Map<String, Object>> rows =
        db.queryForList("select * from work_area where id=? and deleted=false", id);
    if (rows.isEmpty()) {
      throw missing();
    }
    Map<String, Object> wa = rows.get(0);
    if (!a.getRole().equals("ADMIN") && !a.getOrg().equals(wa.get("org_code"))) {
      throw denied();
    }
    String state = text(b.get("state"), 20);
    if (!Set.of("ACTIVE", "INACTIVE").contains(state)) {
      throw bad("作业区状态只能是启用或停用");
    }
    db.update("update work_area set state_code=? where id=?", state, id);
    return Map.of("ok", true, "stateCode", state);
  }

  /** 作业区分区列表：按作业区筛选；只有本单位可见（管理员例外），且排除已归档分区。 */
  @GetMapping("/subareas")
  public List<Map<String, Object>> subAreas(
      HttpServletRequest r,
      @RequestParam(defaultValue = "") String areaId,
      @RequestParam(defaultValue = "") String areaName) {
    Accounts.Actor a = require(r, "MANAGER", "RANGER", "ADMIN");
    String aid = text(areaId, 50);
    StringBuilder sql =
        new StringBuilder(
            "select s.id,s.area_id,s.code,s.name,s.habitat,s.state_code,s.manager_id,"
                + " coalesce(m.display_name,m.username) as manager_name,s.version,"
                + " s.boundary_json,a.name as area_name,a.org_code"
                + " from work_sub_area s join work_area a on a.id=s.area_id"
                + " left join account m on m.id=s.manager_id"
                + " where s.deleted=false and a.deleted=false");
    List<Object> args = new ArrayList<>();
    if (!a.getRole().equals("ADMIN")) {
      sql.append(" and a.org_code=?");
      args.add(a.getOrg());
    }
    if (!aid.isBlank()) {
      sql.append(" and s.area_id=?");
      args.add(aid);
    }
    if (!areaName.isBlank()) {
      sql.append(" and a.name like ?");
      args.add("%" + areaName.strip() + "%");
    }
    sql.append(" order by a.name,s.code,s.name");
    return db.queryForList(sql.toString(), args.toArray());
  }

  /**
   * 新建分区（任务书 7(4)）：编号、名称、父作业区、边界、负责人、状态。
   *
   * 校验顺序：
   *   1) 父作业区必须存在、未归档且属本单位；
   *   2) 边界结构与作业区一样做完整几何校验（闭合、面积≥1000㎡、不自交）；
   *   3) 每个顶点都必须在父作业区边界内；
   *   4) 与同作业区下其他分区做「重叠确认」：重叠不禁止，但需要显式确认，避免画错。
   */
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
    if (!"ADMIN".equals(a.getRole()) && !a.getOrg().equals(wa.get("org_code"))) {
      throw denied();
    }
    String code = text(f.getCode(), 30);
    if (code.isBlank()) {
      throw bad("请填写分区编号");
    }
    String managerId = text(f.getManagerId(), 50);
    if (managerId.isBlank()) {
      managerId = String.valueOf(wa.get("manager_id"));
    }
    // 负责人必须是本单位的有效账号，否则下拉里伪造 id 也能写进来
    int okManager =
        db.queryForObject(
            "select count(*) from account where id=? and org_code=? and disabled=false"
                + " and deleted=false",
            Integer.class,
            managerId,
            wa.get("org_code"));
    if (okManager != 1) {
      throw bad("分区负责人不属于该作业区所属单位或已停用");
    }
    // 编号在同一父作业区内唯一（编号用于任务书里引用分区）
    int dup =
        db.queryForObject(
            "select count(*) from work_sub_area where area_id=? and code=? and deleted=false",
            Integer.class,
            areaId,
            code);
    if (dup > 0) {
      throw conflict("该作业区下已存在编号为 " + code + " 的分区");
    }
    String raw = validateAreaBoundary(required(f.getBoundary(), 1000, "请填写分区边界"));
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
    List<double[]> vertices = boundaryVertices(b);
    for (double[] c : vertices) {
      if (!insideBoundary(json, (String) wa.get("boundary_json"), centerLat, centerLng, c[0], c[1])) {
        throw bad("分区顶点超出父作业区边界");
      }
    }
    // 重叠确认：与已有分区做顶点包含/边相交的近似判断，提示重叠
    boolean overlaps = false;
    for (Map<String, Object> other :
        db.queryForList(
            "select * from work_sub_area where area_id=? and deleted=false", areaId)) {
      if (boundariesOverlap(json, raw, (String) other.get("boundary_json"),
          centerLat, centerLng)) {
        overlaps = true;
        break;
      }
    }
    boolean confirmOverlap = Accounts.truthy(f.getConfirmOverlap());
    if (overlaps && !confirmOverlap) {
      throw conflict("新分区与已有分区存在重叠，请勾选「确认重叠」后再保存");
    }
    String id = UUID.randomUUID().toString();
    db.update(
        "insert into work_sub_area(id,area_id,code,name,habitat,manager_id,boundary_json,"
            + " state_code,version) values(?,?,?,?,?,?,?,'ACTIVE',1)",
        id,
        areaId,
        code,
        name,
        text(f.getHabitat(), 200),
        managerId,
        raw);
    return Map.of("id", id);
  }

  /**
   * 编辑分区（任务书 7(4)）：编号、名称、生境、负责人、边界可改，版本 +1。
   * 边界变更只生成分区的新版本，不覆盖已发布任务的计划快照（field_task 的
   * boundary_snapshot / plan_version 保持发布时锁定值）。
   * 校验与新建同口径：编号同区唯一、负责人同单位有效、顶点在父作业区内、与同区其它分区重叠须确认。
   */
  @PostMapping("/subareas/{id}/update")
  @Transactional
  @Audited("编辑作业区分区")
  public Map<String, Object> updateSubArea(
      HttpServletRequest r, @PathVariable String id, @RequestBody AreaSubForm f) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    List<Map<String, Object>> rows =
        db.queryForList(
            "select s.*,a.org_code,a.center_lat as area_center_lat,"
                + " a.center_lng as area_center_lng,a.boundary_json as area_boundary"
                + " from work_sub_area s join work_area a on a.id=s.area_id"
                + " where s.id=? and s.deleted=false and a.deleted=false",
            id);
    if (rows.isEmpty()) {
      throw missing();
    }
    Map<String, Object> sa = rows.get(0);
    if (!"ADMIN".equals(a.getRole()) && !a.getOrg().equals(sa.get("org_code"))) {
      throw denied();
    }
    String name = required(f.getName(), 100, "请填写分区名称");
    String areaId = String.valueOf(sa.get("area_id"));
    String code = text(f.getCode(), 30);
    if (code.isBlank()) {
      throw bad("请填写分区编号");
    }
    String managerId = text(f.getManagerId(), 50);
    if (managerId.isBlank()) {
      managerId =
          sa.get("manager_id") == null ? "" : String.valueOf(sa.get("manager_id"));
    }
    int okManager =
        db.queryForObject(
            "select count(*) from account where id=? and org_code=? and disabled=false"
                + " and deleted=false",
            Integer.class,
            managerId,
            sa.get("org_code"));
    if (okManager != 1) {
      throw bad("分区负责人不属于该作业区所属单位或已停用");
    }
    int dup =
        db.queryForObject(
            "select count(*) from work_sub_area where area_id=? and code=?"
                + " and deleted=false and id<>?",
            Integer.class,
            areaId,
            code,
            id);
    if (dup > 0) {
      throw conflict("该作业区下已存在编号为 " + code + " 的分区");
    }
    String raw = validateAreaBoundary(required(f.getBoundary(), 1000, "请填写分区边界"));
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
    double centerLat = ((Number) sa.get("area_center_lat")).doubleValue();
    double centerLng = ((Number) sa.get("area_center_lng")).doubleValue();
    for (double[] c : boundaryVertices(b)) {
      if (!insideBoundary(
          json, (String) sa.get("area_boundary"), centerLat, centerLng, c[0], c[1])) {
        throw bad("分区顶点超出父作业区边界");
      }
    }
    boolean overlaps = false;
    for (Map<String, Object> other :
        db.queryForList(
            "select * from work_sub_area where area_id=? and deleted=false and id<>?",
            areaId,
            id)) {
      if (boundariesOverlap(
          json, raw, (String) other.get("boundary_json"), centerLat, centerLng)) {
        overlaps = true;
        break;
      }
    }
    if (overlaps && !Accounts.truthy(f.getConfirmOverlap())) {
      throw conflict("分区与已有分区存在重叠，请勾选「确认重叠」后再保存");
    }
    int version = ((Number) sa.get("version")).intValue() + 1;
    db.update(
        "update work_sub_area set code=?,name=?,habitat=?,manager_id=?,"
            + "boundary_json=?,version=? where id=?",
        code,
        name,
        text(f.getHabitat(), 200),
        managerId,
        raw,
        version,
        id);
    return Map.of("ok", true, "version", version);
  }

  /**
   * 停用 / 启用分区（任务书 7(4) 状态字段）：停用只是不能再作为执行范围，
   * 历史任务、版本与证据全部保留。
   */
  @PostMapping("/subareas/{id}/state")
  @Transactional
  @Audited("变更分区状态")
  public Map<String, Object> setSubAreaState(
      HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> body) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    List<Map<String, Object>> rows =
        db.queryForList(
            "select s.*,a.org_code from work_sub_area s join work_area a on a.id=s.area_id"
                + " where s.id=? and s.deleted=false and a.deleted=false",
            id);
    if (rows.isEmpty()) {
      throw missing();
    }
    Map<String, Object> sa = rows.get(0);
    if (!"ADMIN".equals(a.getRole()) && !a.getOrg().equals(sa.get("org_code"))) {
      throw denied();
    }
    String state = text(body.get("state"), 20);
    if (!Set.of("ACTIVE", "INACTIVE").contains(state)) {
      throw bad("分区状态只能是启用或停用");
    }
    db.update("update work_sub_area set state_code=? where id=?", state, id);
    return Map.of("ok", true, "state", state);
  }

  /** 把边界 JSON 转成顶点数组（矩形拆成 4 个角；多边形直接取 vertices）。 */
  private static List<double[]> boundaryVertices(JsonNode b) {
    List<double[]> out = new ArrayList<>();
    if ("rect".equals(b.path("type").asText(""))) {
      double lat1 = b.path("lat1").asDouble();
      double lng1 = b.path("lng1").asDouble();
      double lat2 = b.path("lat2").asDouble();
      double lng2 = b.path("lng2").asDouble();
      out.add(new double[] {lat1, lng1});
      out.add(new double[] {lat1, lng2});
      out.add(new double[] {lat2, lng2});
      out.add(new double[] {lat2, lng1});
    } else {
      for (JsonNode v : b.path("vertices")) {
        out.add(new double[] {v.path("lat").asDouble(), v.path("lng").asDouble()});
      }
    }
    return out;
  }

  /**
   * 粗略判断两个分区边界是否重叠：任一顶点落在对方内部，或边相交，即视为重叠。
   * 只用于「提醒用户确认」，不是严格的 GIS 求交，所以宁可多报不可漏报。
   * 圆的圆心不在 boundary_json 里，由调用方传作业区中心点（分区只支持矩形/多边形，这里为通用性保留）。
   */
  private boolean boundariesOverlap(
      ObjectMapper json2, String aJson, String bJson, double centerLat, double centerLng) {
    try {
      JsonNode a = json2.readTree(aJson);
      JsonNode b = json2.readTree(bJson);
      List<double[]> av = boundaryVertices(a);
      List<double[]> bv = boundaryVertices(b);
      // 任一顶点在对方边界内
      for (double[] p : av) {
        if (pointInAny(b, centerLat, centerLng, p[0], p[1])) {
          return true;
        }
      }
      for (double[] p : bv) {
        if (pointInAny(a, centerLat, centerLng, p[0], p[1])) {
          return true;
        }
      }
      // 边相交
      for (int i = 0; i < av.size(); i++) {
        double[] a1 = av.get(i);
        double[] a2 = av.get((i + 1) % av.size());
        for (int j = 0; j < bv.size(); j++) {
          double[] b1 = bv.get(j);
          double[] b2 = bv.get((j + 1) % bv.size());
          if (segmentsCross(a1[0], a1[1], a2[0], a2[1], b1[0], b1[1], b2[0], b2[1])) {
            return true;
          }
        }
      }
    } catch (Exception ignored) {
      // 解析不了视为无法判断，不拦保存
    }
    return false;
  }

  /**
   * 点是否落在某个边界 JSON 内（三种形状）。
   * 圆的圆心不在 boundary_json 里，由调用方传作业区中心点。
   */
  private static boolean pointInAny(
      JsonNode b, double centerLat, double centerLng, double lat, double lng) {
    String type = b.path("type").asText("");
    if ("rect".equals(type)) {
      double minLat = Math.min(b.path("lat1").asDouble(), b.path("lat2").asDouble());
      double maxLat = Math.max(b.path("lat1").asDouble(), b.path("lat2").asDouble());
      double minLng = Math.min(b.path("lng1").asDouble(), b.path("lng2").asDouble());
      double maxLng = Math.max(b.path("lng1").asDouble(), b.path("lng2").asDouble());
      return lat >= minLat && lat <= maxLat && lng >= minLng && lng <= maxLng;
    }
    if ("polygon".equals(type)) {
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
    if ("circle".equals(type)) {
      return meters(centerLat, centerLng, lat, lng) <= b.path("radius").asDouble();
    }
    return false;
  }

  /** 新建分区请求体。 */
  public static class AreaSubForm {
    private String name;
    private String areaId;
    private String code;
    private String habitat;
    private String managerId;
    private String boundary;
    private Boolean confirmOverlap;

    public String getName() {
      return name;
    }

    public String getAreaId() {
      return areaId;
    }

    public String getCode() {
      return code;
    }

    public String getHabitat() {
      return habitat;
    }

    public String getManagerId() {
      return managerId;
    }

    public String getBoundary() {
      return boundary;
    }

    public Boolean getConfirmOverlap() {
      return confirmOverlap;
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

  /** 本单位可作为负责人/分区负责人的有效账号（带队人与管理员）。 */
  @GetMapping("/managers")
  public List<Map<String, Object>> orgManagers(HttpServletRequest r) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    if (a.getRole().equals("ADMIN")) {
      return db.queryForList(
          "select id,display_name,org_code from account where role_code in ('MANAGER','ADMIN')"
              + " and disabled=false and deleted=false order by org_code,id");
    }
    return db.queryForList(
        "select id,display_name,org_code from account where role_code in ('MANAGER','ADMIN')"
            + " and org_code=? and disabled=false and deleted=false order by id",
        a.getOrg());
  }

  /** 本单位有效队员名单（发布任务时选择执行人；按单位隔离，过滤停用/删除账号）。 */
  @GetMapping("/rangers")
  public List<Map<String, Object>> orgRangers(HttpServletRequest r) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    if (a.getRole().equals("ADMIN")) {
      return db.queryForList(
          "select id,display_name,org_code from account where role_code='RANGER'"
              + " and disabled=false and deleted=false order by org_code,id");
    }
    return db.queryForList(
        "select id,display_name,org_code from account where role_code='RANGER' and org_code=?"
            + " and disabled=false and deleted=false order by id",
        a.getOrg());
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

  // ==================== 单位成员与管理者（任务书 7(1)） ====================
  // 单位是任务隔离的一层：管理员维护单位并给单位授权管理者，
  // 单位管理者维护本单位的成员关系（把账号加入本单位 / 移出到公共账号池）。
  // 成员关系只改 account.org_code：账号的历史任务、证据和项目关联不受影响。

  /**
   * 单位成员页数据。
   * 管理员：全部单位、全部账号（可按单位筛选）与可授权的带队人名单；
   * 带队人：只管理本单位成员 + 公共账号池（public），不能跨单位操作。
   */
  @GetMapping("/members")
  public Map<String, Object> members(
      HttpServletRequest r, @RequestParam(defaultValue = "") String orgCode) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    boolean admin = a.getRole().equals("ADMIN");
    String filterOrg = text(orgCode, 50);
    List<Map<String, Object>> units;
    if (admin) {
      units =
          db.queryForList(
              "select u.org_code,u.name,u.intro,u.manager_id,"
                  + " coalesce(m.display_name,m.username) as manager_name"
                  + " from unit u left join account m on m.id=u.manager_id"
                  + " where u.deleted=false order by u.org_code");
    } else {
      units =
          db.queryForList(
              "select u.org_code,u.name,u.intro,u.manager_id,"
                  + " coalesce(m.display_name,m.username) as manager_name"
                  + " from unit u left join account m on m.id=u.manager_id"
                  + " where u.deleted=false and u.org_code in (?, 'public')"
                  + " order by u.org_code",
              a.getOrg());
    }
    StringBuilder sql =
        new StringBuilder(
            "select a.id,a.username,a.display_name,a.role_code,a.org_code,a.disabled,"
                + " date_format(a.created_at,'%Y-%m-%d %H:%i') as created,"
                + " coalesce(u.name,a.org_code) as unit_name"
                + " from account a left join unit u on u.org_code=a.org_code"
                + " where a.deleted=false");
    List<Object> args = new ArrayList<>();
    if (admin) {
      if (!filterOrg.isBlank()) {
        sql.append(" and a.org_code=?");
        args.add(filterOrg);
      }
    } else {
      sql.append(" and a.org_code in (?, 'public')");
      args.add(a.getOrg());
    }
    sql.append(" order by case when a.org_code='public' then 1 else 0 end, a.org_code, a.id");
    List<Map<String, Object>> members = db.queryForList(sql.toString(), args.toArray());
    for (Map<String, Object> m : members) {
      String role = String.valueOf(m.get("role_code"));
      String org = String.valueOf(m.get("org_code"));
      boolean canMove;
      if (admin) {
        canMove = !"ADMIN".equals(role) && !a.getId().equals(m.get("id"));
      } else {
        canMove =
            !"ADMIN".equals(role)
                && !a.getId().equals(m.get("id"))
                && (a.getOrg().equals(org) || "public".equals(org));
      }
      m.put("can_move", canMove);
    }
    List<Map<String, Object>> managers =
        admin
            ? db.queryForList(
                "select id,display_name,org_code from account where role_code in ('MANAGER','ADMIN')"
                    + " and disabled=false and deleted=false order by org_code,id")
            : new ArrayList<>();
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("members", members);
    out.put("units", units);
    out.put("managers", managers);
    out.put("orgCode", filterOrg);
    out.put("isAdmin", admin);
    return out;
  }

  /**
   * 调整账号所属单位（任务书 7(1)：单位管理者管理本单位成员关系）。
   * 带队人只能在自己的单位与公共账号池之间调整，不能把别的单位成员直接拉进来；
   * 管理员可调整任意未删除单位的非管理员账号。管理员账号不参与单位调整。
   */
  @PostMapping("/members/{id}/org")
  @Transactional
  @Audited("调整单位成员")
  public Map<String, Object> moveMember(
      HttpServletRequest r, @PathVariable String id, @RequestParam String orgCode) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    String target = required(orgCode, 50, "请选择目标单位");
    List<Map<String, Object>> unitRows =
        db.queryForList("select org_code from unit where org_code=? and deleted=false", target);
    if (unitRows.isEmpty()) {
      throw bad("目标单位不存在或已停用");
    }
    List<Map<String, Object>> accRows =
        db.queryForList("select * from account where id=? and deleted=false", id);
    if (accRows.isEmpty()) {
      throw missing();
    }
    Map<String, Object> acc = accRows.get(0);
    if (a.getId().equals(id)) {
      throw bad("不能调整自己的单位");
    }
    if ("ADMIN".equals(acc.get("role_code"))) {
      throw bad("管理员账号不参与单位成员调整");
    }
    String from = String.valueOf(acc.get("org_code"));
    if (from.equals(target)) {
      throw bad("该成员已在所选单位");
    }
    if (!"ADMIN".equals(a.getRole())) {
      if (!target.equals(a.getOrg()) && !"public".equals(target)) {
        throw denied();
      }
      if (!from.equals(a.getOrg()) && !"public".equals(from)) {
        throw denied();
      }
    }
    db.update("update account set org_code=? where id=?", target, id);
    // 若该成员是某单位的授权管理者，调离后自动解除授权，避免出现跨单位管理者
    db.update("update unit set manager_id=null where manager_id=?", id);
    return Map.of("ok", true, "orgCode", target);
  }

  /**
   * 管理员给单位授权管理者（任务书 7(1)：管理员管理单位及管理者授权）。
   * managerId 为空表示取消授权；候选人必须是该单位未停用的带队人账号。
   */
  @PostMapping("/units/{code}/manager")
  @Transactional
  @Audited("授权单位管理者")
  public Map<String, Object> setUnitManager(
      HttpServletRequest r, @PathVariable String code,
      @RequestParam(defaultValue = "") String managerId) {
    require(r, "ADMIN");
    List<Map<String, Object>> unitRows =
        db.queryForList("select org_code from unit where org_code=? and deleted=false", code);
    if (unitRows.isEmpty()) {
      throw missing();
    }
    String mid = text(managerId, 50);
    if (mid.isBlank()) {
      db.update("update unit set manager_id=null where org_code=?", code);
      return Map.of("ok", true, "managerId", "");
    }
    int ok =
        db.queryForObject(
            "select count(*) from account where id=? and org_code=? and deleted=false"
                + " and disabled=false and role_code in ('MANAGER','ADMIN')",
            Integer.class,
            mid,
            code);
    if (ok != 1) {
      throw bad("单位管理者必须是该单位未停用的带队人或管理员账号");
    }
    db.update("update unit set manager_id=? where org_code=?", mid, code);
    return Map.of("ok", true, "managerId", mid);
  }

  // ==================== 任务列表与发布 ====================

  // 任务列表与详情见「模块三：任务分派」一节（list() / detail() 均已支持分页、搜索与筛选）。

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

  // ==================== 项目成员与关联作业区（任务书 7(1)） ====================
  // 任务书要求：单位管理者按调查项目组织作业任务 —— 把作业人员加入项目、
  // 同一项目关联多个作业区，并且「访问另一单位的项目详情时系统拒绝非授权操作」。
  // 归属判断只看两处：项目.org_code 与账号.org_code 必须一致（管理员例外），
  // 请求里传的 org_code 一律不信。

  /** 取项目并做单位隔离校验：管理员可看全部；其他角色必须与项目同单位，否则 403。 */
  private Map<String, Object> project(String id, Accounts.Actor a, boolean lock) {
    String sql =
        "select p.*,u.name as org_name,m.display_name as manager_name,"
            + " date_format(p.created_at,'%Y-%m-%d %H:%i') as created"
            + " from project p left join unit u on u.org_code=p.org_code"
            + " left join account m on m.id=p.manager_id where p.id=? and p.deleted=false";
    if (lock) {
      sql += " for update";
    }
    List<Map<String, Object>> rows = db.queryForList(sql, id);
    if (rows.isEmpty()) {
      throw missing();
    }
    Map<String, Object> p = rows.get(0);
    if (!a.getRole().equals("ADMIN") && !a.getOrg().equals(p.get("org_code"))) {
      throw denied();
    }
    return p;
  }

  /**
   * 项目详情：基本信息、项目成员、关联作业区、项目下任务。
   * 学生演示「访问另一单位项目详情被拒绝」时直接 GET 这个地址（带外单位项目 id）即可看到 403。
   */
  @GetMapping("/projects/{id}")
  public Map<String, Object> projectDetail(HttpServletRequest r, @PathVariable String id) {
    Accounts.Actor a = member(r);
    Map<String, Object> p = project(id, a, false);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("project", p);
    out.put("members", db.queryForList(
        "select ac.id,ac.username,ac.display_name,ac.role_code,ac.org_code,"
            + " date_format(pm.created_at,'%Y-%m-%d %H:%i') as joined"
            + " from project_member pm join account ac on ac.id=pm.account_id"
            + " where pm.project_id=? order by ac.role_code,ac.id", id));
    out.put("areas", db.queryForList(
        "select w.id,w.name,w.state_code,w.version,"
            + " (select count(*) from work_sub_area s where s.area_id=w.id and s.deleted=false) as sub_count,"
            + " (select count(*) from field_task t where t.area_id=w.id and t.deleted=false) as task_count,"
            + " date_format(pa.created_at,'%Y-%m-%d %H:%i') as linked"
            + " from project_area pa join work_area w on w.id=pa.area_id"
            + " where pa.project_id=? and w.deleted=false order by w.name", id));
    // 候选成员/候选作业区：只列同单位、有效、尚未加入的记录，供页面下拉框使用
    out.put("candidateMembers", db.queryForList(
        "select ac.id,ac.display_name,ac.role_code from account ac"
            + " where ac.org_code=? and ac.disabled=false and ac.deleted=false"
            + " and not exists (select 1 from project_member pm"
            + "   where pm.project_id=? and pm.account_id=ac.id) order by ac.role_code,ac.id",
        p.get("org_code"), id));
    out.put("candidateAreas", db.queryForList(
        "select w.id,w.name,w.state_code from work_area w where w.org_code=? and w.deleted=false"
            + " and not exists (select 1 from project_area pa"
            + "   where pa.project_id=? and pa.area_id=w.id) order by w.name",
        p.get("org_code"), id));
    out.put("tasks", db.queryForList(
        "select t.id,t.task_no,t.title,t.state_code,t.task_mode,"
            + " coalesce(w.display_name,'未分派') as worker_name,coalesce(w2.name,'') as area_name"
            + " from field_task t left join account w on w.id=t.worker_id"
            + " left join work_area w2 on w2.id=t.area_id"
            + " where t.project_id=? and t.deleted=false order by t.created_at desc", id));
    // 只有带队人/管理员能改成员与关联作业区；队员/其他角色只读
    out.put("canManage", supervises(a));
    return out;
  }

  /** 把本单位有效账号加入项目（重复加入幂等成功）。 */
  @PostMapping("/projects/{id}/members")
  @Transactional
  @Audited("项目加入成员")
  public Map<String, Object> addProjectMember(
      HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> b) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    Map<String, Object> p = project(id, a, true);
    String accountId = required(b.get("accountId"), 50, "请选择要加入项目的成员");
    List<Map<String, Object>> rows =
        db.queryForList("select id,org_code,disabled,deleted from account where id=?", accountId);
    if (rows.isEmpty()) {
      throw bad("成员不存在");
    }
    Map<String, Object> ac = rows.get(0);
    // 只能把与项目同单位的有效账号加入；停用/删除账号不能成为项目成员
    if (!String.valueOf(p.get("org_code")).equals(ac.get("org_code"))) {
      throw denied();
    }
    if (Accounts.truthy(ac.get("disabled")) || Accounts.truthy(ac.get("deleted"))) {
      throw bad("该账号已停用或已删除，不能加入项目");
    }
    db.update(
        "insert ignore into project_member(project_id,account_id) values(?,?)", id, accountId);
    return Map.of("ok", true);
  }

  /** 把项目成员移出项目（不影响其账号与已有任务）。 */
  @PostMapping("/projects/{id}/members/{accountId}/remove")
  @Transactional
  @Audited("项目移除成员")
  public Map<String, Object> removeProjectMember(
      HttpServletRequest r, @PathVariable String id, @PathVariable String accountId) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    project(id, a, true);
    db.update(
        "delete from project_member where project_id=? and account_id=?", id, accountId);
    return Map.of("ok", true);
  }

  /** 把本单位作业区关联到项目（同一项目可关联多个作业区；重复关联幂等）。 */
  @PostMapping("/projects/{id}/areas")
  @Transactional
  @Audited("项目关联作业区")
  public Map<String, Object> addProjectArea(
      HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> b) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    Map<String, Object> p = project(id, a, true);
    String areaId = required(b.get("areaId"), 50, "请选择要关联的作业区");
    List<Map<String, Object>> rows =
        db.queryForList(
            "select id,org_code,deleted,state_code from work_area where id=?", areaId);
    if (rows.isEmpty()) {
      throw bad("作业区不存在");
    }
    Map<String, Object> wa = rows.get(0);
    if (!String.valueOf(p.get("org_code")).equals(wa.get("org_code"))) {
      throw denied();
    }
    if (Accounts.truthy(wa.get("deleted"))) {
      throw bad("作业区已归档，不能关联到项目");
    }
    if ("INACTIVE".equals(wa.get("state_code"))) {
      throw bad("作业区已停用，请先启用后再关联");
    }
    db.update(
        "insert ignore into project_area(project_id,area_id) values(?,?)", id, areaId);
    return Map.of("ok", true);
  }

  /** 解除项目与作业区的关联（作业区本身不受影响）。 */
  @PostMapping("/projects/{id}/areas/{areaId}/remove")
  @Transactional
  @Audited("项目解除作业区")
  public Map<String, Object> removeProjectArea(
      HttpServletRequest r, @PathVariable String id, @PathVariable String areaId) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    project(id, a, true);
    db.update("delete from project_area where project_id=? and area_id=?", id, areaId);
    return Map.of("ok", true);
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

  /** 任务详情 = 任务信息 + 点位 + 是否需要补正 + 事件历史 + 无人机架次 + 验收记录。 */
  @GetMapping("/tasks/{id}")
  public Map<String, Object> detail(HttpServletRequest r, @PathVariable String id) {
    Accounts.Actor a = member(r);
    // detail 不能直接 select * 交给页面：发布人/执行人姓名、项目名、目标物种名、
    // 作业区与分区的当前边界都要 join 出来，页面才能显示「计划对照」和「边界图」。
    // 用 queryForList 而不是 queryForMap：任务不存在/已归档时列表为空，
    // 这里好抛 404；queryForMap 查不到会抛 500。
    List<Map<String, Object>> rows =
        db.queryForList(
            "select t.*,m.display_name as manager_name,w.display_name as worker_name,"
                + " pr.name as project_name,s.cn as target_cn,"
                + " wa.boundary_json as area_boundary,wa.center_lat as area_center_lat,"
                + " wa.center_lng as area_center_lng,"
                + " sa.name as sub_area_name,sa.boundary_json as sub_boundary,"
                + " sa.manager_id as sub_manager_id"
                + " from field_task t left join account m on m.id=t.manager_id"
                + " left join account w on w.id=t.worker_id"
                + " left join project pr on pr.id=t.project_id"
                + " left join species s on s.id=t.target_species"
                + " left join work_area wa on wa.id=t.area_id"
                + " left join work_sub_area sa on sa.id=t.sub_area_id"
                + " where t.id=? and t.deleted=false",
            id);
    if (rows.isEmpty()) {
      throw missing();
    }
    Map<String, Object> t = new LinkedHashMap<>(rows.get(0));
    // 权限校验与 task() 完全一致：管理员全通；其他人必须同单位，且带队人或被分派人可见。
    // 不能用同一套 SQL 先查再判，所以这里单独查一次 org_code/worker_id 做拒绝判断，
    // 拒绝时抛 403（不是 404），学生演示越权访问时能看到「无权访问」的错误页。
    boolean sameOrg = a.getOrg().equals(t.get("org_code"));
    boolean allowed =
        a.getRole().equals("ADMIN")
            || (sameOrg && (supervises(a) || a.getId().equals(t.get("worker_id"))));
    if (!allowed) {
      throw denied();
    }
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
    // 无人机巡查计划（任务书 7(7)）：把存库的样线 JSON 还原成数组，页面直接遍历显示。
    t.put("flight_lines", parseFlightLines(t.get("flight_lines_json")));
    t.put(
        "flights",
        db.queryForList(
            "select f.id,f.start_time,f.end_time,f.note,f.abnormal,f.plan_version,"
                + " f.image_data is not null as has_image,"
                + " a.display_name as pilot,"
                + " date_format(f.created_at,'%Y-%m-%d %H:%i') as created"
                + " from drone_flight f join account a on a.id=f.pilot_id"
                + " where f.task_id=? order by f.id",
            id));
    // 任务样本中心（任务书 7(7)/(8)）：无人机架次上传的原始影像保存为 observation，
    // 这里带出任务、架次、识别候选（只读展示，不改原图）与复核状态。
    List<Map<String, Object>> samples =
        db.queryForList(
            "select o.id,o.created_at,o.state_code,o.model_name,o.uncertain,o.count_est,"
                + " o.note,o.owner_id,o.flight_id,o.task_type,"
                + " o.original_data is not null as has_original,"
                + " date_format(o.created_at,'%Y-%m-%d %H:%i') as created,"
                + " f.start_time,f.end_time,f.abnormal,f.plan_version,"
                + " coalesce(f.start_time,'') as flight_time,"
                + " a.display_name as owner_name,"
                + " (select concat(s.cn,' / ',s.latin) from candidate c join species s on s.id=c.species_id"
                + "   where c.observation_id=o.id order by c.rank_no limit 1) as top_species,"
                + " (select c.similarity from candidate c where c.observation_id=o.id"
                + "   order by c.rank_no limit 1) as top_similarity"
                + " from observation o left join drone_flight f on f.id=o.flight_id"
                + " left join account a on a.id=o.owner_id"
                + " where o.task_id=? and o.deleted=false order by o.created_at desc, o.id",
            id);
    for (Map<String, Object> s : samples) {
      s.put(
          "candidates",
          db.queryForList(
              "select c.rank_no,c.similarity,c.species_id,s.cn,s.latin,s.kind"
                  + " from candidate c join species s on s.id=c.species_id"
                  + " where c.observation_id=? order by c.rank_no",
              s.get("id")));
      s.put("has_original", Accounts.truthy(s.get("has_original")));
      s.put("uncertain", Accounts.truthy(s.get("uncertain")));
    }
    t.put("samples", samples);
    t.put(
        "acceptances",
        db.queryForList(
            "select ac.id,ac.result,ac.note,a.display_name as reviewer_name,"
                + " date_format(ac.created_at,'%Y-%m-%d %H:%i') as created"
                + " from field_acceptance ac join account a on a.id=ac.reviewer_id"
                + " where ac.task_id=? order by ac.created_at desc, ac.id desc",
            id));
    t.put("has_snapshot", !text(t.get("boundary_snapshot"), 1000).isBlank());
    return t;
  }

  /**
   * 重新打开计划（任务书 7(5)）：仅未执行的任务可重开；
   * 重开后计划版本 +1、回到草稿，既有执行记录仍关联原 plan_version，不被新版本覆盖。
   */
  @PostMapping("/tasks/{id}/reopen")
  @Transactional
  @Audited("重开任务计划")
  public Map<String, Object> reopen(HttpServletRequest r, @PathVariable String id) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    Map<String, Object> t = task(id, a, true);
    if (!Set.of("ASSIGNED", "PENDING_START", "REJECTED").contains(t.get("state_code"))) {
      throw conflict("只有已发布但尚未执行的任务（待接收/待开始/已拒收）可以重开计划；草稿请直接编辑或发布");
    }
    Integer executed =
        db.queryForObject(
            "select count(*) from field_visit v join field_point p on p.id=v.point_id"
                + " where p.task_id=?",
            Integer.class,
            id);
    if (executed != null && executed > 0) {
      throw conflict("已有执行记录，重开计划会破坏证据，只能新建任务");
    }
    int next = ((Number) t.get("plan_version")).intValue() + 1;
    db.update(
        "update field_task set state_code='DRAFT',plan_version=? where id=?",
        next,
        id);
    event(id, a, "重开计划", "计划版本升至 v" + next + "，回到草稿待重新设计；执行人保留，可重新分派");
    return Map.of("ok", true, "planVersion", next);
  }

  /** 发布草稿：DRAFT → ASSIGNED（待接收）；必须显式指定执行人并重新快照边界。 */
  @PostMapping("/tasks/{id}/publish")
  @Transactional
  @Audited("发布任务计划")
  public Map<String, Object> publish(HttpServletRequest r, @PathVariable String id) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    Map<String, Object> t = task(id, a, true);
    if (!"DRAFT".equals(t.get("state_code"))) {
      throw conflict("只有草稿任务可以发布");
    }
    String worker = text(t.get("worker_id"), 50);
    // 重开时保留原执行人，发布前可再「重新分派」改人；执行人必须仍是本单位有效队员
    if (worker.isBlank()) {
      throw bad("请先指定执行人员后再发布");
    }
    requireRanger(worker, String.valueOf(t.get("org_code")));
    refreshSnapshot(id, t, a);
    db.update("update field_task set state_code='ASSIGNED' where id=?", id);
    event(id, a, "发布任务", "计划已发布并锁定，等待执行人接收");
    return Map.of("ok", true);
  }

  /** 校验执行人：必须是同单位、未禁用、未删除的 RANGER。 */
  private void requireRanger(String workerId, String org) {
    int n =
        db.queryForObject(
            "select count(*) from account where id=? and role_code='RANGER' and org_code=?"
                + " and disabled=false and deleted=false",
            Integer.class,
            workerId,
            org);
    if (n != 1) {
      throw bad("执行人员不属于本单位或已停用");
    }
  }

  /**
   * 把作业区当前边界与分区边界快照进任务：发布时锁定，之后作业区改边界不影响已发布计划。
   * 快照存执行的边界 JSON（有分区取分区边界，否则取整个作业区边界），area_version 记作业区版本。
   */
  private void refreshSnapshot(String taskId, Map<String, Object> t, Accounts.Actor a) {
    List<Map<String, Object>> areaRows =
        db.queryForList(
            "select * from work_area where id=? and deleted=false", t.get("area_id"));
    if (areaRows.isEmpty()) {
      throw bad("任务关联的作业区不存在或已停用");
    }
    Map<String, Object> wa = areaRows.get(0);
    String boundary = (String) wa.get("boundary_json");
    String scope = t.get("sub_area_id") == null ? "AREA" : "SUB";
    if (t.get("sub_area_id") != null) {
      List<Map<String, Object>> subRows =
          db.queryForList(
              "select * from work_sub_area where id=? and area_id=? and deleted=false",
              t.get("sub_area_id"),
              t.get("area_id"));
      if (subRows.isEmpty()) {
        throw bad("任务关联的执行分区已不存在");
      }
      boundary = (String) subRows.get(0).get("boundary_json");
    }
    int areaVersion = ((Number) wa.get("version")).intValue();
    db.update(
        "update field_task set boundary_snapshot=?,area_version=?,exec_scope=? where id=?",
        boundary,
        areaVersion,
        scope,
        taskId);
    t.put("boundary_snapshot", boundary);
    t.put("area_version", areaVersion);
    t.put("exec_scope", scope);
  }

  /**
   * 任务列表（分页 + 搜索 + 筛选）。
   * 返回结构：items 当前页、total 总条数、page 当前页、size 每页条数、pages 总页数；
   * 同时保留旧字段 tasks（当前页）兼容早期页面。所有筛选条件都拼 SQL 参数，不拼字符串。
   */
  @GetMapping("/tasks")
  public Map<String, Object> list(
      HttpServletRequest r,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "10") int size,
      @RequestParam(defaultValue = "") String keyword,
      @RequestParam(defaultValue = "") String state,
      @RequestParam(defaultValue = "") String mode,
      @RequestParam(defaultValue = "") String areaId) {
    Accounts.Actor a = member(r);
    int pageSize = Math.min(50, Math.max(1, size));
    int pageNo = Math.max(1, page);
    StringBuilder where = new StringBuilder("where t.deleted=false");
    List<Object> args = new ArrayList<>();
    if (!a.getRole().equals("ADMIN")) {
      where.append(" and t.org_code=?");
      args.add(a.getOrg());
      if (!supervises(a)) {
        where.append(" and t.worker_id=?");
        args.add(a.getId());
      }
    }
    if (!keyword.isBlank()) {
      where.append(" and (t.title like ? or t.task_no like ? or t.area_name like ?)");
      String like = "%" + keyword.strip() + "%";
      args.add(like);
      args.add(like);
      args.add(like);
    }
    if (Set.of("DRAFT", "ASSIGNED", "PENDING_START", "ACTIVE", "SUBMITTED", "DONE",
        "RETURNED", "REJECTED", "CANCELLED").contains(state)) {
      where.append(" and t.state_code=?");
      args.add(state);
    }
    if (Set.of("GROUND", "DRONE").contains(mode)) {
      where.append(" and t.task_mode=?");
      args.add(mode);
    }
    if (!areaId.isBlank()) {
      where.append(" and t.area_id=?");
      args.add(areaId);
    }
    Integer total =
        db.queryForObject(
            "select count(*) from field_task t " + where, Integer.class, args.toArray());
    int totalCount = total == null ? 0 : total;
    int pages = Math.max(1, (totalCount + pageSize - 1) / pageSize);
    int current = Math.min(pageNo, pages);
    List<Object> pageArgs = new ArrayList<>(args);
    pageArgs.add(pageSize);
    pageArgs.add((current - 1) * pageSize);
    List<Map<String, Object>> items =
        db.queryForList(
            "select t.id,t.title,t.task_no,t.area_name,t.state_code,t.brief,t.priority,"
                + " t.task_mode,t.start_date,t.end_date,t.area_id,t.plan_version,"
                + " m.display_name as manager_name,w.display_name as worker_name,"
                + " (select count(*) from field_point p where p.task_id=t.id) as points,"
                + " pr.name as project_name, s.cn as target_cn"
                + " from field_task t left join project pr on pr.id=t.project_id"
                + " left join species s on s.id=t.target_species"
                + " left join account m on m.id=t.manager_id"
                + " left join account w on w.id=t.worker_id "
                + where
                + " order by t.created_at desc, t.id desc limit ? offset ?",
            pageArgs.toArray());
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("items", items);
    out.put("tasks", items);
    out.put("total", totalCount);
    out.put("page", current);
    out.put("size", pageSize);
    out.put("pages", pages);
    out.put("keyword", keyword);
    out.put("state", state);
    out.put("mode", mode);
    out.put("areaId", areaId);
    return out;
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
    private String note;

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

    /** 现场说明（任务书 7(6)：点位设计含现场说明）。 */
    public String getNote() {
      return note;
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
    private String workerId;
    private String taskNo;
    private String surveyGoal;
    private String materialReq;
    private String taskBoundary;
    /** 无人机巡查计划（任务书 7(7)）：普查多边形、起降点、计划样线、影像要求、执行时间、样本要求。 */
    private String censusBoundary;
    private Double takeoffLat;
    private Double takeoffLng;
    private List<FlightLine> flightLines;
    private String imageReq;
    private String execTime;
    private String sampleReq;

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

    /** 指定执行人（任务书 7(5)：管理者指定执行人并发布）。 */
    public String getWorkerId() {
      return workerId;
    }

    /** 任务编号（留空则自动生成 T-日期-序号）。 */
    public String getTaskNo() {
      return taskNo;
    }

    /** 调查目标。 */
    public String getSurveyGoal() {
      return surveyGoal;
    }

    /** 材料要求。 */
    public String getMaterialReq() {
      return materialReq;
    }

    /** 任务多边形（任务书 7(4)：可在作业区/分区范围内进一步绘制任务多边形，留空表示不额外限制）。 */
    public String getTaskBoundary() {
      return taskBoundary;
    }

    /** 普查多边形（任务书 7(7)：无人机巡查必须设置，落在所选作业区/分区内）。 */
    public String getCensusBoundary() {
      return censusBoundary;
    }

    public Double getTakeoffLat() {
      return takeoffLat;
    }

    public Double getTakeoffLng() {
      return takeoffLng;
    }

    /** 计划样线（任务书 7(7)：每条至少 2 个顶点，顶点须落在所选执行范围内）。 */
    public List<FlightLine> getFlightLines() {
      return flightLines;
    }

    /** 影像要求（任务书 7(7)：无人机任务必填；地面任务为选填的采集要求补充）。 */
    public String getImageReq() {
      return imageReq;
    }

    /** 执行时间（任务书 7(7)：无人机任务必填，如 2026-12-12 09:00–11:00）。 */
    public String getExecTime() {
      return execTime;
    }

    /** 样本采集要求（任务书 7(6)：图像、音频及植物样本要求可按任务另行设置）。 */
    public String getSampleReq() {
      return sampleReq;
    }
  }

  /** 一条计划样线：名称 + 有序顶点。 */
  public static class FlightLine {
    private String name;
    private List<Vertex> vertices;

    public String getName() {
      return name;
    }

    public List<Vertex> getVertices() {
      return vertices;
    }
  }

  /** 单个经纬度点（样线顶点）。 */
  public static class Vertex {
    private Double lat;
    private Double lng;

    public Double getLat() {
      return lat;
    }

    public Double getLng() {
      return lng;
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
    boolean drone = "DRONE".equals(taskMode);
    // 任务书 7(5)：地面任务至少有 1 个走查点；无人机任务以普查区域、起降点与计划样线为核心，
    // 走查点可以不填（两项都允许 0–12 个；地面任务不能为 0）。
    int pointCount = plan.getPoints() == null ? 0 : plan.getPoints().size();
    if (drone) {
      if (pointCount > 12) {
        throw bad("计划点最多 12 个");
      }
    } else if (pointCount < 1 || pointCount > 12) {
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
    if ("INACTIVE".equals(wa.get("state_code"))) {
      throw bad("作业区已停用，不能在其上发布新任务");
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
      if ("INACTIVE".equals(sub.get("state_code"))) {
        throw bad("分区已停用，不能作为执行范围");
      }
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
    // 目标物种（可选）：空表示“待鉴定”；填了就必须是物种表里真实存在的 id，避免写死一个不存在的物种
    String targetSpecies = text(plan.getTargetSpecies(), 40);
    if (!targetSpecies.isBlank()) {
      int speciesOk =
          db.queryForObject(
              "select count(*) from species where id=?", Integer.class, targetSpecies);
      if (speciesOk != 1) {
        throw bad("目标物种不存在，请从物种名录中选择或留空（待鉴定）");
      }
    }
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
    // ---- 第 5 步：指定执行人（任务书 7(5)：管理者指定执行人并发布）----
    // 页面要求显式选择执行人；API 没传时退回「本单位第一个有效队员」兼容旧脚本，
    // 但一定过滤 disabled/deleted，并且必须与任务同单位（requireRanger 里校验）。
    String worker = text(plan.getWorkerId(), 50);
    if (worker.isBlank()) {
      List<String> candidates =
          db.queryForList(
              "select id from account where role_code='RANGER' and org_code=?"
                  + " and disabled=false and deleted=false order by id",
              String.class,
              a.getOrg());
      if (candidates.isEmpty()) {
        throw bad("本单位没有可分配的队员");
      }
      worker = candidates.get(0);
    }
    requireRanger(worker, String.valueOf(wa.get("org_code")));
    // 任务编号（任务书 7(5)）：未填自动生成 T-年月日-序号形式，便于任务书和报表检索
    String taskNo = text(plan.getTaskNo(), 40);
    if (taskNo.isBlank()) {
      taskNo = nextTaskNo();
    }
    // 调查目标、材料要求、执行范围
    String surveyGoal = text(plan.getSurveyGoal(), 300);
    String materialReq = text(plan.getMaterialReq(), 300);
    String execScope = subAreaId.isBlank() ? "AREA" : "SUB";
    // 边界快照：发布的一刻把作业区（或分区）边界 JSON 锁进任务，之后改区不影响本任务的判断。
    String snapshot = sub != null ? String.valueOf(sub.get("boundary_json")) : String.valueOf(wa.get("boundary_json"));
    int areaVersion = ((Number) wa.get("version")).intValue();
    // 任务多边形（任务书 7(4)）：在所选作业区/分区范围内进一步圈定任务边界；
    // 可选，留空表示整个所选范围。填了就必须是合法多边形且完全落在所选范围内，
    // 计划点也必须落在任务多边形内（越界任务边界由服务端拒绝）。
    String taskBoundary = text(plan.getTaskBoundary(), 1000);
    if (!taskBoundary.isBlank()) {
      taskBoundary =
          validateTaskBoundary(taskBoundary, wa, sub, areaCenterLat, areaCenterLng);
    }
    // 无人机巡查计划（任务书 7(7)）：普查多边形、起降点、计划样线、影像要求、执行时间。
    // 普查区域与样线不得越出任务执行范围（所选作业区/分区，以及任务多边形）；起降点须在授权作业区内。
    String censusBoundary = "";
    Double takeoffLat = null;
    Double takeoffLng = null;
    String flightLines = "";
    String imageReq = "";
    String execTime = "";
    if (drone) {
      String censusRaw = required(plan.getCensusBoundary(), 1000, "请设置普查区域多边形");
      censusBoundary =
          validateCensusBoundary(
              censusRaw, wa, sub, areaCenterLat, areaCenterLng, taskBoundary);
      if (plan.getTakeoffLat() == null || plan.getTakeoffLng() == null) {
        throw bad("请设置起降点坐标（纬度与经度）");
      }
      takeoffLat = coord(plan.getTakeoffLat(), -90, 90);
      takeoffLng = coord(plan.getTakeoffLng(), -180, 180);
      if (!insideBoundary(
          json, (String) wa.get("boundary_json"), areaCenterLat, areaCenterLng, takeoffLat, takeoffLng)) {
        throw bad("起降点超出授权作业区边界，请重新选取");
      }
      if (sub != null
          && !insideBoundary(
              json, (String) sub.get("boundary_json"), areaCenterLat, areaCenterLng, takeoffLat, takeoffLng)) {
        throw bad("起降点超出所选分区边界，请重新选取");
      }
      flightLines =
          validateFlightLines(
              plan.getFlightLines(), wa, sub, areaCenterLat, areaCenterLng, taskBoundary);
      imageReq = required(plan.getImageReq(), 300, "请填写影像要求");
      execTime = required(plan.getExecTime(), 200, "请填写执行时间");
    }
    // 样本采集要求（任务书 7(6)）：图像、音频及植物样本要求可按任务另行设置（两种任务均可填）
    String sampleReq = text(plan.getSampleReq(), 200);
    String id = UUID.randomUUID().toString();
    db.update(
        "insert into field_task(id,title,area_name,org_code,manager_id,worker_id,brief,state_code,"
            + " task_mode,area_id,sub_area_id,project_id,target_species,priority,start_date,end_date,"
            + " task_no,survey_goal,material_req,plan_version,area_version,exec_scope,boundary_snapshot,"
            + " task_boundary_json,survey_boundary_json,takeoff_lat,takeoff_lng,flight_lines_json,"
            + " image_req,exec_time,sample_req)"
            + " values(?,?,?,?,?,?,?,'ASSIGNED',?,?,?,?,?,?,?,?,?,?,?,1,?,?,?,?,?,?,?,?,?,?,?)",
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
        endDate.isBlank() ? null : java.sql.Date.valueOf(endDate),
        taskNo,
        surveyGoal,
        materialReq,
        areaVersion,
        execScope,
        snapshot,
        taskBoundary,
        censusBoundary,
        takeoffLat,
        takeoffLng,
        flightLines,
        imageReq,
        execTime,
        sampleReq);
    int ord = 0;
    for (PlanPoint p : plan.getPoints() == null ? List.<PlanPoint>of() : plan.getPoints()) {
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
      if (!taskBoundary.isBlank()
          && !insideBoundary(json, taskBoundary, areaCenterLat, areaCenterLng, lat, lng)) {
        throw bad("计划点「" + p.getName() + "」超出任务多边形边界");
      }
      db.update(
          "insert into field_point(id,task_id,ord,label,lat,lng,radius,must_visit,min_photos,note)"
              + " values(?,?,?,?,?,?,?,?,?,?)",
          UUID.randomUUID().toString(),
          id,
          ++ord,
          required(p.getName(), 100, "请填写点位名称"),
          lat,
          lng,
          radius,
          mustVisit,
          minPhotos,
          text(p.getNote(), 300));
    }
    event(
        id,
        a,
        "发布任务",
        drone
            ? "已锁定作业区边界、普查区域、起降点、计划样线与影像要求（计划 v1 · 区域 v" + areaVersion
                + " · " + (sub != null ? "分区 " + sub.get("name") : "整个作业区") + "）"
            : "已锁定作业区边界、点位与到达半径（计划 v1 · 区域 v" + areaVersion + " · "
                + (sub != null ? "分区 " + sub.get("name") : "整个作业区") + "）");
    return Map.of("id", id, "taskNo", taskNo);
  }

  /** 生成任务编号：T-yyyyMMdd-XXXX（取当天已有最大序号 +1，4 位循环足够演示）。 */
  private String nextTaskNo() {
    String day = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
    List<String> used =
        db.queryForList(
            "select task_no from field_task where task_no like ?", String.class, "T-" + day + "-%");
    int max = 0;
    for (String s : used) {
      try {
        max = Math.max(max, Integer.parseInt(s.substring(s.lastIndexOf('-') + 1)));
      } catch (Exception ignored) {
        // 非标准格式的历史编号跳过
      }
    }
    return String.format("T-%s-%04d", day, max + 1);
  }

  /**
   * 队员接收任务：ASSIGNED（待接收）→ PENDING_START（待开始）。
   * 任务书 7(5) 的流程是「待接收 → 待开始 → 进行中」：接收后先看边界、点位与照片要求，
   * 确认无误再点「开始执行」。所以接收和开始拆成两步，分别留下事件记录。
   */
  @PostMapping("/tasks/{id}/receive")
  @Transactional
  @Audited("接收任务")
  public Map<String, Boolean> receive(HttpServletRequest r, @PathVariable String id) {
    Accounts.Actor a = require(r, "RANGER");
    Map<String, Object> t = task(id, a, true);
    if (!"ASSIGNED".equals(t.get("state_code"))) {
      throw conflict("只有待接收的任务可以接收");
    }
    db.update("update field_task set state_code='PENDING_START' where id=?", id);
    event(id, a, "接收任务", "已接收任务，待查看计划后开始执行");
    return Map.of("ok", true);
  }

  /**
   * 队员开始执行：PENDING_START（待开始）→ ACTIVE（进行中）。
   * 为兼容早期一步到位的操作，也允许从 ASSIGNED 直接开始（等同接收+开始），
   * 但正常演示走「接收 → 开始」两步。
   */
  @PostMapping("/tasks/{id}/start")
  @Transactional
  @Audited("开始走查")
  public Map<String, Boolean> start(HttpServletRequest r, @PathVariable String id) {
    Accounts.Actor a = require(r, "RANGER");
    Map<String, Object> t = task(id, a, true);
    if (!Set.of("ASSIGNED", "PENDING_START").contains(t.get("state_code"))) {
      throw conflict("任务已经开始或结束");
    }
    db.update("update field_task set state_code='ACTIVE' where id=?", id);
    event(id, a, "开始执行", "已查看边界、点位与照片要求，开始现场采集");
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
   * 坐标系换算（任务书 7(2)：地图或设备返回其他坐标系时须标明并统一转换，不能直接混用）。
   * 系统内部与数据库统一存 WGS84；GCJ02（高德/腾讯）与 BD09（百度）在前端或导入时传入，
   * 进来先转成 WGS84 再存 lat/lng，原始坐标进 raw_lat/raw_lng，crs 记原始坐标系。
   * 转换采用业界通用的近似公式，误差约 1–2 米，课程演示足够；正式测绘应使用权威参数。
   */
  private static final double PI = Math.PI;
  private static final double AXIS = 6378245.0;
  private static final double EE = 0.00669342162296594323;
  private static final double X_PI = PI * 3000.0 / 180.0;

  private static double[] gcj02ToWgs84(double lat, double lng) {
    double[] d = gcj02Delta(lat, lng);
    return new double[] {lat - d[0], lng - d[1]};
  }

  private static double[] bd09ToGcj02(double lat, double lng) {
    double x = lng - 0.0065;
    double y = lat - 0.006;
    double z = Math.sqrt(x * x + y * y) - 0.00002 * Math.sin(y * X_PI);
    double theta = Math.atan2(y, x) - 0.000003 * Math.cos(x * X_PI);
    return new double[] {z * Math.sin(theta), z * Math.cos(theta)};
  }

  private static double[] gcj02Delta(double lat, double lng) {
    double dLat = transformLat(lng - 105.0, lat - 35.0);
    double dLng = transformLng(lng - 105.0, lat - 35.0);
    double radLat = lat / 180.0 * PI;
    double magic = Math.sin(radLat);
    magic = 1 - EE * magic * magic;
    double sqrtMagic = Math.sqrt(magic);
    dLat = (dLat * 180.0) / ((AXIS * (1 - EE)) / (magic * sqrtMagic) * PI);
    dLng = (dLng * 180.0) / (AXIS / sqrtMagic * Math.cos(radLat) * PI);
    return new double[] {dLat, dLng};
  }

  private static double transformLat(double x, double y) {
    double ret =
        -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x));
    ret += (20.0 * Math.sin(6.0 * x * PI) + 20.0 * Math.sin(2.0 * x * PI)) * 2.0 / 3.0;
    ret += (20.0 * Math.sin(y * PI) + 40.0 * Math.sin(y / 3.0 * PI)) * 2.0 / 3.0;
    ret += (160.0 * Math.sin(y / 12.0 * PI) + 320 * Math.sin(y * PI / 30.0)) * 2.0 / 3.0;
    return ret;
  }

  private static double transformLng(double x, double y) {
    double ret =
        300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x));
    ret += (20.0 * Math.sin(6.0 * x * PI) + 20.0 * Math.sin(2.0 * x * PI)) * 2.0 / 3.0;
    ret += (20.0 * Math.sin(x * PI) + 40.0 * Math.sin(x / 3.0 * PI)) * 2.0 / 3.0;
    ret += (150.0 * Math.sin(x / 12.0 * PI) + 300.0 * Math.sin(x / 30.0 * PI)) * 2.0 / 3.0;
    return ret;
  }

  /**
   * 把不同来源坐标统一成 WGS84。返回 {wgsLat, wgsLng}。
   * 传入的 crs 只接受 WGS84 / GCJ02 / BD09 三种，其他值直接报错，避免悄悄混用坐标系。
   */
  static double[] toWgs84(String crs, double lat, double lng) {
    String c = crs == null ? "WGS84" : crs.trim().toUpperCase();
    if ("WGS84".equals(c)) {
      return new double[] {lat, lng};
    }
    if ("GCJ02".equals(c) || "GCJ-02".equals(c)) {
      return gcj02ToWgs84(lat, lng);
    }
    if ("BD09".equals(c) || "BD-09".equals(c)) {
      double[] g = bd09ToGcj02(lat, lng);
      return gcj02ToWgs84(g[0], g[1]);
    }
    throw bad("坐标系只支持 WGS84 / GCJ02 / BD09");
  }

  /**
   * 提交点位采集（GPS 采集的入口）。
   *
   * 任务书把位置来源分四种：GPS（设备定位）/ MAP（地图选点）/ MANUAL（手工输入）/ DEMO（测试模拟）。
   * 只有 GPS 来源且距离、精度都在半径内，才算「定位通过」；否则进「定位例外」等带队人核验。
   * 地图选点、手工补位和教学坐标必须写明原因——不能把补位当成实测数据。
   *
   * 证据版本管理：队员重新采集（换照片/改观察记录）时，旧证据先归档进 visit_archive 与
   * visit_photo_archive，再替换当前版本，历史版本仍可通过详情页/核验查看。
   *
   * 观察记录（任务书 7(6)）：日期、生境、数量、行为、暂定物种、是否待鉴定随本次采集保存；
   * 物种不确定可勾「待鉴定」，不强迫填物种。一次采集可上传多张图片和一个音频。
   */
  @PostMapping("/tasks/{id}/points/{point}/visit")
  @Transactional
  @Audited("提交现场照片")
  public Map<String, Object> visit(
      HttpServletRequest r,
      @PathVariable String id,
      @PathVariable String point,
      @RequestParam String source,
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
      @RequestParam(required = false, defaultValue = "false") boolean obsPending) {
    Accounts.Actor a = require(r, "RANGER");
    Map<String, Object> t = task(id, a, true);
    if (!Set.of("ACTIVE", "RETURNED").contains(t.get("state_code"))) {
      throw conflict("请先接收任务并开始执行");
    }
    if (!Set.of("GPS", "MAP", "MANUAL", "DEMO").contains(source)) {
      throw bad("未知的位置来源");
    }
    // 经纬度：GPS 由设备定位上报，MAP/MANUAL/DEMO 由地图或手填；都允许为空时取计划点坐标（地图选点场景由前端传）
    double inputLat = lat == null ? 0 : coord(lat, -90, 90);
    double inputLng = lng == null ? 0 : coord(lng, -180, 180);
    if (lat == null || lng == null) {
      throw bad("请填写有效坐标或定位精度");
    }
    if ("GPS".equals(source) && (accuracy == null || accuracy <= 0 || !Double.isFinite(accuracy))) {
      throw bad("设备定位须附有效精度");
    }
    // 坐标系：先校验再换算，原始值进 raw_lat/raw_lng，WGS84 值进 lat/lng
    double[] wgs = toWgs84(crs, inputLat, inputLng);
    double finalLat = wgs[0];
    double finalLng = wgs[1];
    List<Map<String, Object>> pp = db.queryForList("select * from field_point where id=? and task_id=?", point, id);
    if (pp.isEmpty()) {
      throw missing();
    }
    Map<String, Object> p = pp.get(0);
    String why = text(note, 500);
    // 非 GPS 来源必须写原因：人工补位、地图选点、教学模拟都不是实测，必须说明
    String reason = text(fixReason, 300);
    if (!"GPS".equals(source) && reason.isBlank()) {
      throw bad("非 GPS 来源（地图选点/手工输入/测试模拟）须填写补位原因");
    }
    if (why.isBlank()) {
      why = reason.isBlank() ? "现场采集" : reason;
    }
    // 收集本次上传的图片：[0]=file 兼容旧页面，files=多张
    List<PhotoService.Photo> pics = new ArrayList<>();
    if (files != null) {
      for (MultipartFile f : files) {
        if (f != null && !f.isEmpty()) {
          pics.add(photos.read(f, sample));
        }
      }
    }
    if (file != null && !file.isEmpty()) {
      pics.add(photos.read(file, sample));
    }
    if (pics.isEmpty()) {
      throw bad("请至少上传 1 张现场照片");
    }
    if (pics.size() > 5) {
      throw bad("一次采集最多上传 5 张照片");
    }
    // 音频（任务书 7(6)：拍照、选图或上传音频）：可选，限 mp3/wav/m4a/ogg，10MB
    byte[] audioBytes = null;
    String audioMime = null;
    if (audio != null && !audio.isEmpty()) {
      if (audio.getSize() > 10 * 1024 * 1024L) {
        throw bad("音频超过 10 MB");
      }
      String fn = audio.getOriginalFilename() == null ? "" : audio.getOriginalFilename().toLowerCase();
      String mime = audio.getContentType() == null ? "" : audio.getContentType().toLowerCase();
      if (fn.endsWith(".mp3") || mime.contains("mpeg")) {
        audioMime = "audio/mpeg";
      } else if (fn.endsWith(".wav") || mime.contains("wav")) {
        audioMime = "audio/wav";
      } else if (fn.endsWith(".m4a") || fn.endsWith(".mp4") || mime.contains("mp4")) {
        audioMime = "audio/mp4";
      } else if (fn.endsWith(".ogg") || mime.contains("ogg")) {
        audioMime = "audio/ogg";
      } else {
        throw bad("音频仅支持 mp3 / wav / m4a / ogg");
      }
      try {
        audioBytes = audio.getBytes();
      } catch (java.io.IOException e) {
        throw bad("音频无法读取");
      }
    }
    // 观察记录：日期默认今天，生境、数量、行为、暂定物种、待鉴定。
    // 任务是「地面走查汇报」，老接口/回归脚本只传 source/lat/lng/accuracy/note 时也允许；
    // 只有用户实际填了生境/数量/行为/观察日期等记录字段时，才要求「暂定物种」或「待鉴定」二选一。
    boolean obsGiven =
        !obsDate.isBlank() || !obsHabitat.isBlank() || obsQuantity != null
            || !obsBehavior.isBlank();
    String od = text(obsDate, 20);
    if (od.isBlank()) {
      od = LocalDate.now().toString();
    } else if (!od.matches("\\d{4}-\\d{2}-\\d{2}")) {
      throw bad("观察日期格式应为 yyyy-MM-dd");
    }
    int oq = obsQuantity == null ? 0 : obsQuantity;
    if (oq < 0 || oq > 100000) {
      throw bad("观察数量需为 0–100000 的整数");
    }
    String oh = text(obsHabitat, 100);
    String ob = text(obsBehavior, 200);
    String os = text(obsSpecies, 100);
    if (obsPending) {
      os = "";
    } else if (os.isBlank() && obsGiven) {
      throw bad("请填写暂定物种，或勾选「待鉴定」");
    }
    // 观察日期不能早于 2000 年、晚于今天后一天（简单防误填）
    try {
      LocalDate ld = LocalDate.parse(od);
      if (ld.isBefore(LocalDate.of(2000, 1, 1)) || ld.isAfter(LocalDate.now().plusDays(1))) {
        throw bad("观察日期不合理，请检查");
      }
    } catch (java.time.format.DateTimeParseException e) {
      throw bad("观察日期格式应为 yyyy-MM-dd");
    }
    double planLat = ((Number) p.get("lat")).doubleValue();
    double planLng = ((Number) p.get("lng")).doubleValue();
    double dist = meters(finalLat, finalLng, planLat, planLng);
    int radius = ((Number) p.get("radius")).intValue();
    // ---- 核验规则：四个条件同时满足才算「定位通过」----
    // 条件 1：来源必须是 GPS（MAP/MANUAL/DEMO 一律不算自动通过）
    // 条件 2：没用样图替身（sample == null），防止拿内置图片冒充现场照片
    // 条件 3：实测距离 ≤ 到达半径
    // 条件 4：设备定位精度 ≤ 到达半径（距离对但精度差也不能算通过）
    // 只要有一条不满足，就进 EXCEPTION，交给带队人人工核验。
    boolean good =
        source.equals("GPS") && sample == null && accuracy != null && dist <= radius && accuracy <= radius;
    String outcome = good ? "VERIFIED" : "EXCEPTION";
    String visitId = UUID.randomUUID().toString();
    // 任务计划版本快照：执行时引用当前任务 plan_version / area_version
    int planVersion = ((Number) t.get("plan_version")).intValue();
    String located =
        text(locatedAt, 30).isBlank()
            ? LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
            : text(locatedAt, 30);

    // ---- 证据版本管理（任务书要求：不得覆盖历史证据）----
    // 先把旧记录与旧照片整体归档，再删掉当前记录，最后插入新记录。
    List<Map<String, Object>> prev = db.queryForList("select id from field_visit where point_id=?", point);
    if (!prev.isEmpty()) {
      // 用显式列名 INSERT，不能 select *：旧库升级时追加列会让两张表列顺序不一致。
      db.update(
          "insert into visit_archive(id,point_id,worker_id,lat,lng,accuracy_m,source_type,"
              + " distance_m,result_code,note,image_data,check_note,captured_at,crs,located_at,"
              + " raw_lat,raw_lng,fix_reason,obs_date,obs_habitat,obs_quantity,obs_behavior,"
              + " obs_species,obs_pending,plan_version,archived_at)"
              + " select v.id,v.point_id,v.worker_id,v.lat,v.lng,v.accuracy_m,v.source_type,"
              + " v.distance_m,v.result_code,v.note,v.image_data,v.check_note,v.captured_at,v.crs,"
              + " v.located_at,v.raw_lat,v.raw_lng,v.fix_reason,v.obs_date,v.obs_habitat,"
              + " v.obs_quantity,v.obs_behavior,v.obs_species,v.obs_pending,v.plan_version,"
              + " current_timestamp from field_visit v where v.point_id=?",
          point);
      // 归档旧照片：优先子表；没有子表行的旧数据把 image_data 当作一张归档
      db.update(
          "insert into visit_photo_archive(visit_id,ord,image_data,mime)"
              + " select ph.visit_id,ph.ord,ph.image_data,ph.mime from field_visit_photo ph"
              + " join field_visit v on v.id=ph.visit_id where v.point_id=?",
          point);
      db.update(
          "insert into visit_photo_archive(visit_id,ord,image_data,mime)"
              + " select v.id,1,v.image_data,'image/jpeg' from field_visit v"
              + " where v.point_id=? and not exists (select 1 from field_visit_photo ph"
              + " where ph.visit_id=v.id)",
          point);
      db.update(
          "delete from field_visit_photo where visit_id in (select id from field_visit where point_id=?)",
          point);
      db.update("delete from field_visit where point_id=?", point);
    }
    // image_data 保留首张以兼容旧接口/旧导出；其余在子表
    db.update(
        "insert into field_visit(id,point_id,worker_id,lat,lng,accuracy_m,source_type,distance_m,"
            + " result_code,note,image_data,crs,located_at,raw_lat,raw_lng,fix_reason,obs_date,"
            + " obs_habitat,obs_quantity,obs_behavior,obs_species,obs_pending,plan_version)"
            + " values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
        visitId,
        point,
        a.getId(),
        finalLat,
        finalLng,
        source.equals("GPS") ? accuracy : null,
        source,
        Math.round(dist * 10) / 10.0,
        outcome,
        why,
        pics.get(0).getJpeg(),
        crs == null || crs.isBlank() ? "WGS84" : crs.trim().toUpperCase(),
        located,
        inputLat,
        inputLng,
        reason,
        java.sql.Date.valueOf(od),
        oh,
        oq,
        ob,
        os,
        obsPending,
        planVersion);
    int ord = 0;
    for (PhotoService.Photo pic : pics) {
      db.update(
          "insert into field_visit_photo(id,visit_id,ord,image_data,mime) values(?,?,?,?,?)",
          UUID.randomUUID().toString(),
          visitId,
          ++ord,
          pic.getJpeg(),
          pic.getMime() == null ? "image/jpeg" : pic.getMime());
    }
    if (audioBytes != null) {
      db.update(
          "insert into field_visit_photo(id,visit_id,ord,image_data,mime) values(?,?,?,?,?)",
          UUID.randomUUID().toString(),
          visitId,
          ++ord,
          audioBytes,
          audioMime);
    }
    event(
        id,
        a,
        "提交点位",
        p.get("label") + " · " + source + " · " + (good ? "定位通过" : "等待带队人核验")
            + " · " + pics.size() + " 张照片" + (audioBytes != null ? " + 1 段音频" : ""));
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("result", outcome);
    out.put("distance", dist);
    // 刚提交的这次采集共有多少张图片：从子表按 visitId 重新数，不能再用提交前查到的 p
    // （p 是旧点位行，里面没有照片数；重采时它的数还是旧版本的，会算错）
    Integer photoCount =
        db.queryForObject(
            "select count(*) from field_visit_photo where visit_id=? and mime like 'image/%'",
            Integer.class,
            visitId);
    out.put("photo_count", photoCount == null ? pics.size() : photoCount);
    out.put("photos", pics);
    out.put("visitId", visitId);
    return out;
  }

  /** 点位照片（按 visit 与序号取当前/历史版本，照片与音频统一从子表读）。 */
  @GetMapping("/tasks/{id}/points/{point}/photo")
  public ResponseEntity<byte[]> photo(
      HttpServletRequest r,
      @PathVariable String id,
      @PathVariable String point,
      @RequestParam(defaultValue = "") String visit,
      @RequestParam(defaultValue = "1") int ord,
      @RequestParam(defaultValue = "") String archived) {
    task(id, member(r), false);
    byte[] data = null;
    String mime = "image/jpeg";
    if (!"1".equals(archived)) {
      // 当前版本：先查子表；没有子表行的旧数据回退 image_data
      List<Map<String, Object>> rows =
          db.queryForList(
              "select ph.image_data,ph.mime from field_visit_photo ph join field_visit v"
                  + " on v.id=ph.visit_id join field_point p on p.id=v.point_id"
                  + " where p.task_id=? and p.id=? and (?='' or v.id=?) and ph.ord=?",
              id,
              point,
              visit,
              visit,
              ord);
      if (!rows.isEmpty()) {
        data = (byte[]) rows.get(0).get("image_data");
        Object m = rows.get(0).get("mime");
        if (m != null && !String.valueOf(m).isBlank()) {
          mime = String.valueOf(m);
        }
      } else {
        List<byte[]> legacy =
            db.query(
                "select v.image_data from field_visit v join field_point p on p.id=v.point_id"
                    + " where p.task_id=? and p.id=? and (?='' or v.id=?) and v.image_data is not null",
                (rs, n) -> rs.getBytes(1),
                id,
                point,
                visit,
                visit);
        if (!legacy.isEmpty()) {
          data = legacy.get(0);
        }
      }
    } else {
      // 历史版本：查 visit_photo_archive；旧归档没有子表数据时回退 visit_archive.image_data
      List<Map<String, Object>> rows =
          db.queryForList(
              "select ph.image_data,ph.mime from visit_photo_archive ph"
                  + " join visit_archive va on va.id=ph.visit_id"
                  + " join field_point p on p.id=va.point_id"
                  + " where p.task_id=? and p.id=? and va.id=? and ph.ord=?",
              id,
              point,
              visit,
              ord);
      if (!rows.isEmpty()) {
        data = (byte[]) rows.get(0).get("image_data");
        Object m = rows.get(0).get("mime");
        if (m != null && !String.valueOf(m).isBlank()) {
          mime = String.valueOf(m);
        }
      } else {
        List<byte[]> legacy =
            db.query(
                "select v.image_data from visit_archive v join field_point p on p.id=v.point_id"
                    + " where p.task_id=? and p.id=? and v.id=? and v.image_data is not null",
                (rs, n) -> rs.getBytes(1),
                id,
                point,
                visit);
        if (!legacy.isEmpty()) {
          data = legacy.get(0);
        }
      }
    }
    if (data == null) {
      throw missing();
    }
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(mime))
        .cacheControl(CacheControl.noStore())
        .body(data);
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
    // 人工补位/越界/跳点等异常证据（任务书 7(6)）：核验通过时要把原因写进事件链，
    // 并保留原始坐标与修正值，后续导出与统计才能说明「这是人工放行的例外」。
    Map<String, Object> vrow =
        db.queryForMap(
            "select v.source_type,v.fix_reason,v.note,v.raw_lat,v.raw_lng,v.lat,v.lng"
                + " from field_visit v join field_point p on p.id=v.point_id"
                + " where v.point_id=? and p.task_id=?",
            point,
            id);
    event(
        id,
        a,
        "例外核验",
        why + "（来源 " + vrow.get("source_type") + "，补位原因："
            + (vrow.get("fix_reason") == null || String.valueOf(vrow.get("fix_reason")).isBlank()
                ? "无"
                : vrow.get("fix_reason"))
            + "）");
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
    // 无人机巡查（任务书 7(7)/(8)）：送验前须有架次、每架次有原始影像、填写现场总结，
    // 且架次须与当前计划版本一致（重开计划后旧架次不能当作新计划的执行结果）。
    if ("DRONE".equals(t.get("task_mode"))) {
      checkDroneComplete(id, t, false);
    }
    db.update("update field_task set state_code='SUBMITTED' where id=?", id);
    event(
        id,
        a,
        "送交验收",
        "DRONE".equals(t.get("task_mode"))
            ? "已提交架次、原始影像与现场总结，等待带队人核对计划版本与架次材料"
            : "必到点材料与照片数要求已满足");
    return Map.of("ok", true);
  }

  /**
   * 无人机任务执行完整性检查（任务书 7(7)/(8)）：
   *   · 至少记录 1 个架次，且至少 1 个架次上传了原始影像（drone_flight.image_data 非空）；
   *   · 每个架次的起止时间完整；
   *   · 架次所依据的计划版本 = 任务当前计划版本（重开计划后须按新版本补记架次）；
   *   · 已填写现场总结。
   * acceptance=true 时消息用于验收核对（不得通过），false 时用于送验提示。
   */
  private void checkDroneComplete(String taskId, Map<String, Object> t, boolean acceptance) {
    String prefix = acceptance ? "无人机任务不能通过验收：" : "无人机任务送验前：";
    int planVersion = t.get("plan_version") == null ? 1 : ((Number) t.get("plan_version")).intValue();
    List<Map<String, Object>> flights =
        db.queryForList(
            "select id,start_time,end_time,plan_version,image_data is not null as has_image,"
                + " abnormal from drone_flight where task_id=? order by id",
            taskId);
    if (flights.isEmpty()) {
      throw conflict(prefix + "尚未记录任何架次");
    }
    boolean hasImage = false;
    for (Map<String, Object> f : flights) {
      String no = flightNo(f);
      if (Accounts.truthy(f.get("has_image"))) {
        hasImage = true;
      }
      if (text(f.get("start_time"), 30).isBlank() || text(f.get("end_time"), 30).isBlank()) {
        throw conflict(prefix + "架次 " + no + " 缺少开始或结束时间");
      }
      int fv = f.get("plan_version") == null ? 0 : ((Number) f.get("plan_version")).intValue();
      if (fv != planVersion) {
        throw conflict(
            prefix + "架次 " + no + " 依据计划 v" + fv + "，与当前计划 v" + planVersion
                + " 不一致，请按最新计划补记架次");
      }
    }
    if (!hasImage) {
      throw conflict(prefix + "没有任何架次上传原始影像");
    }
    if (text(t.get("summary"), 1000).isBlank()) {
      throw conflict(prefix + "尚未填写现场总结");
    }
  }

  /** 架次编号：start_time 形如「F-01 14:30」，取空格前的编号。 */
  private String flightNo(Map<String, Object> f) {
    String st = text(f.get("start_time"), 30);
    int sp = st.indexOf(' ');
    return sp > 0 ? st.substring(0, sp) : st;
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
    // 验收完整性复核（任务书 7(8)）：通过前必须逐点核对，缺必到点/未核验例外/材料不足不得通过。
    if ("DONE".equals(result)) {
      checkAcceptanceComplete(id);
    }
    db.update("update field_task set state_code=? where id=?", result, id);
    // 验收记录（任务书 7(8)/(9)）：通过/退回都落库，保存计划快照与当前执行摘要，
    // 通过后成果归档、后续修订另建版本；退回时保留原提交历史（visit_archive）。
    String snapshot = buildAcceptanceSnapshot(id);
    db.update(
        "insert into field_acceptance(id,task_id,reviewer_id,result,note,snapshot_json)"
            + " values(?,?,?,?,?,?)",
        UUID.randomUUID().toString(),
        id,
        a.getId(),
        result,
        note,
        snapshot);
    // 事件动作名跟着结论变（验收通过 / 退回补正），审计链一眼看出这次做了什么。
    event(id, a, result.equals("DONE") ? "验收通过" : "退回补正", note);
    return Map.of("ok", true);
  }

  /**
   * 验收前完整性复核：必到点已采集、定位已通过、照片数达标，否则抛冲突并说明哪一点缺什么。
   * 与队员送验 check 是同一套口径（points() 的 photo_count），避免「页面显示达标、验收说不足」。
   */
  private void checkAcceptanceComplete(String taskId) {
    // 无人机任务（任务书 7(7)/(8)）：核对计划版本、架次起止、影像和现场总结。
    Map<String, Object> t =
        db.queryForMap(
            "select id,task_mode,plan_version,state_code,summary from field_task where id=?",
            taskId);
    if ("DRONE".equals(t.get("task_mode"))) {
      checkDroneComplete(taskId, t, true);
    }
    for (Map<String, Object> p : points(taskId)) {
      boolean must = Accounts.truthy(p.get("must_visit"));
      boolean has = p.get("visit_id") != null;
      if (must && !has) {
        throw conflict("必到点「" + p.get("label") + "」尚无执行记录，不能通过验收");
      }
      if (has) {
        String r = String.valueOf(p.get("result_code"));
        if (!Set.of("VERIFIED", "APPROVED").contains(r)) {
          throw conflict("点位「" + p.get("label") + "」的定位例外尚未核验，不能通过验收");
        }
        int need = ((Number) p.get("min_photos")).intValue();
        int have = ((Number) p.get("photo_count")).intValue();
        if (have < need) {
          throw conflict("点位「" + p.get("label") + "」要求至少 " + need + " 张照片，目前 " + have + " 张");
        }
      }
    }
  }

  /** 生成验收快照 JSON：任务计划字段、边界版本、各点计划/实测/来源/原始与修正坐标/照片数/观察记录。 */
  private String buildAcceptanceSnapshot(String taskId) {
    try {
      Map<String, Object> snap = new LinkedHashMap<>();
      Map<String, Object> t =
          db.queryForMap(
              "select id,title,task_no,area_id,sub_area_id,project_id,target_species,exec_scope,"
                  + " plan_version,area_version,boundary_snapshot,state_code from field_task where id=?",
              taskId);
      snap.put("task", t);
      snap.put(
          "points",
          db.queryForList(
              "select p.id,p.ord,p.label,p.lat,p.lng,p.radius,p.must_visit,p.min_photos,p.note,"
                  + " v.source_type,v.crs,v.lat as actual_lat,v.lng as actual_lng,"
                  + " v.raw_lat,v.raw_lng,v.accuracy_m,v.distance_m,v.result_code,v.fix_reason,"
                  + " v.obs_date,v.obs_habitat,v.obs_quantity,v.obs_behavior,v.obs_species,"
                  + " v.obs_pending,v.plan_version as visit_plan_version,"
                  + " (select count(*) from field_visit_photo ph where ph.visit_id=v.id"
                  + "   and ph.mime like 'image/%') as photos"
                  + " from field_point p left join field_visit v on v.point_id=p.id"
                  + " where p.task_id=? order by p.ord",
              taskId));
      snap.put("generatedAt", LocalDateTime.now().toString());
      return json.writeValueAsString(snap);
    } catch (Exception e) {
      throw bad("验收快照生成失败");
    }
  }

  /** 带队人取消任务：只允许取消还未开始执行的任务，记录原因（任务书 7(5)）。 */
  @PostMapping("/tasks/{id}/cancel")
  @Transactional
  @Audited("取消任务")
  public Map<String, Boolean> cancel(
      HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> b) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    Map<String, Object> t = task(id, a, true);
    // 未执行任务可按权限取消（任务书 7(5)）：DRAFT/ASSIGNED/PENDING_START/REJECTED 可取消；
    // 已开始执行（ACTIVE）不能取消——野外已经跑了一半的工作只能走「归档」保留痕迹。
    if (!Set.of("DRAFT", "ASSIGNED", "PENDING_START", "REJECTED").contains(t.get("state_code"))) {
      throw conflict("任务已开始执行，只能归档不能取消");
    }
    db.update("update field_task set state_code='CANCELLED',worker_id=? where id=?",
        t.get("worker_id"), id);
    // 取消原因必填，写进事件链，方便后面复盘。
    event(id, a, "取消任务", required(b.get("note"), 400, "请填写取消原因"));
    return Map.of("ok", true);
  }

  /** 队员拒收任务：待接收时可以拒绝，记录原因，由带队人重新分派（任务书 7(5)）。 */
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

  /** 带队人重新分派：拒收的任务可以换一名有效队员再分派；同时允许改派待接收任务。 */
  @PostMapping("/tasks/{id}/reassign")
  @Transactional
  @Audited("重新分派任务")
  public Map<String, Boolean> reassign(
      HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> b) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    Map<String, Object> t = task(id, a, true);
    if (!Set.of("REJECTED", "ASSIGNED").contains(t.get("state_code"))) {
      throw conflict("只有被拒收或待接收的任务可以重新分派");
    }
    String worker = required(b.get("workerId"), 50, "请选择执行队员");
    // 过滤停用/删除账号：否则会把任务派给已禁用或已逻辑删除的队员
    int n =
        db.queryForObject(
            "select count(*) from account where id=? and role_code='RANGER' and org_code=?"
                + " and disabled=false and deleted=false",
            Integer.class,
            worker,
            t.get("org_code"));
    if (n != 1) {
      throw bad("队员不属于本单位或已停用");
    }
    db.update(
        "update field_task set state_code='ASSIGNED',worker_id=? where id=?", worker, id);
    event(id, a, "重新分派", "任务重新分派给队员");
    return Map.of("ok", true);
  }

  // ==================== 无人机巡查（加分项） ====================

  /** 记录一次无人机架次：起止时间、执行人、现场说明、异常情况、可选原始影像（任务书 7(7)）。 */
  @PostMapping("/tasks/{id}/flights")
  @Transactional
  @Audited("记录无人机架次")
  public Map<String, Boolean> addFlight(
      HttpServletRequest r,
      @PathVariable String id,
      @RequestParam String start,
      @RequestParam String end,
      @RequestParam String note,
      @RequestParam(required = false, defaultValue = "") String abnormal,
      @RequestParam(required = false) MultipartFile file) {
    Accounts.Actor a = require(r, "RANGER");
    Map<String, Object> t = task(id, a, true);
    // 只有 task_mode='DRONE' 的任务才有架次概念。地面走查任务调这个接口直接拒。
    if (!"DRONE".equals(t.get("task_mode"))) {
      throw bad("只有无人机巡查任务可以记录架次");
    }
    // 必须先接收并开始任务（ACTIVE）才能记架次；已退回（RETURNED）的也允许补记，
    // 因为退回可能就是要队员补一条架次记录。
    if (!Set.of("ACTIVE", "RETURNED").contains(t.get("state_code"))) {
      throw Accounts.conflict("请先接收并开始任务");
    }
    // 架次起止时间校验：任务书 7(7) 要求记录开始与结束时间，HH:mm 格式且结束不能早于开始
    String st = text(start, 10);
    String en = text(end, 10);
    if (st.isBlank() || en.isBlank()) {
      throw bad("请填写架次开始与结束时间");
    }
    if (!st.matches("\\d{2}:\\d{2}") || !en.matches("\\d{2}:\\d{2}")) {
      throw bad("架次时间格式应为 HH:mm");
    }
    if (en.compareTo(st) < 0) {
      throw bad("结束时间不能早于开始时间");
    }
    String flightNote = text(note, 400);
    String abnormalText = text(abnormal, 300);
    // 架次编号：任务内顺序号，形如 F-01，便于报告引用
    Integer seqRow =
        db.queryForObject(
            "select count(*) from drone_flight where task_id=?", Integer.class, id);
    int seq = (seqRow == null ? 0 : seqRow) + 1;
    String flightNo = String.format("F-%02d", seq);
    String flightId = UUID.randomUUID().toString();
    // 影像是可选的：没上传就存 null，页面上显示「无影像」；送验时要求每架次都有影像与总结。
    byte[] image = null;
    PhotoService.Photo photo = null;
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
      // 原始影像先解码校验（非图片或损坏直接拒绝），之后的识别只用于生成候选，不覆盖原图。
      photo = photos.readStored(image, null);
    }
    // 架次所依据的计划版本：发布/重开时的计划版本，送验与验收按它核对。
    int planVersion = ((Number) t.get("plan_version")).intValue();
    db.update(
        "insert into drone_flight(id,task_id,pilot_id,start_time,end_time,note,image_data,"
            + " abnormal,plan_version) values(?,?,?,?,?,?,?,?,?)",
        flightId,
        id,
        a.getId(),
        flightNo + " " + st,
        flightNo + " " + en,
        flightNote.isBlank() ? "架次 " + flightNo : flightNote,
        image,
        abnormalText,
        planVersion);
    // 上传了原始影像 → 任务样本中心：保存为 observation（任务/架次/区域/计划版本可追溯），
    // 自动跑本地识别生成候选与模拟计数，不覆盖原始影像。
    String sampleMsg = "";
    if (photo != null) {
      try {
        ClipClassifier.Result result = classifier.predict(photo.getPixels());
        // 模拟计数：1–3，仅用于演示「识图计数」展示（任务书 7(7) 允许模拟接口）
        int countEst = 1 + Math.floorMod(java.util.Arrays.hashCode(image), 3);
        String sampleId =
            observations.create(
                a,
                photo,
                result,
                "无人机架次 " + flightNo + " 原始影像",
                "DRONE",
                ClipClassifier.NAME,
                "无人机架次原始影像已保存，自动识别候选已生成");
        db.update(
            "update observation set task_id=?,flight_id=?,count_est=? where id=?",
            id,
            flightId,
            countEst,
            sampleId);
        sampleMsg = "，影像已存入任务样本中心（模拟计数 " + countEst + "）";
      } catch (Exception e) {
        // 识别失败不能影响架次记录本身：影像已存 drone_flight，页面仍可看原图。
        sampleMsg = "，但自动识别未成功（" + e.getMessage() + "），已保留原始影像";
      }
    }
    event(
        id,
        a,
        "记录架次",
        "架次 " + flightNo + " " + st + " 至 " + en + (abnormalText.isBlank() ? "" : "，异常：" + abnormalText)
            + (image == null ? "（未上传影像）" : sampleMsg) + "；计划 v" + planVersion);
    return Map.of("ok", true);
  }

  /** 填写/修改现场总结（任务书 7(7)/(8)）：执行人在送验前填写，验收时核对。 */
  @PostMapping("/tasks/{id}/summary")
  @Transactional
  @Audited("填写现场总结")
  public Map<String, Boolean> saveSummary(
      HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> b) {
    Accounts.Actor a = require(r, "RANGER");
    Map<String, Object> t = task(id, a, true);
    if (!"DRONE".equals(t.get("task_mode"))) {
      throw bad("只有无人机巡查任务需要填写飞行现场总结");
    }
    if (!Set.of("ACTIVE", "RETURNED").contains(t.get("state_code"))) {
      throw conflict("当前状态不能填写现场总结");
    }
    String summary = required(b.get("summary"), 1000, "请填写现场总结");
    db.update("update field_task set summary=? where id=?", summary, id);
    event(id, a, "填写现场总结", summary);
    return Map.of("ok", true);
  }

  /**
   * 任务样本申请专家复核（任务书 7(7)）：队员把本任务某条架次样本提交专家复核。
   * 观察记录本身是识图/复核模块的数据，这里只做任务权限校验与归属校验，再复用 submit。
   */
  @PostMapping("/tasks/{id}/samples/{sid}/request")
  @Transactional
  @Audited("申请样本复核")
  public Map<String, Boolean> requestSampleReview(
      HttpServletRequest r,
      @PathVariable String id,
      @PathVariable String sid,
      @RequestBody(required = false) Map<String, Object> b) {
    Accounts.Actor a = member(r);
    task(id, a, false);
    Integer n =
        db.queryForObject(
            "select count(*) from observation where id=? and task_id=? and deleted=false",
            Integer.class,
            sid,
            id);
    if (n == null || n == 0) {
      throw missing();
    }
    String why = text(b == null ? "" : b.get("why"), 300);
    observations.submit(sid, a, why);
    event(id, a, "申请样本复核", "样本 " + sid + " 提交专家复核" + (why.isBlank() ? "" : "：" + why));
    return Map.of("ok", true);
  }

  /**
   * 任务样本原图（任务书 7(7)）：显示架次原始影像，不以识别结果图覆盖原图。
   * 权限与任务详情一致（本任务可见者才可看），因此带队人也能在任务页核对原图。
   */
  @GetMapping("/tasks/{id}/samples/{sid}/original")
  public ResponseEntity<byte[]> sampleOriginal(
      HttpServletRequest r, @PathVariable String id, @PathVariable String sid) {
    task(id, member(r), false);
    List<Map<String, Object>> rows =
        db.queryForList(
            "select original_data,original_mime,image_data from observation"
                + " where id=? and task_id=? and deleted=false",
            sid,
            id);
    if (rows.isEmpty()) {
      throw missing();
    }
    Map<String, Object> row = rows.get(0);
    byte[] data = (byte[]) row.get("original_data");
    String mime = text(row.get("original_mime"), 30);
    if (data == null) {
      data = (byte[]) row.get("image_data");
      mime = "image/jpeg";
    }
    if (data == null) {
      throw missing();
    }
    MediaType type;
    try {
      type = MediaType.parseMediaType(mime.isBlank() ? "image/jpeg" : mime);
    } catch (Exception e) {
      type = MediaType.IMAGE_JPEG;
    }
    return ResponseEntity.ok().contentType(type).cacheControl(CacheControl.noStore()).body(data);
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
            "\uFEFF计划点,计划纬度,计划经度,实测纬度,实测经度,原始纬度,原始经度,坐标系,来源,"
                + "精度米,距离米,核验结果,观察说明,补位原因,观察日期,观察生境,数量,行为说明,"
                + "暂定物种,待鉴定,照片数,音频数,核验意见\r\n");
    // 每行 = 一个计划点。keys 数组的顺序就是表头列的顺序，改动时两处要一起改。
    for (Map<String, Object> p : points(id)) {
      List<String> values = new ArrayList<>();
      String[] keys = {
        "label",
        "lat",
        "lng",
        "actual_lat",
        "actual_lng",
        "raw_lat",
        "raw_lng",
        "crs",
        "source_type",
        "accuracy_m",
        "distance_m",
        "result_code",
        "note",
        "fix_reason",
        "obs_date",
        "obs_habitat",
        "obs_quantity",
        "obs_behavior",
        "obs_species",
        "obs_pending",
        "photo_count",
        "audio_count",
        "check_note"
      };
      for (String key : keys) {
        // 坐标系列直接取采集记录里的 crs（入库前已经把原始坐标换算成 WGS84，原始值另列）；
        // 其余字段从点位记录里取，null 由 cell() 转成空串。
        values.add(cell(p.get(key)));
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

  // ==================== 六维统计与多类型导出（任务书 7(8)） ====================

  /**
   * 统计筛选条件：areaId 作业区、subAreaId 分区、mode 执行方式、from/to 日期区间、
   * workerId 执行人、species 目标物种。所有条件都用于任务可见范围过滤，保证统计与列表同口径。
   */
  private List<Object> visibilityArgs(Accounts.Actor a) {
    List<Object> args = new ArrayList<>();
    if (!a.getRole().equals("ADMIN")) {
      args.add(a.getOrg());
      if (!supervises(a)) {
        args.add(a.getId());
      }
    }
    return args;
  }

  private String visibilitySql(Accounts.Actor a) {
    if (a.getRole().equals("ADMIN")) {
      return "1=1";
    }
    if (supervises(a)) {
      return "t.org_code=?";
    }
    return "t.org_code=? and t.worker_id=?";
  }

  /** 按筛选条件拼出任务 where 子句与参数（统计和导出共用）。 */
  private String reportWhere(Accounts.Actor a, Map<String, Object> filters, List<Object> args) {
    StringBuilder w = new StringBuilder("t.deleted=false and " + visibilitySql(a));
    // 不可见（队员只能看自己的任务）时，参数按 where 中 ? 的出现顺序追加；
    // 队员多一个 worker_id 条件，见 visibilityArgs。
    args.addAll(visibilityArgs(a));
    String areaId = text(filters.get("areaId"), 50);
    if (!areaId.isBlank()) {
      w.append(" and t.area_id=?");
      args.add(areaId);
    }
    String subAreaId = text(filters.get("subAreaId"), 50);
    if (!subAreaId.isBlank()) {
      w.append(" and t.sub_area_id=?");
      args.add(subAreaId);
    }
    String mode = text(filters.get("mode"), 10);
    if (Set.of("GROUND", "DRONE").contains(mode)) {
      w.append(" and t.task_mode=?");
      args.add(mode);
    }
    String workerId = text(filters.get("workerId"), 50);
    if (!workerId.isBlank()) {
      w.append(" and t.worker_id=?");
      args.add(workerId);
    }
    String species = text(filters.get("species"), 40);
    if (!species.isBlank()) {
      w.append(" and t.target_species=?");
      args.add(species);
    }
    String from = text(filters.get("from"), 20);
    if (from.matches("\\d{4}-\\d{2}-\\d{2}")) {
      w.append(" and t.start_date>=?");
      args.add(java.sql.Date.valueOf(from));
    }
    String to = text(filters.get("to"), 20);
    if (to.matches("\\d{4}-\\d{2}-\\d{2}")) {
      w.append(" and t.start_date<=?");
      args.add(java.sql.Date.valueOf(to));
    }
    return w.toString();
  }

  /**
   * 六维统计（任务书 7(8)）：按作业区、分区、执行方式、日期、人员、物种汇总。
   * 返回 summary 汇总 + 六个维度数组 + 筛选项（作业区/分区/队员/物种下拉用）。
   * 口径说明：任务数按任务分组去重计；点位数按 field_point 计；采集数按当前 field_visit 计；
   * 照片数只计 image/* 子表与归档；避免任务在多个维度重复相加（每个维度独立统计）。
   */
  @GetMapping("/report")
  public Map<String, Object> report(
      HttpServletRequest r,
      @RequestParam(defaultValue = "") String areaId,
      @RequestParam(defaultValue = "") String subAreaId,
      @RequestParam(defaultValue = "") String mode,
      @RequestParam(defaultValue = "") String from,
      @RequestParam(defaultValue = "") String to,
      @RequestParam(defaultValue = "") String workerId,
      @RequestParam(defaultValue = "") String species) {
    Accounts.Actor a = member(r);
    Map<String, Object> filters = new LinkedHashMap<>();
    filters.put("areaId", areaId);
    filters.put("subAreaId", subAreaId);
    filters.put("mode", mode);
    filters.put("from", from);
    filters.put("to", to);
    filters.put("workerId", workerId);
    filters.put("species", species);
    List<Object> args = new ArrayList<>();
    String where = reportWhere(a, filters, args);

    Map<String, Object> out = new LinkedHashMap<>();
    // 参数顺序必须与 SQL 文本顺序一致：summary 里 where 依次出现于
    //   5 个原汇总子查询 → 4 个无人机子查询 → 外层 from 子句，共 10 次。
    List<Object> summaryArgs = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      summaryArgs.addAll(args);
    }
    for (int i = 0; i < 4; i++) {
      summaryArgs.addAll(args);
    }
    summaryArgs.addAll(args);
    out.put("summary", db.queryForMap(
        "select count(*) as tasks,"
            + " sum(case when t.state_code='DONE' then 1 else 0 end) as done_tasks,"
            + " sum(case when t.state_code='SUBMITTED' then 1 else 0 end) as submitted_tasks,"
            + " sum(case when t.state_code='ACTIVE' then 1 else 0 end) as active_tasks,"
            + " sum(case when t.state_code='PENDING_START' then 1 else 0 end) as pending_start_tasks,"
            + " sum(case when t.state_code='RETURNED' then 1 else 0 end) as returned_tasks,"
            + " sum(case when t.state_code='CANCELLED' then 1 else 0 end) as cancelled_tasks,"
            + " (select count(*) from field_point p join field_task t2 on t2.id=p.task_id where "
            + where.replace("t.", "t2.")
            + ") as points_total,"
            + " (select count(*) from field_visit v join field_point p on p.id=v.point_id"
            + "   join field_task t2 on t2.id=p.task_id where " + where.replace("t.", "t2.")
            + ") as visits_total,"
            + " (select count(*) from field_visit_photo ph join field_visit v on v.id=ph.visit_id"
            + "   join field_point p on p.id=v.point_id join field_task t2 on t2.id=p.task_id"
            + "   where ph.mime like 'image/%' and " + where.replace("t.", "t2.")
            + ") as photos_total,"
            + " (select count(*) from field_visit_photo ph join field_visit v on v.id=ph.visit_id"
            + "   join field_point p on p.id=v.point_id join field_task t2 on t2.id=p.task_id"
            + "   where ph.mime not like 'image/%' and " + where.replace("t.", "t2.")
            + ") as audios_total,"
            + " (select count(*) from field_acceptance ac join field_task t2 on t2.id=ac.task_id"
            + "   where ac.result='DONE' and " + where.replace("t.", "t2.")
            + ") as accepted_tasks,"
            + " (select count(*) from field_task t2 where " + where.replace("t.", "t2.")
            + "   and t2.task_mode='DRONE') as drone_tasks,"
            + " (select count(*) from drone_flight f join field_task t2 on t2.id=f.task_id"
            + "   where " + where.replace("t.", "t2.") + ") as flights_total,"
            + " (select count(*) from drone_flight f join field_task t2 on t2.id=f.task_id"
            + "   where f.image_data is not null and " + where.replace("t.", "t2.")
            + ") as flight_images,"
            + " (select count(*) from observation o join field_task t2 on t2.id=o.task_id"
            + "   where o.task_type='DRONE' and o.deleted=false and " + where.replace("t.", "t2.")
            + ") as drone_samples"
            + " from field_task t where " + where,
        summaryArgs.toArray()));

    // 六个维度：每个维度返回 k（显示名）、id、tasks、points、visits、done。
    // 用「任务 left join 点位 left join 当前采集」再 count(distinct ...) 聚合：
    // 这样每个维度只跑一条 SQL，筛选条件（单位/区域/日期/人员/物种）统一生效，
    // 也不会把子查询的参数重复绑错。
    String joinP =
        " left join field_point p on p.task_id=t.id left join field_visit v on v.point_id=p.id";
    String[] dimSql = {
      "select coalesce(t.area_name,'未指定') as k, t.area_id as id,"
          + " count(distinct t.id) as tasks, count(distinct p.id) as points,"
          + " count(distinct v.id) as visits,"
          + " count(distinct case when t.state_code='DONE' then t.id end) as done"
          + " from field_task t" + joinP + " where " + where
          + " group by k,id order by tasks desc",
      "select coalesce(s.name,'整个作业区') as k, t.sub_area_id as id,"
          + " count(distinct t.id) as tasks, count(distinct p.id) as points,"
          + " count(distinct v.id) as visits,"
          + " count(distinct case when t.state_code='DONE' then t.id end) as done"
          + " from field_task t left join work_sub_area s on s.id=t.sub_area_id" + joinP
          + " where " + where + " group by k,id order by tasks desc",
      "select t.task_mode as k, t.task_mode as id,"
          + " count(distinct t.id) as tasks, count(distinct p.id) as points,"
          + " count(distinct v.id) as visits,"
          + " count(distinct case when t.state_code='DONE' then t.id end) as done"
          + " from field_task t" + joinP + " where " + where
          + " group by k,id order by tasks desc",
      "select coalesce(date_format(t.start_date,'%Y-%m'),'未设日期') as k,"
          + " coalesce(date_format(t.start_date,'%Y-%m'),'') as id,"
          + " count(distinct t.id) as tasks, count(distinct p.id) as points,"
          + " count(distinct v.id) as visits,"
          + " count(distinct case when t.state_code='DONE' then t.id end) as done"
          + " from field_task t" + joinP + " where " + where
          + " group by k,id order by tasks desc",
      "select coalesce(w.display_name,'未分派') as k, t.worker_id as id,"
          + " count(distinct t.id) as tasks, count(distinct p.id) as points,"
          + " count(distinct v.id) as visits,"
          + " count(distinct case when t.state_code='DONE' then t.id end) as done"
          + " from field_task t left join account w on w.id=t.worker_id" + joinP
          + " where " + where + " group by k,id order by tasks desc",
      "select coalesce(sp.cn, case when t.target_species is null or t.target_species=''"
          + " then '待鉴定' else t.target_species end) as k, t.target_species as id,"
          + " count(distinct t.id) as tasks, count(distinct p.id) as points,"
          + " count(distinct v.id) as visits,"
          + " count(distinct case when t.state_code='DONE' then t.id end) as done"
          + " from field_task t left join species sp on sp.id=t.target_species" + joinP
          + " where " + where + " group by k,id order by tasks desc"
    };
    String[] dimKeys = {"byArea", "bySubArea", "byMode", "byDate", "byWorker", "bySpecies"};
    for (int i = 0; i < dimKeys.length; i++) {
      // 每个维度里 where 只出现 1 次，参数就是同一份 args
      out.put(dimKeys[i], db.queryForList(dimSql[i], args.toArray()));
    }
    // 筛选项
    out.put("areas", db.queryForList(
        "select id,name from work_area where deleted=false"
            + (a.getRole().equals("ADMIN") ? "" : " and org_code=?") + " order by name",
        a.getRole().equals("ADMIN") ? new Object[0] : new Object[] {a.getOrg()}));
    out.put("subs", db.queryForList(
        "select s.id,s.name,s.area_id from work_sub_area s join work_area wa on wa.id=s.area_id"
            + " where s.deleted=false and wa.deleted=false"
            + (a.getRole().equals("ADMIN") ? "" : " and wa.org_code=?") + " order by s.name",
        a.getRole().equals("ADMIN") ? new Object[0] : new Object[] {a.getOrg()}));
    out.put("workers", db.queryForList(
        "select id,display_name from account where role_code='RANGER' and disabled=false"
            + " and deleted=false" + (a.getRole().equals("ADMIN") ? "" : " and org_code=?")
            + " order by id",
        a.getRole().equals("ADMIN") ? new Object[0] : new Object[] {a.getOrg()}));
    out.put("speciesList", db.queryForList(
        "select id,cn from species where deleted=false order by cn limit 200"));
    // 批次任务结果（任务书 7(8)）：当前筛选下每条任务的状态、点位完成度、验收次数
    out.put("batches", db.queryForList(
        "select t.id,t.task_no,t.title,t.area_name,t.state_code,"
            + " coalesce(w.display_name,'未分派') as worker_name,"
            + " (select count(*) from field_point p where p.task_id=t.id) as points,"
            + " (select count(*) from field_visit v join field_point p on p.id=v.point_id"
            + "   where p.task_id=t.id) as visits,"
            + " (select count(*) from field_visit v join field_point p on p.id=v.point_id"
            + "   where p.task_id=t.id and v.result_code in ('VERIFIED','APPROVED')) as passed,"
            + " (select count(*) from field_acceptance ac where ac.task_id=t.id) as acceptances"
            + " from field_task t left join account w on w.id=t.worker_id where " + where
            + " order by t.created_at desc",
        args.toArray()));
    out.put("filters", filters);
    return out;
  }

  /**
   * 成果导出（任务书 7(8)）：type = tasks（任务）/ points（点位）/ locations（定位）/
   * samples（样本/媒体）/ acceptances（验收结果）。全部从数据库生成，并受单位、区域、任务权限约束。
   */
  @GetMapping("/export")
  public ResponseEntity<byte[]> exportReport(
      HttpServletRequest r,
      @RequestParam(defaultValue = "tasks") String type,
      @RequestParam(defaultValue = "") String areaId,
      @RequestParam(defaultValue = "") String subAreaId,
      @RequestParam(defaultValue = "") String mode,
      @RequestParam(defaultValue = "") String from,
      @RequestParam(defaultValue = "") String to,
      @RequestParam(defaultValue = "") String workerId,
      @RequestParam(defaultValue = "") String species) {
    Accounts.Actor a = member(r);
    Map<String, Object> filters = new LinkedHashMap<>();
    filters.put("areaId", areaId);
    filters.put("subAreaId", subAreaId);
    filters.put("mode", mode);
    filters.put("from", from);
    filters.put("to", to);
    filters.put("workerId", workerId);
    filters.put("species", species);
    List<Object> args = new ArrayList<>();
    String where = reportWhere(a, filters, args);
    String base =
        "from field_task t left join work_sub_area sa on sa.id=t.sub_area_id"
            + " left join project pr on pr.id=t.project_id left join species sp on sp.id=t.target_species"
            + " left join account w on w.id=t.worker_id left join account m on m.id=t.manager_id"
            + " where " + where;
    String order = " order by t.created_at desc, t.id";
    List<Map<String, Object>> rows;
    String header;
    String file = "field-" + type + ".csv";
    if (!"tasks".equals(type) && !"points".equals(type) && !"locations".equals(type)
        && !"samples".equals(type) && !"acceptances".equals(type) && !"flights".equals(type)) {
      throw bad("导出类型只能是 tasks / points / locations / samples / acceptances / flights");
    }
    // 导出 SQL 里的 where 都只出现一次（每个分支都是一条查询），参数就是同一份 args
    if ("flights".equals(type)) {
      // 无人机架次与任务样本（任务书 7(7)/(8)）：架次编号、执行人、起止时间、异常、计划版本、
      // 影像数量与样本识别/复核状态；同一任务多个样本时按架次分组，任务与样本数保持一致口径。
      file = "field-flights.csv";
      header =
          "\uFEFF任务编号,任务名称,作业区,分区,架次编号,执行人,开始时间,结束时间,现场说明,异常情况,"
              + "计划版本,架次影像数,样本数,样本原图数,样本最高候选,复核状态,现场总结\r\n";
      rows = db.queryForList(
          "select t.task_no,t.title,t.area_name,coalesce(sa.name,'') as sub_name,"
              + " coalesce(substring_index(f.start_time,' ',1),'') as flight_no,"
              + " coalesce(a.display_name,'') as pilot,f.start_time,f.end_time,f.note,f.abnormal,"
              + " f.plan_version,"
              + " (select count(*) from drone_flight f2 where f2.id=f.id"
              + "   and f2.image_data is not null) as images,"
              + " (select count(*) from observation o where o.flight_id=f.id"
              + "   and o.task_id=t.id and o.deleted=false) as samples,"
              + " (select count(*) from observation o where o.flight_id=f.id"
              + "   and o.task_id=t.id and o.deleted=false and o.original_data is not null) as originals,"
              + " (select concat(s.cn,' ',round(c.similarity,3)) from observation o"
              + "   join candidate c on c.observation_id=o.id join species s on s.id=c.species_id"
              + "   where o.flight_id=f.id and o.task_id=t.id and o.deleted=false"
              + "   order by c.rank_no limit 1) as top_candidate,"
              + " (select case when sum(o.state_code='CONFIRMED')>0 then '已通过'"
              + "   when sum(o.state_code='PENDING')>0 then '待复核'"
              + "   when sum(o.state_code='MORE')>0 then '需补材料'"
              + "   when sum(o.state_code='UNRESOLVED')>0 then '暂不能确定'"
              + "   else '已保存' end from observation o"
              + "   where o.flight_id=f.id and o.task_id=t.id and o.deleted=false) as review_state,"
              + " t.summary "
              + "from drone_flight f join field_task t on t.id=f.task_id"
              + " left join work_sub_area sa on sa.id=t.sub_area_id"
              + " left join account a on a.id=f.pilot_id where " + where
              + " order by t.created_at desc,t.id,f.start_time,f.id",
          args.toArray());
    } else if ("points".equals(type)) {
      header =
          "\uFEFF任务编号,任务名称,作业区,分区,执行方式,点位序号,点位名称,计划纬度,计划经度,"
              + "到达半径米,是否必到,最低照片数,已传照片数,音频数,来源,坐标系,"
              + "实测纬度,实测经度,原始纬度,原始经度,定位精度米,距离米,核验结果,补位原因,"
              + "观察日期,观察生境,数量,行为说明,暂定物种,待鉴定,现场说明\r\n";
      rows = db.queryForList(
          "select t.task_no,t.title,t.area_name,coalesce(sa.name,'') as sub_name,t.task_mode,"
              + " p.ord,p.label,p.lat,p.lng,p.radius,p.must_visit,p.min_photos,"
              + " (select count(*) from field_visit_photo ph where ph.visit_id=v.id"
              + "   and ph.mime like 'image/%') as photos,"
              + " (select count(*) from field_visit_photo ph where ph.visit_id=v.id"
              + "   and ph.mime not like 'image/%') as audios,"
              + " v.source_type,v.crs,v.lat as actual_lat,v.lng as actual_lng,"
              + " v.raw_lat,v.raw_lng,v.accuracy_m,v.distance_m,v.result_code,v.fix_reason,"
              + " v.obs_date,v.obs_habitat,v.obs_quantity,v.obs_behavior,v.obs_species,"
              + " v.obs_pending,p.note "
              + "from field_point p join field_task t on t.id=p.task_id"
              + " left join work_sub_area sa on sa.id=t.sub_area_id"
              + " left join field_visit v on v.point_id=p.id where "
              + where + " order by t.created_at desc,t.id,p.ord",
          args.toArray());
    } else if ("locations".equals(type)) {
      header =
          "\uFEFF任务编号,任务名称,点位名称,计划纬度,计划经度,实测纬度,实测经度,原始纬度,"
              + "原始经度,坐标系,来源,定位时间,精度米,距离米,核验结果,核验意见,补位原因,"
              + "现场说明,观察日期\r\n";
      rows = db.queryForList(
          "select t.task_no,t.title,p.label,p.lat as plan_lat,p.lng as plan_lng,"
              + " v.lat as actual_lat,v.lng as actual_lng,v.raw_lat,v.raw_lng,v.crs,"
              + " v.source_type,v.located_at,v.accuracy_m,v.distance_m,v.result_code,"
              + " v.check_note,v.fix_reason,v.note,v.obs_date "
              + "from field_visit v join field_point p on p.id=v.point_id"
              + " join field_task t on t.id=p.task_id left join work_sub_area sa on sa.id=t.sub_area_id"
              + " where " + where + " order by t.created_at desc,t.id,p.ord",
          args.toArray());
    } else if ("samples".equals(type)) {
      header =
          "\uFEFF任务编号,任务名称,点位名称,媒体序号,媒体类型,访问地址,观察物种,待鉴定,"
              + "观察日期,采集来源,坐标系,拍摄/采集时间\r\n";
      rows = db.queryForList(
          "select t.task_no,t.title,p.label,ph.ord,ph.mime,"
              + " concat('/field/tasks/',t.id,'/points/',p.id,'/photo?ord=',ph.ord) as url,"
              + " v.obs_species,v.obs_pending,v.obs_date,v.source_type,v.crs,"
              + " date_format(v.captured_at,'%Y-%m-%d %H:%i') as captured "
              + "from field_visit_photo ph join field_visit v on v.id=ph.visit_id"
              + " join field_point p on p.id=v.point_id join field_task t on t.id=p.task_id"
              + " where " + where + " order by t.created_at desc,t.id,p.ord,ph.ord",
          args.toArray());
    } else if ("acceptances".equals(type)) {
      header =
          "\uFEFF任务编号,任务名称,验收结论,验收意见,验收人,验收时间,计划版本,区域版本,"
              + "计划点数,采集点数,已通过点数,照片数,音频数,验收快照\r\n";
      rows = db.queryForList(
          "select t.task_no,t.title,ac.result,ac.note,rv.display_name as reviewer_name,"
              + " date_format(ac.created_at,'%Y-%m-%d %H:%i') as created,"
              + " t.plan_version,t.area_version,"
              + " (select count(*) from field_point p where p.task_id=t.id) as points,"
              + " (select count(*) from field_visit v join field_point p on p.id=v.point_id"
              + "   where p.task_id=t.id) as visits,"
              + " (select count(*) from field_visit v join field_point p on p.id=v.point_id"
              + "   where p.task_id=t.id and v.result_code in ('VERIFIED','APPROVED')) as passed,"
              + " (select count(*) from field_visit_photo ph join field_visit v on v.id=ph.visit_id"
              + "   join field_point p on p.id=v.point_id where p.task_id=t.id"
              + "   and ph.mime like 'image/%') as photos,"
              + " (select count(*) from field_visit_photo ph join field_visit v on v.id=ph.visit_id"
              + "   join field_point p on p.id=v.point_id where p.task_id=t.id"
              + "   and ph.mime not like 'image/%') as audios,"
              + " case when ac.snapshot_json is null then '无' else '有' end as has_snapshot "
              + "from field_acceptance ac join field_task t on t.id=ac.task_id"
              + " join account rv on rv.id=ac.reviewer_id"
              + " where " + where + " order by ac.created_at desc,ac.id desc",
          args.toArray());
    } else {
      // tasks：任务清单
      type = "tasks";
      file = "field-tasks.csv";
      header =
          "\uFEFF任务编号,任务名称,项目,作业区,分区,执行方式,执行范围,目标物种,优先级,"
              + "负责人,执行人,计划版本,区域版本,状态,开始日期,结束日期,计划点数,已采集点数,"
              + "已验收通过点数,必到点数,照片数,验收次数,架次数,架次影像数,任务样本数\r\n";
      rows = db.queryForList(
          "select t.task_no,t.title,coalesce(pr.name,'') as project_name,t.area_name,"
              + " coalesce(sa.name,'整个作业区') as sub_name,t.task_mode,t.exec_scope,"
              + " coalesce(sp.cn, case when t.target_species is null or t.target_species=''"
              + "   then '待鉴定' else t.target_species end) as target_cn,"
              + " t.priority,coalesce(m.display_name,'') as manager_name,"
              + " coalesce(w.display_name,'') as worker_name,t.plan_version,t.area_version,"
              + " t.state_code,t.start_date,t.end_date,"
              + " (select count(*) from field_point p where p.task_id=t.id) as points,"
              + " (select count(*) from field_visit v join field_point p on p.id=v.point_id"
              + "   where p.task_id=t.id) as visits,"
              + " (select count(*) from field_visit v join field_point p on p.id=v.point_id"
              + "   where p.task_id=t.id and v.result_code in ('VERIFIED','APPROVED')) as passed,"
              + " (select count(*) from field_point p where p.task_id=t.id and p.must_visit=true) as must_points,"
              + " (select count(*) from field_visit_photo ph join field_visit v on v.id=ph.visit_id"
              + "   join field_point p on p.id=v.point_id where p.task_id=t.id"
              + "   and ph.mime like 'image/%') as photos,"
              + " (select count(*) from field_acceptance ac where ac.task_id=t.id) as acceptances,"
              + " (select count(*) from drone_flight f where f.task_id=t.id) as flights,"
              + " (select count(*) from drone_flight f where f.task_id=t.id"
              + "   and f.image_data is not null) as flight_images,"
              + " (select count(*) from observation o where o.task_id=t.id"
              + "   and o.task_type='DRONE' and o.deleted=false) as drone_samples "
              + base + order,
          args.toArray());
    }
    StringBuilder csv = new StringBuilder(header);
    for (Map<String, Object> row : rows) {
      List<String> vals = new ArrayList<>();
      for (Object v : row.values()) {
        vals.add(cell(v));
      }
      csv.append(String.join(",", vals)).append("\r\n");
    }
    return ResponseEntity.ok()
        .header("Content-Disposition", "attachment; filename=" + file)
        .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
        .body(csv.toString().getBytes(StandardCharsets.UTF_8));
  }

  /**
   * 归档调查项目（软删除，任务书 7(1) 项目管理）。
   *
   * 权限：仅本单位带队人或管理员（project() 统一做单位隔离，外单位 403、不存在 404）。
   * 约定：项目下还有未归档任务时拒绝，避免任务失去项目归属；先把任务归档后再归档项目。
   * 只把 project.deleted 置 true，项目成员、关联作业区与任务历史证据全部保留。
   */
  @PostMapping("/projects/{id}/archive")
  @Transactional
  @Audited("归档调查项目")
  public Map<String, Boolean> archiveProject(HttpServletRequest r, @PathVariable String id) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    project(id, a, true);
    Integer tasks =
        db.queryForObject(
            "select count(*) from field_task where project_id=? and deleted=false",
            Integer.class,
            id);
    if (tasks != null && tasks > 0) {
      throw conflict("项目下还有 " + tasks + " 个未归档任务，请先归档这些任务后再归档项目");
    }
    int n = db.update("update project set deleted=true where id=? and deleted=false", id);
    if (n != 1) {
      throw conflict("项目不存在或已归档");
    }
    return Map.of("ok", true);
  }

  /**
   * 保存重开后的草稿计划（任务书 7(5)）：重开计划后，带队人在草稿状态修改执行范围、
   * 计划点或无人机巡查计划。仅草稿且无执行记录/无人机架次时可改；任务编号、
   * 计划版本与负责人保持不变，发布时仍由 publish() 重新锁定边界快照。
   */
  @Transactional
  @Audited("调整任务计划")
  public Map<String, Object> updatePlan(
      HttpServletRequest r, @PathVariable String id, @RequestBody Plan plan) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    Map<String, Object> t = task(id, a, true);
    if (!"DRAFT".equals(t.get("state_code"))) {
      throw conflict("只有重开后的草稿任务可以修改计划；已发布任务请先点「重开计划」");
    }
    Integer executed =
        db.queryForObject(
            "select count(*) from field_visit v join field_point p on p.id=v.point_id"
                + " where p.task_id=?",
            Integer.class,
            id);
    if (executed != null && executed > 0) {
      throw conflict("已有执行记录，重开计划会破坏证据，只能新建任务");
    }
    Integer flights =
        db.queryForObject(
            "select count(*) from drone_flight where task_id=?", Integer.class, id);
    if (flights != null && flights > 0) {
      throw conflict("任务已有无人机架次记录，不能修改计划，只能新建任务");
    }
    String title = required(plan.getTitle(), 120, "请填写任务名");
    String taskMode = text(plan.getTaskMode(), 10);
    if (!Set.of("GROUND", "DRONE").contains(taskMode)) {
      taskMode = "GROUND";
    }
    boolean drone = "DRONE".equals(taskMode);
    int pointCount = plan.getPoints() == null ? 0 : plan.getPoints().size();
    if (drone) {
      if (pointCount > 12) {
        throw bad("计划点最多 12 个");
      }
    } else if (pointCount < 1 || pointCount > 12) {
      throw bad("请设置 1–12 个计划点");
    }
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
    if ("INACTIVE".equals(wa.get("state_code"))) {
      throw bad("作业区已停用，不能在其上发布新任务");
    }
    Map<String, Object> sub = null;
    String subAreaId = text(plan.getSubAreaId(), 50);
    if (!subAreaId.isBlank()) {
      List<Map<String, Object>> subRows =
          db.queryForList(
              "select * from work_sub_area where id=? and area_id=? and deleted=false",
              subAreaId,
              areaId);
      if (subRows.isEmpty()) {
        throw bad("分区不存在或不属于所选作业区");
      }
      sub = subRows.get(0);
      if ("INACTIVE".equals(sub.get("state_code"))) {
        throw bad("分区已停用，不能作为执行范围");
      }
    }
    double areaCenterLat = ((Number) wa.get("center_lat")).doubleValue();
    double areaCenterLng = ((Number) wa.get("center_lng")).doubleValue();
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
    String targetSpecies = text(plan.getTargetSpecies(), 40);
    if (!targetSpecies.isBlank()) {
      int speciesOk =
          db.queryForObject(
              "select count(*) from species where id=?", Integer.class, targetSpecies);
      if (speciesOk != 1) {
        throw bad("目标物种不存在，请从物种名录中选择或留空（待鉴定）");
      }
    }
    String priority = text(plan.getPriority(), 10);
    if (!Set.of("高", "中", "低").contains(priority)) {
      priority = "中";
    }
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
    String worker = text(plan.getWorkerId(), 50);
    if (worker.isBlank()) {
      List<String> candidates =
          db.queryForList(
              "select id from account where role_code='RANGER' and org_code=?"
                  + " and disabled=false and deleted=false order by id",
              String.class,
              wa.get("org_code"));
      if (candidates.isEmpty()) {
        throw bad("本单位没有可分配的队员");
      }
      worker = candidates.get(0);
    }
    requireRanger(worker, String.valueOf(wa.get("org_code")));
    String surveyGoal = text(plan.getSurveyGoal(), 300);
    String materialReq = text(plan.getMaterialReq(), 300);
    String execScope = subAreaId.isBlank() ? "AREA" : "SUB";
    String snapshot =
        sub != null
            ? String.valueOf(sub.get("boundary_json"))
            : String.valueOf(wa.get("boundary_json"));
    int areaVersion = ((Number) wa.get("version")).intValue();
    String taskBoundary = text(plan.getTaskBoundary(), 1000);
    if (!taskBoundary.isBlank()) {
      taskBoundary =
          validateTaskBoundary(taskBoundary, wa, sub, areaCenterLat, areaCenterLng);
    }
    String censusBoundary = "";
    Double takeoffLat = null;
    Double takeoffLng = null;
    String flightLines = "";
    String imageReq = "";
    String execTime = "";
    if (drone) {
      String censusRaw = required(plan.getCensusBoundary(), 1000, "请设置普查区域多边形");
      censusBoundary =
          validateCensusBoundary(
              censusRaw, wa, sub, areaCenterLat, areaCenterLng, taskBoundary);
      if (plan.getTakeoffLat() == null || plan.getTakeoffLng() == null) {
        throw bad("请设置起降点坐标（纬度与经度）");
      }
      takeoffLat = coord(plan.getTakeoffLat(), -90, 90);
      takeoffLng = coord(plan.getTakeoffLng(), -180, 180);
      if (!insideBoundary(
          json, (String) wa.get("boundary_json"), areaCenterLat, areaCenterLng, takeoffLat, takeoffLng)) {
        throw bad("起降点超出授权作业区边界，请重新选取");
      }
      if (sub != null
          && !insideBoundary(
              json, (String) sub.get("boundary_json"), areaCenterLat, areaCenterLng, takeoffLat, takeoffLng)) {
        throw bad("起降点超出所选分区边界，请重新选取");
      }
      flightLines =
          validateFlightLines(
              plan.getFlightLines(), wa, sub, areaCenterLat, areaCenterLng, taskBoundary);
      imageReq = required(plan.getImageReq(), 300, "请填写影像要求");
      execTime = required(plan.getExecTime(), 200, "请填写执行时间");
    }
    String sampleReq = text(plan.getSampleReq(), 200);
    int updated =
        db.update(
            "update field_task set title=?,area_name=?,worker_id=?,brief=?,task_mode=?,area_id=?,"
                + "sub_area_id=?,project_id=?,target_species=?,priority=?,start_date=?,end_date=?,"
                + "survey_goal=?,material_req=?,area_version=?,exec_scope=?,boundary_snapshot=?,"
                + "task_boundary_json=?,survey_boundary_json=?,takeoff_lat=?,takeoff_lng=?,"
                + "flight_lines_json=?,image_req=?,exec_time=?,sample_req=?"
                + " where id=? and state_code='DRAFT'",
            title,
            wa.get("name"),
            worker,
            text(plan.getNote(), 400),
            taskMode,
            areaId,
            subAreaId.isBlank() ? null : subAreaId,
            projectId.isBlank() ? null : projectId,
            targetSpecies.isBlank() ? null : targetSpecies,
            priority,
            startDate.isBlank() ? null : java.sql.Date.valueOf(startDate),
            endDate.isBlank() ? null : java.sql.Date.valueOf(endDate),
            surveyGoal,
            materialReq,
            areaVersion,
            execScope,
            snapshot,
            taskBoundary,
            censusBoundary,
            takeoffLat,
            takeoffLng,
            flightLines,
            imageReq,
            execTime,
            sampleReq,
            id);
    if (updated != 1) {
      throw conflict("任务不存在或已不是草稿");
    }
    db.update("delete from field_point where task_id=?", id);
    int ord = 0;
    for (PlanPoint p : plan.getPoints() == null ? List.<PlanPoint>of() : plan.getPoints()) {
      if (p == null) {
        throw bad("计划点不能为空");
      }
      int radius = p.getRadius() == null ? 80 : p.getRadius();
      if (radius < 30 || radius > 300) {
        throw bad("到达半径为 30–300 米");
      }
      boolean mustVisit = p.getMustVisit() == null || p.getMustVisit();
      int minPhotos = p.getMinPhotos() == null ? 1 : p.getMinPhotos();
      if (minPhotos < 0 || minPhotos > 20 || (mustVisit && minPhotos < 1)) {
        throw bad("点位「" + p.getName() + "」的最低照片数：可选点为 0–20，必到点至少 1 张");
      }
      double lat = coord(p.getLat(), -90, 90);
      double lng = coord(p.getLng(), -180, 180);
      if (!insideBoundary(json, (String) wa.get("boundary_json"), areaCenterLat, areaCenterLng, lat, lng)) {
        throw bad("计划点「" + p.getName() + "」超出作业区边界");
      }
      if (sub != null
          && !insideBoundary(json, (String) sub.get("boundary_json"), areaCenterLat, areaCenterLng, lat, lng)) {
        throw bad("计划点「" + p.getName() + "」超出分区边界");
      }
      if (!taskBoundary.isBlank()
          && !insideBoundary(json, taskBoundary, areaCenterLat, areaCenterLng, lat, lng)) {
        throw bad("计划点「" + p.getName() + "」超出任务多边形边界");
      }
      db.update(
          "insert into field_point(id,task_id,ord,label,lat,lng,radius,must_visit,min_photos,note)"
              + " values(?,?,?,?,?,?,?,?,?,?)",
          UUID.randomUUID().toString(),
          id,
          ++ord,
          required(p.getName(), 100, "请填写点位名称"),
          lat,
          lng,
          radius,
          mustVisit,
          minPhotos,
          text(p.getNote(), 300));
    }
    int version = ((Number) t.get("plan_version")).intValue();
    event(
        id,
        a,
        "调整计划",
        "计划已按草稿 v" + version + " 修改："
            + (drone ? "普查区域、起降点、计划样线与影像要求已更新" : "计划点与到达要求已更新")
            + "；任务仍为草稿，发布后生效");
    return Map.of("ok", true, "planVersion", version);
  }

  /** 批量归档项目：逐项校验单位权限与未归档任务；逻辑删除，历史保留。 */
  @PostMapping("/projects/batch-delete")
  @Transactional
  @Audited("批量归档调查项目")
  public Map<String, Object> archiveProjects(
      HttpServletRequest r, @RequestBody Map<String, Object> b) {
    Accounts.Actor a = require(r, "MANAGER", "ADMIN");
    Object ids = b.get("ids");
    if (!(ids instanceof List) || ((List<?>) ids).isEmpty() || ((List<?>) ids).size() > 200) {
      throw bad("请先勾选要归档的项目");
    }
    List<Map<String, Object>> results = new ArrayList<>();
    int ok = 0;
    for (Object raw : (List<?>) ids) {
      String id = text(raw, 50);
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("id", id);
      try {
        project(id, a, true);
        Integer tasks =
            db.queryForObject(
                "select count(*) from field_task where project_id=? and deleted=false",
                Integer.class,
                id);
        if (tasks != null && tasks > 0) {
          throw conflict("项目下还有 " + tasks + " 个未归档任务，请先归档这些任务后再归档项目");
        }
        int n = db.update("update project set deleted=true where id=? and deleted=false", id);
        if (n != 1) {
          throw conflict("项目不存在或已归档");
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
}
