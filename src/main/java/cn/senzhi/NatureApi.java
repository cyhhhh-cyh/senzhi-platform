package cn.senzhi;

import static cn.senzhi.Accounts.bad;
import static cn.senzhi.Accounts.conflict;
import static cn.senzhi.Accounts.current;
import static cn.senzhi.Accounts.denied;
import static cn.senzhi.Accounts.missing;
import static cn.senzhi.Accounts.require;
import static cn.senzhi.Accounts.required;
import static cn.senzhi.Accounts.text;

import cn.senzhi.identify.IdentifyService;
import cn.senzhi.store.NatureMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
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
 * 主业务接口（REST 风格，所有路径都挂在 /api 下）。
 * 分工：登录/专家审核/账号管理/概览 = 蔡元涵；
 *       识别/复核/游客试用 = 刘子健；
 *       图鉴/分类树/收藏 = 张悦文；
 *       通知 = 毛熙正；
 *       问答 = 岳家齐；
 *       走查在 FieldApi.java = 马越乐。
 *
 * Controller 只做三件事：接收参数并校验 → 调用 Service 干活 → 返回 JSON。
 * 数据库直接用 JdbcTemplate（Spring 封装好的 JDBC）和 MyBatis 接口 store。
 */
@RestController
@RequestMapping("/api")
public class NatureApi {

  private final JdbcTemplate db; // JDBC 操作（Spring 注入）
  private final NatureMapper store; // MyBatis 查询接口（Spring 注入）
  private final Accounts accounts; // 账号服务
  private final PhotoService photos; // 图片处理服务
  private final ClipClassifier clip; // 本地识别服务
  private final ObservationService observations; // 观察与复核服务
  private final IdentifyService identify;
  private final NoticeService noticeService;

  /** 构造函数注入依赖（Spring IoC 知识点：依赖由容器管理）。 */
  public NatureApi(
      JdbcTemplate db,
      NatureMapper store,
      Accounts accounts,
      PhotoService photos,
      ClipClassifier clip,
      ObservationService observations,
      IdentifyService identify,
      NoticeService noticeService) {
    this.db = db;
    this.store = store;
    this.accounts = accounts;
    this.photos = photos;
    this.clip = clip;
    this.observations = observations;
    this.identify = identify;
    this.noticeService = noticeService;
  }

  // ==================== 1. 启动引导 ====================

  /** 页面打开时先调它：返回当前登录用户、模型名和几个统计数。 */
  @GetMapping("/bootstrap")
  public Map<String, Object> bootstrap(HttpServletRequest r) {
    Accounts.Actor actor = current(r);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("user", actor);
    out.put("model", ClipClassifier.NAME);
    out.put("species", db.queryForObject("select count(*) from species", Integer.class));
    out.put(
        "animals",
        db.queryForObject("select count(*) from species where kind='动物'", Integer.class));
    if (actor != null) {
      // 登录用户额外返回：我的观察数、未读通知数
      out.put(
          "mine",
          db.queryForObject(
              "select count(*) from observation where owner_id=? and deleted=false",
              Integer.class,
              actor.getId()));
      out.put("unread", noticeService.unread(actor.getId()));
    }
    return out;
  }

  // ==================== 2. 会话（登录 / 注册 / 退出）蔡元涵 ====================

  /** 登录：校验通过后把用户放进 Session（HttpSession 维护登录状态）。 */
  @PostMapping("/session/login")
  public Accounts.Actor login(HttpServletRequest r, @RequestBody Map<String, Object> body) {
    return accounts.login(r, text(body.get("username"), 50), text(body.get("password"), 100));
  }

  /** 注册：只创建观察者账号，注册成功自动登录（可带密保问题）。 */
  @PostMapping("/session/register")
  public Accounts.Actor register(HttpServletRequest r, @RequestBody Map<String, Object> body) {
    String username = text(body.get("username"), 32);
    String name = required(body.get("name"), 64, "请填写显示姓名");
    String pass = text(body.get("password"), 100);
    accounts.register(
        username, name, pass, text(body.get("question"), 100), text(body.get("answer"), 100));
    return accounts.login(r, username, pass);
  }

  /** 自助找回密码：答对密保问题后设置新密码。 */
  @PostMapping("/session/reset-by-answer")
  public Map<String, Boolean> resetByAnswer(@RequestBody Map<String, Object> body) {
    accounts.resetByAnswer(
        text(body.get("username"), 50),
        text(body.get("answer"), 100),
        text(body.get("password"), 100));
    return Map.of("ok", true);
  }

  /** 退出：销毁会话。 */
  @PostMapping("/session/logout")
  public Map<String, Boolean> logout(HttpServletRequest r) {
    jakarta.servlet.http.HttpSession session = r.getSession(false);
    if (session != null) {
      session.invalidate();
    }
    return Map.of("ok", true);
  }

  /** 个人资料：修改显示姓名；填了新密码则同时修改密码（需校验原密码）。 */
  @PostMapping("/session/profile")
  @Audited("修改个人资料")
  public Map<String, Boolean> profile(HttpServletRequest r, @RequestBody Map<String, Object> b) {
    Accounts.Actor actor = require(r);
    String name = text(b.get("name"), 64);
    if (!name.isBlank()) {
      accounts.updateName(actor.getId(), name);
    }
    String oldPass = text(b.get("oldPassword"), 100);
    String newPass = text(b.get("newPassword"), 100);
    if (!newPass.isBlank()) {
      accounts.changePassword(actor.getId(), oldPass, newPass);
    }
    // 改名后刷新会话里的用户对象
    HttpServletRequest req = r;
    jakarta.servlet.http.HttpSession session = req.getSession(false);
    if (session != null) {
      session.setAttribute(
          "actor",
          new Accounts.Actor(
              actor.getId(),
              actor.getUsername(),
              name.isBlank() ? actor.getName() : name,
              actor.getRole(),
              actor.getOrg()));
    }
    return Map.of("ok", true);
  }

  /** 管理员重置某账号密码（重置密码功能）。 */
  @PostMapping("/admin/accounts/{id}/reset-password")
  @Transactional
  @Audited("重置账号密码")
  public Map<String, Boolean> resetPassword(
      HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> b) {
    require(r, "ADMIN");
    if (accountRow(id) == null) {
      throw missing();
    }
    accounts.resetPassword(id, text(b.get("password"), 100));
    return Map.of("ok", true);
  }

  // ==================== 3. 物种图鉴与分类树（张悦文） ====================

  /**
   * 物种列表：支持关键词 q、类别 kind、分类节点 taxon 三个筛选条件 + 分页。
   * 按分类节点筛选时用 WITH RECURSIVE 递归 CTE 取出该节点的全部后代，
   * 保证点“鸟纲”能列出所有鸟（数据库端完成，不用循环查）。
   */
  @GetMapping("/species")
  public List<Map<String, Object>> species(
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "") String kind,
      @RequestParam(defaultValue = "") String taxon,
      @RequestParam(defaultValue = "50") int limit,
      @RequestParam(defaultValue = "0") int offset) {
    int page = Math.max(1, Math.min(80, limit));
    int start = Math.max(0, offset);
    String node = text(taxon, 50);
    if (!node.isBlank()) {
      String sql =
          "WITH RECURSIVE sub(id) AS ("
              + " SELECT id FROM taxon WHERE id=?"
              + " UNION ALL"
              + " SELECT t.id FROM taxon t JOIN sub s ON t.parent_id=s.id"
              + ") SELECT * FROM species WHERE taxon_id IN (SELECT id FROM sub)"
              + " AND deleted=false ORDER BY id LIMIT ? OFFSET ?";
      return db.queryForList(sql, node, page, start);
    }
    // 普通筛选走 MyBatis 动态 SQL（条件查询 + 分页知识点）
    return store.catalog(text(kind, 10), text(q, 100), page, start);
  }

  /** 单个物种详情。 */
  @GetMapping("/species/{id}")
  public Map<String, Object> speciesOne(@PathVariable String id) {
    Map<String, Object> item = store.species(id);
    if (item == null) {
      throw missing();
    }
    return item;
  }

  /**
   * 整棵生物分类树。
   * 先把所有节点一次查出来，再在内存里按 parent_id 拼成树；
   * 每个节点的 count = 它下面（含自己）关联的物种数，从物种叶子一路加到根。
   */
  @GetMapping("/taxon")
  public List<Map<String, Object>> taxon() {
    List<Map<String, Object>> rows =
        db.queryForList("select id,parent_id,name,latin,rank_code,ord from taxon order by ord");
    Map<String, Map<String, Object>> byId = new HashMap<>();
    List<Map<String, Object>> roots = new ArrayList<>();
    for (Map<String, Object> r : rows) {
      Map<String, Object> node = new LinkedHashMap<>();
      node.put("id", r.get("id"));
      node.put("parent", r.get("parent_id"));
      node.put("name", r.get("name"));
      node.put("latin", r.get("latin"));
      node.put("rank", r.get("rank_code"));
      node.put("count", 0);
      node.put("children", new ArrayList<Map<String, Object>>());
      byId.put((String) r.get("id"), node);
    }
    // 每个物种沿祖先链把 count +1
    for (Map<String, Object> s :
        db.queryForList("select taxon_id from species where taxon_id is not null")) {
      String cur = (String) s.get("taxon_id");
      while (cur != null) {
        Map<String, Object> node = byId.get(cur);
        if (node == null) {
          break;
        }
        node.put("count", (Integer) node.get("count") + 1);
        cur = (String) node.get("parent");
      }
    }
    // 挂到父节点下面，根节点单独收集
    for (Map<String, Object> node : byId.values()) {
      Object parent = node.get("parent");
      node.remove("parent");
      if (parent == null) {
        roots.add(node);
      } else {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> kids =
            (List<Map<String, Object>>) byId.get(parent).get("children");
        kids.add(node);
      }
    }
    roots.sort(Comparator.comparing(n -> (String) n.get("id")));
    return roots;
  }

  // ==================== 4. 识图（刘子健） ====================

  /**
   * 游客试用识别：只返回候选，不写数据库（任务书：游客不得提交或修改业务数据）。
   */
  @PostMapping("/try")
  public Map<String, Object> trial(
      @RequestParam(required = false) MultipartFile file,
      @RequestParam(required = false) String sample) {
    return identify.trial(file, sample);
  }

  /** 上传照片识别：保存观察记录 + 三个候选（@Audited 自动记操作日志）。 */
  @PostMapping("/observations")
  @Audited("图片识别")
  public Map<String, Object> identify(
      HttpServletRequest r,
      @RequestParam(required = false) MultipartFile file,
      @RequestParam(required = false) String sample,
      @RequestParam(defaultValue = "") String note,
      @RequestParam(defaultValue = "GENERAL") String taskType) {
    Accounts.Actor actor = require(r);
    // 四种任务类型（刘子健）：通用 / 动物 / 植物 / 个体比对 / 无人机计数
    if (!Set.of("GENERAL", "ANIMAL", "PLANT", "INDIVIDUAL", "COUNT").contains(taskType)) {
      throw bad("未知的任务类型");
    }
    String memo = text(note, 1200);
    PhotoService.Photo photo = photos.read(file, sample);
    String id = observations.create(actor, photo, clip.predict(photo.getPixels()), memo, taskType);
    return observations.detail(id, actor);
  }

  /** 观察列表：普通用户看自己的（queue=false），专家看分给自己的（queue=true）。 */
  @GetMapping("/observations")
  public Map<String, Object> list(
      HttpServletRequest r,
      @RequestParam(defaultValue = "false") boolean queue,
      @RequestParam(defaultValue = "0") int offset,
      @RequestParam(defaultValue = "20") int limit) {
    Accounts.Actor actor = queue ? require(r, "EXPERT") : require(r);
    int start = Math.max(offset, 0);
    int page = Math.max(1, Math.min(100, limit));
    String column = queue ? "expert_id" : "owner_id";
    int total =
        db.queryForObject(
            "select count(*) from observation where " + column + "=? and deleted=false",
            Integer.class,
            actor.getId());
    return Map.of(
        "items",
        store.observations(actor.getId(), queue, page, start),
        "total",
        total,
        "offset",
        start);
  }

  /** 观察详情。 */
  @GetMapping("/observations/{id}")
  public Map<String, Object> detail(HttpServletRequest r, @PathVariable String id) {
    return observations.detail(id, require(r));
  }

  /** 下载原始上传文件（原图单独保留）。 */
  @GetMapping("/observations/{id}/original")
  public ResponseEntity<byte[]> original(HttpServletRequest r, @PathVariable String id) {
    ObservationService.Original source = observations.original(id, require(r));
    String extension = "image/png".equals(source.getMime()) ? ".png" : ".jpg";
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(source.getMime()))
        .cacheControl(CacheControl.noStore())
        .header("Content-Disposition", "attachment; filename=observation-" + id + extension)
        .body(source.getData());
  }

  /** 显示用照片：event 为空取记录主图，否则取某次补充材料的图片。 */
  @GetMapping("/observations/{id}/photo")
  public ResponseEntity<byte[]> photo(
      HttpServletRequest r, @PathVariable String id, @RequestParam(required = false) Long event) {
    return ResponseEntity.ok()
        .contentType(MediaType.IMAGE_JPEG)
        .cacheControl(CacheControl.noStore())
        .body(observations.image(id, require(r), event));
  }

  // ==================== 5. 专家复核（刘子健） ====================

  /** 观察者申请复核。 */
  @PostMapping("/observations/{id}/request")
  @Audited("申请专家复核")
  public Map<String, Object> request(
      HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> b) {
    Accounts.Actor actor = require(r);
    observations.submit(id, actor, text(b.get("note"), 1000));
    return observations.detail(id, actor);
  }

  /** 专家答复：确认 / 要求补材料 / 暂不能确定。 */
  @PostMapping("/observations/{id}/reply")
  @Audited("专家复核")
  public Map<String, Object> reply(
      HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> b) {
    Accounts.Actor actor = require(r, "EXPERT");
    observations.reply(
        id,
        actor,
        text(b.get("action"), 20),
        text(b.get("species"), 40),
        required(b.get("note"), 1000, "请写明鉴定依据或需要的材料"));
    return observations.detail(id, actor);
  }

  /** 观察者补充材料（文字 + 可选图片）。 */
  @PostMapping("/observations/{id}/supplement")
  @Audited("观察补充材料")
  public Map<String, Object> supplement(
      HttpServletRequest r,
      @PathVariable String id,
      @RequestParam String note,
      @RequestParam(required = false) MultipartFile file) {
    Accounts.Actor actor = require(r);
    byte[] bytes =
        (file == null || file.isEmpty()) ? null : photos.read(file, null).getJpeg();
    observations.supplement(id, actor, required(note, 1000, "请补充说明"), bytes);
    return observations.detail(id, actor);
  }

  // ==================== 6. 站内通知（毛熙正） ====================

  /** 我的通知列表（最近 50 条）。 */
  @GetMapping("/notices")
  public List<Map<String, Object>> notices(HttpServletRequest r) {
    return noticeService.inbox(require(r).getId());
  }

  /** 单条标记已读。 */
  @PostMapping("/notices/{id}/read")
  public Map<String, Boolean> mark(HttpServletRequest r, @PathVariable long id) {
    noticeService.mark(require(r).getId(), id);
    return Map.of("ok", true);
  }

  /** 全部标记已读（毛熙正）。 */
  @PostMapping("/notices/read-all")
  public Map<String, Boolean> readAll(HttpServletRequest r) {
    noticeService.markAll(require(r).getId());
    return Map.of("ok", true);
  }

  // ==================== 7. 专家申请与审核（蔡元涵） ====================

  /** 注册用户提交专家申请。 */
  @PostMapping("/expert/apply")
  @Audited("申请专家")
  public Map<String, Boolean> apply(HttpServletRequest r, @RequestBody Map<String, Object> b) {
    Accounts.Actor actor = require(r);
    if ("EXPERT".equals(actor.getRole())) {
      throw conflict("你已经是鉴定专家");
    }
    String direction = required(b.get("direction"), 60, "请选择专业方向");
    String intro = required(b.get("intro"), 600, "请填写专业经历或证明材料说明");
    int n =
        db.queryForObject(
            "select count(*) from expert_apply where user_id=? and state_code='PENDING'",
            Integer.class,
            actor.getId());
    if (n > 0) {
      throw conflict("已有一份待审核的申请");
    }
    db.update(
        "insert into expert_apply(user_id,direction,intro,state_code) values(?,?,?,'PENDING')",
        actor.getId(),
        direction,
        intro);
    return Map.of("ok", true);
  }

  /** 管理员查看专家申请列表（待审核的排前面）。 */
  @GetMapping("/admin/applies")
  public List<Map<String, Object>> applies(HttpServletRequest r) {
    require(r, "ADMIN");
    return db.queryForList(
        "select p.id,p.user_id,p.direction,p.intro,p.state_code,p.review_note,"
            + " a.display_name,date_format(p.created_at,'%Y-%m-%d %H:%i') as created"
            + " from expert_apply p join account a on a.id=p.user_id"
            + " order by case when p.state_code='PENDING' then 0 else 1 end, p.id desc limit 50");
  }

  /** 管理员审核：通过后把该账号角色改成 EXPERT（前端参数改不了角色，只能走这里）。 */
  @PostMapping("/admin/applies/{id}/review")
  @Transactional
  @Audited("专家申请审核")
  public Map<String, Boolean> reviewApply(
      HttpServletRequest r, @PathVariable long id, @RequestBody Map<String, Object> b) {
    require(r, "ADMIN");
    boolean approve = Boolean.TRUE.equals(b.get("approve"));
    String note = text(b.get("note"), 400);
    int n =
        db.update(
            "update expert_apply set state_code=?,review_note=? where id=? and state_code='PENDING'",
            approve ? "APPROVED" : "REJECTED",
            note,
            id);
    if (n != 1) {
      throw conflict("该申请已处理");
    }
    if (approve) {
      db.update(
          "update account set role_code='EXPERT' where"
              + " id=(select user_id from expert_apply where id=?) and role_code='OBSERVER'",
          id);
    }
    return Map.of("ok", true);
  }

  // ==================== 8. 统一批量删除（蔡元涵） ====================
  // 任务书“统一表格选择与批量删除规范”：服务端逐项校验角色、归属、状态，
  // 返回成功条数、失败条数与原因；有历史关联的数据用逻辑删除（deleted 标记）。

  /** 批量删除观察：本人可删自己的，管理员可删任意。 */
  @PostMapping("/observations/batch-delete")
  @Transactional
  @Audited("批量删除观察")
  public Map<String, Object> deleteObservations(
      HttpServletRequest r, @RequestBody Map<String, Object> b) {
    Accounts.Actor actor = require(r);
    List<Object> raw = rawIds(b);
    List<Map<String, Object>> results = new ArrayList<>();
    int ok = 0;
    for (Object rawId : raw) {
      String id = text(rawId, 50);
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("id", id);
      try {
        Map<String, Object> row = observations.visible(id, actor);
        if (!actor.getId().equals(row.get("owner_id")) && !"ADMIN".equals(actor.getRole())) {
          throw denied();
        }
        int n = db.update("update observation set deleted=true where id=? and deleted=false", id);
        if (n != 1) {
          throw conflict("记录不存在或已删除");
        }
        item.put("ok", true);
        ok++;
      } catch (ResponseStatusException e) {
        item.put("ok", false);
        item.put("reason", e.getReason() == null ? "处理失败" : e.getReason());
      }
      results.add(item);
    }
    return batchResult(results, ok);
  }

  /** 批量删除通知：只能删自己的（物理删除，通知没有历史价值）。 */
  @PostMapping("/notices/batch-delete")
  public Map<String, Object> deleteNotices(HttpServletRequest r, @RequestBody Map<String, Object> b) {
    return noticeService.delete(require(r).getId(), rawIds(b));
  }

  /** 批量删除账号：不能删自己、不能删最后一个有效超级管理员。 */
  @PostMapping("/admin/accounts/batch-delete")
  @Transactional
  @Audited("批量删除账号")
  public Map<String, Object> deleteAccounts(
      HttpServletRequest r, @RequestBody Map<String, Object> b) {
    Accounts.Actor admin = require(r, "ADMIN");
    List<Map<String, Object>> results = new ArrayList<>();
    int ok = 0;
    for (Object rawId : rawIds(b)) {
      String id = text(rawId, 50);
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("id", id);
      try {
        Map<String, Object> row = accountRow(id);
        if (row == null) {
          throw missing();
        }
        if (id.equals(admin.getId())) {
          throw conflict("不能删除自己的账号");
        }
        if ("ADMIN".equals(row.get("role_code")) && adminCount() <= 1) {
          throw conflict("不能删除最后一个有效的超级管理员");
        }
        int n = db.update("update account set deleted=true where id=? and deleted=false", id);
        if (n != 1) {
          throw conflict("账号不存在或已删除");
        }
        item.put("ok", true);
        ok++;
      } catch (ResponseStatusException e) {
        item.put("ok", false);
        item.put("reason", e.getReason() == null ? "处理失败" : e.getReason());
      }
      results.add(item);
    }
    return batchResult(results, ok);
  }

  /** 批量删除物种：逻辑删除，已产生的候选和观察保留。 */
  @PostMapping("/admin/species/batch-delete")
  @Transactional
  @Audited("批量删除物种")
  public Map<String, Object> deleteSpecies(
      HttpServletRequest r, @RequestBody Map<String, Object> b) {
    require(r, "ADMIN");
    List<Map<String, Object>> results = new ArrayList<>();
    int ok = 0;
    for (Object rawId : rawIds(b)) {
      String id = text(rawId, 40);
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("id", id);
      try {
        int n = db.update("update species set deleted=true where id=? and deleted=false", id);
        if (n != 1) {
          throw conflict("物种不存在或已删除");
        }
        item.put("ok", true);
        ok++;
      } catch (ResponseStatusException e) {
        item.put("ok", false);
        item.put("reason", e.getReason() == null ? "处理失败" : e.getReason());
      }
      results.add(item);
    }
    return batchResult(results, ok);
  }

  /** 解析请求里的 ids 数组（批量删除通用）。 */
  @SuppressWarnings("unchecked")
  private static List<Object> rawIds(Map<String, Object> body) {
    Object ids = body == null ? null : body.get("ids");
    if (!(ids instanceof List)) {
      throw bad("请先勾选要操作的对象");
    }
    List<Object> list = (List<Object>) ids;
    if (list.isEmpty() || list.size() > 200) {
      throw bad("每次操作 1–200 条记录");
    }
    return list;
  }

  /** 批量删除的返回格式：明细 + 成功数 + 失败数。 */
  private static Map<String, Object> batchResult(List<Map<String, Object>> results, int ok) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("results", results);
    out.put("okCount", ok);
    out.put("failCount", results.size() - ok);
    return out;
  }

  private Map<String, Object> accountRow(String id) {
    List<Map<String, Object>> rows = db.queryForList("select * from account where id=?", id);
    return rows.isEmpty() ? null : rows.get(0);
  }

  private int adminCount() {
    return db.queryForObject(
        "select count(*) from account where role_code='ADMIN' and disabled=false and deleted=false",
        Integer.class);
  }

  // ==================== 9. 物种收藏（张悦文） ====================

  /** 收藏物种：组合主键防重复，重复收藏返回“已收藏过”。 */
  @PostMapping("/favorites/{speciesId}")
  public Map<String, Boolean> addFavorite(HttpServletRequest r, @PathVariable String speciesId) {
    Accounts.Actor actor = require(r);
    if (store.species(speciesId) == null) {
      throw missing();
    }
    try {
      db.update("insert into favorite(user_id,species_id) values(?,?)", actor.getId(), speciesId);
    } catch (DuplicateKeyException e) {
      throw conflict("已收藏过");
    }
    return Map.of("ok", true);
  }

  /** 取消收藏。 */
  @DeleteMapping("/favorites/{speciesId}")
  public Map<String, Boolean> removeFavorite(HttpServletRequest r, @PathVariable String speciesId) {
    Accounts.Actor actor = require(r);
    db.update("delete from favorite where user_id=? and species_id=?", actor.getId(), speciesId);
    return Map.of("ok", true);
  }

  /** 我的收藏列表（联表取物种卡片信息）。 */
  @GetMapping("/favorites")
  public List<Map<String, Object>> favorites(HttpServletRequest r) {
    Accounts.Actor actor = require(r);
    return db.queryForList(
        "select s.id,s.cn,s.latin,s.kind,s.photo,"
            + " date_format(f.created_at,'%Y-%m-%d %H:%i') as created"
            + " from favorite f join species s on s.id=f.species_id"
            + " where f.user_id=? and s.deleted=false order by f.created_at desc",
        actor.getId());
  }

  // ==================== 10. 智能问答（岳家齐） ====================
  // 任务书允许“关键词匹配与模板生成”实现问答，但要求：找不到答案要提示知识范围，
  // 引用必须指向真实存在的条目，模拟模式要标明，不把模板回答伪装成检索结论。

  /** 提问：加载问答知识库做关键词匹配，取命中最多的答案，历史入库。 */
  @PostMapping("/chat")
  public Map<String, Object> chat(HttpServletRequest r, @RequestBody Map<String, Object> body) {
    Accounts.Actor actor = require(r);
    String question = required(body == null ? null : body.get("question"), 200, "请输入问题");
    question = question.trim();

    // 1. 读问答知识库（20 组样例，覆盖物种认识/影像采集/观察记录/平台操作）
    List<Map<String, Object>> qaList;
    try (InputStream in = new ClassPathResource("chat-qa.json").getInputStream()) {
      qaList = new ObjectMapper().readValue(in, new TypeReference<List<Map<String, Object>>>() {});
    } catch (IOException e) {
      throw new IllegalStateException("读取问答知识库失败", e);
    }

    // 2. 关键词匹配：命中关键词最多的那一条获胜
    Map<String, Object> best = null;
    int maxMatches = 0;
    for (Map<String, Object> item : qaList) {
      Object rawKeywords = item.get("keywords");
      if (!(rawKeywords instanceof List)) {
        continue;
      }
      int matches = 0;
      for (Object keyword : (List<?>) rawKeywords) {
        if (keyword != null && !keyword.toString().isBlank() && question.contains(keyword.toString())) {
          matches++;
        }
      }
      if (matches > maxMatches) {
        maxMatches = matches;
        best = item;
      }
    }

    // 3. 生成答案：命中附来源；没命中提示知识范围并引导图鉴/专家
    String answer;
    String mode;
    String ref;
    if (best != null) {
      ref = String.valueOf(best.get("ref"));
      answer = best.get("answer") + "（来源：" + ref + "）";
      mode = "KEYWORD";
    } else {
      answer = "抱歉，这个问题超出我目前的知识范围。你可以到物种图鉴搜索，或提交给专家解答。";
      ref = "";
      mode = "OUT_OF_SCOPE";
    }

    // 4. 保存问答历史
    db.update(
        "insert into chat_message(user_id,question,answer,mode) values(?,?,?,?)",
        actor.getId(),
        question,
        answer,
        mode);

    Map<String, Object> result = new LinkedHashMap<>();
    result.put("answer", answer);
    result.put("mode", mode);
    result.put("ref", ref);
    return result;
  }

  /** 我的问答历史（最近 20 条）。 */
  @GetMapping("/chat/history")
  public List<Map<String, Object>> chatHistory(HttpServletRequest r) {
    Accounts.Actor actor = require(r);
    return db.queryForList(
        "select id,question,answer,mode,"
            + " date_format(created_at,'%Y-%m-%d %H:%i:%s') as created_at"
            + " from chat_message where user_id=? order by created_at desc,id desc limit 20",
        actor.getId());
  }

  /**
   * 岳家齐：智能问答「继续请教专家」转接。
   *
   * <p>把当前问答（原问题 + 系统回答 + 用户补充说明）写成一条专家问题，状态 OPEN（待分配），
   * 复用 expert_question 表与 CommunityApi 同一套专家问答状态机，不单独建新表。
   *
   * <p>接口地址：POST /api/chat/to-expert
   * 入参（JSON）：question 原问题（必填，≤500）；answer 系统回答（可空，≤2000）；note 补充说明（可空，≤1000）。
   */
  @PostMapping("/chat/to-expert")
  @Audited("问答转专家")
  public Map<String, Object> chatToExpert(HttpServletRequest r, @RequestBody Map<String, Object> body) {
    // 1. 登录校验：未登录直接拦截。前端按钮只是体验层，服务端这里是真正的权限闸门。
    Accounts.Actor actor = require(r);

    // 2. 取参数：原问题必填；系统回答、补充说明允许为空（text 空串不报错）。
    String question = required(body.get("question"), 500, "问题不能为空");
    String answer = text(body.get("answer"), 2000);
    String note = text(body.get("note"), 1000);

    // 3. 组装标题：直接用原问题，超长截断到 expert_question.title 的上限 200 字。
    String title = question.length() > 200 ? question.substring(0, 200) : question;

    // 4. 组装专家问题背景：带上问答上下文，方便专家看到系统之前是怎么答的。
    StringBuilder sb = new StringBuilder();
    sb.append("【来自智能问答】\n");
    sb.append("问题：").append(question).append("\n");
    if (!answer.isBlank()) {
      sb.append("系统回答：").append(answer).append("\n");
    }
    if (!note.isBlank()) {
      sb.append("我的补充：").append(note);
    }
    String content = sb.toString();
    if (content.length() > 2000) {
      content = content.substring(0, 2000); // 对照 expert_question.body 的长度上限
    }

    // 5. 生成主键并落库：state_code 固定 OPEN（待分配），public_flag 走表默认 FALSE（不公开）。
    String id = UUID.randomUUID().toString();
    db.update(
        "insert into expert_question(id, asker_id, title, body, state_code) values(?,?,?,?, 'OPEN')",
        id,
        actor.getId(),
        title,
        content);

    Map<String, Object> result = new LinkedHashMap<>();
    result.put("id", id);
    return result;
  }

  // ==================== 11. 账号管理（蔡元涵） ====================

  /** 账号列表：支持关键词、角色、状态、单位筛选 + 分页（每页 20 条），并返回统计卡片数据。 */
  @GetMapping("/admin/accounts")
  public Map<String, Object> accountsAdmin(
      HttpServletRequest r,
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "") String role,
      @RequestParam(defaultValue = "") String status,
      @RequestParam(defaultValue = "") String org,
      @RequestParam(defaultValue = "0") int offset) {
    require(r, "ADMIN");
    String query = text(q, 50);
    String roleFilter =
        Set.of("OBSERVER", "EXPERT", "RANGER", "MANAGER", "ADMIN").contains(role) ? role : "";
    String statusFilter = Set.of("active", "disabled", "deleted").contains(status) ? status : "";
    String orgFilter = text(org, 50);

    StringBuilder where = new StringBuilder(" where 1=1");
    List<Object> args = new ArrayList<>();
    if (!query.isBlank()) {
      where.append(" and (a.username like ? or a.display_name like ?)");
      args.add("%" + query + "%");
      args.add("%" + query + "%");
    }
    if (!roleFilter.isBlank()) {
      where.append(" and a.role_code=?");
      args.add(roleFilter);
    }
    if ("active".equals(statusFilter)) {
      where.append(" and a.deleted=false and a.disabled=false");
    } else if ("disabled".equals(statusFilter)) {
      where.append(" and a.deleted=false and a.disabled=true");
    } else if ("deleted".equals(statusFilter)) {
      where.append(" and a.deleted=true");
    }
    if (!orgFilter.isBlank()) {
      where.append(" and a.org_code=?");
      args.add(orgFilter);
    }

    int total =
        db.queryForObject(
            "select count(*) from account a" + where, Integer.class, args.toArray());
    int pages = Math.max(1, (total + 19) / 20);
    int start = Math.max(0, offset);
    if (start >= pages * 20) {
      start = (pages - 1) * 20;
    }
    List<Object> pageArgs = new ArrayList<>(args);
    pageArgs.add(start);
    List<Map<String, Object>> items =
        db.queryForList(
            "select a.id,a.username,a.display_name,a.role_code,a.org_code,a.disabled,a.deleted,"
                + " left(a.display_name,1) as initial,"
                + " date_format(a.created_at,'%Y-%m-%d %H:%i') as created,"
                + " coalesce(u.name,a.org_code) as org_name"
                + " from account a left join unit u on u.org_code=a.org_code"
                + where
                + " order by a.deleted,a.disabled desc,a.id limit 20 offset ?",
            pageArgs.toArray());

    Map<String, Object> stats = new LinkedHashMap<>();
    stats.put("all", db.queryForObject("select count(*) from account", Integer.class));
    stats.put(
        "active",
        db.queryForObject(
            "select count(*) from account where deleted=false and disabled=false", Integer.class));
    stats.put(
        "disabled",
        db.queryForObject(
            "select count(*) from account where deleted=false and disabled=true", Integer.class));
    stats.put(
        "deleted",
        db.queryForObject("select count(*) from account where deleted=true", Integer.class));
    stats.put(
        "pendingApply",
        db.queryForObject(
            "select count(*) from expert_apply where state_code='PENDING'", Integer.class));
    stats.put(
        "roles",
        db.queryForList(
            "select role_code,count(*) as qty from account where deleted=false"
                + " group by role_code order by role_code"));
    List<Map<String, Object>> orgs =
        db.queryForList(
            "select org_code,name as org_name from unit where deleted=false order by org_code");

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("items", items);
    out.put("total", total);
    out.put("offset", start);
    out.put("page", start / 20 + 1);
    out.put("pages", pages);
    out.put("stats", stats);
    out.put("orgs", orgs);
    return out;
  }

  /** 账号停用 / 恢复：停用后 SessionGuard 会把该账号的在线会话踢下线。 */
  @PostMapping("/admin/accounts/{id}/toggle")
  @Transactional
  @Audited("账号停用调整")
  public Map<String, Boolean> toggleAccount(
      HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> b) {
    Accounts.Actor admin = require(r, "ADMIN");
    boolean disable = Boolean.TRUE.equals(b.get("disabled"));
    Map<String, Object> row = accountRow(id);
    if (row == null) {
      throw missing();
    }
    if (id.equals(admin.getId()) && disable) {
      throw conflict("不能停用自己的账号");
    }
    if ("ADMIN".equals(row.get("role_code")) && disable && adminCount() <= 1) {
      throw conflict("不能停用最后一个有效的超级管理员");
    }
    db.update("update account set disabled=? where id=?", disable, id);
    return Map.of("ok", true);
  }

  /** 角色授权（增加/删除权限）：管理员调整账号角色，不能改自己、不能降级最后一个有效超级管理员。 */
  @PostMapping("/admin/accounts/{id}/role")
  @Transactional
  @Audited("角色授权")
  public Map<String, Boolean> changeRole(
      HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> b) {
    Accounts.Actor admin = require(r, "ADMIN");
    String roleCode = text(b.get("roleCode"), 20);
    if (!Set.of("OBSERVER", "EXPERT", "RANGER", "MANAGER", "ADMIN").contains(roleCode)) {
      throw bad("未知的角色");
    }
    Map<String, Object> row = accountRow(id);
    if (row == null || Accounts.truthy(row.get("deleted"))) {
      throw missing();
    }
    if (id.equals(admin.getId()) && !"ADMIN".equals(roleCode)) {
      throw conflict("不能调整自己的角色");
    }
    if ("ADMIN".equals(row.get("role_code")) && !"ADMIN".equals(roleCode) && adminCount() <= 1) {
      throw conflict("不能降级最后一个有效超级管理员");
    }
    db.update("update account set role_code=? where id=?", roleCode, id);
    return Map.of("ok", true);
  }

  /** 编辑账号资料（登录名、姓名、所属单位）：管理员修改，含格式、唯一性与单位有效性校验。 */
  @PostMapping("/admin/accounts/{id}/update")
  @Transactional
  @Audited("修改账号资料")
  public Map<String, Boolean> updateAccount(
      HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> b) {
    Accounts.Actor admin = require(r, "ADMIN");
    Map<String, Object> row = accountRow(id);
    if (row == null || Accounts.truthy(row.get("deleted"))) {
      throw missing();
    }
    String username = text(b.get("username"), 32);
    if (!username.matches("[A-Za-z0-9_]{3,32}")) {
      throw bad("账号可用 3–32 位字母、数字或下划线");
    }
    String name = required(b.get("displayName"), 80, "请填写显示姓名");
    String org = text(b.get("orgCode"), 50);
    int unitOk =
        db.queryForObject(
            "select count(*) from unit where org_code=? and deleted=false",
            Integer.class,
            org);
    if (unitOk != 1) {
      throw bad("请选择有效的所属单位");
    }
    try {
      int n =
          db.update(
              "update account set username=?,display_name=?,org_code=? where id=? and deleted=false",
              username,
              name,
              org,
              id);
      if (n != 1) {
        throw conflict("账号不存在或已删除");
      }
    } catch (org.springframework.dao.DuplicateKeyException e) {
      throw conflict("这个账号已被使用");
    }
    // 修改的是当前登录管理员自己时，同步刷新 Session 中的用户信息
    if (id.equals(admin.getId())) {
      jakarta.servlet.http.HttpSession session = r.getSession(false);
      if (session != null) {
        session.setAttribute(
            "actor",
            new Accounts.Actor(admin.getId(), username, name, admin.getRole(), org));
      }
    }
    return Map.of("ok", true);
  }

  // ==================== 10. 数据库浏览与概览（蔡元涵） ====================

  /** 数据库浏览：管理员实时查看任意表（每页 50 行，可翻页看全表；BLOB 只显示字节数）。 */
  @GetMapping("/admin/db")
  public Map<String, Object> dbView(
      HttpServletRequest r, @RequestParam(defaultValue = "account") String table,
      @RequestParam(defaultValue = "0") int offset) {
    require(r, "ADMIN");
    List<String> tables = new ArrayList<>();
    for (Map<String, Object> t : db.queryForList("show tables")) {
      tables.add(String.valueOf(t.values().iterator().next()));
    }
    String name = table.toLowerCase().replaceAll("[^a-z0-9_]", "");
    if (name.isBlank() || !tables.contains(name)) {
      name = "account"; // 表名不合法时退回默认表，防止 SQL 注入
    }
    int start = Math.max(0, offset);
    int total = db.queryForObject("select count(*) from " + name, Integer.class);
    List<Map<String, Object>> rows =
        db.queryForList("select * from " + name + " limit ? offset ?", 50, start);
    for (Map<String, Object> row : rows) {
      for (Map.Entry<String, Object> entry : row.entrySet()) {
        if (entry.getValue() instanceof byte[]) {
          byte[] bytes = (byte[]) entry.getValue();
          entry.setValue("BLOB（" + bytes.length + " 字节）");
        }
      }
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("tables", tables);
    out.put("name", name);
    out.put("rows", rows);
    out.put("total", total);
    out.put("offset", start);
    out.put(
        "time",
        db.queryForObject(
            "select date_format(current_timestamp,'%Y-%m-%d %H:%i:%s')", String.class));
    return out;
  }

  /**
   * 管理员概览：全部统计由后端 SQL 聚合产生（任务书要求），
   * 前端拿这些数据画统计卡片、环形图、柱状图、折线图和点位地图。
   * 支持按物种类别 / 单位 / 作业区 / 最近 N 天筛选，图表与明细用同一套条件（任务书 3(3)）。
   */
  @GetMapping("/admin")
  public Map<String, Object> admin(
      HttpServletRequest r,
      @RequestParam(defaultValue = "") String kind,
      @RequestParam(defaultValue = "") String org,
      @RequestParam(defaultValue = "") String area,
      @RequestParam(defaultValue = "30") int days) {
    require(r, "ADMIN");
    // 校验并拼出筛选条件（只接受白名单值，防 SQL 注入）
    String kindFilter = Set.of("动物", "植物").contains(kind) ? kind : "";
    String orgFilter = text(org, 50);
    String areaFilter = text(area, 50);
    int dayCount = Math.max(1, Math.min(365, days));

    // 观察记录筛选条件（物种类别按 sample_id 关联的 species.kind 过滤）
    StringBuilder obsWhere = new StringBuilder(" where o.deleted=false");
    List<Object> obsArgs = new ArrayList<>();
    if (!kindFilter.isBlank()) {
      obsWhere.append(" and o.sample_id in (select id from species where kind=?)");
      obsArgs.add(kindFilter);
    }
    if (!orgFilter.isBlank()) {
      obsWhere.append(" and o.owner_id in (select id from account where org_code=?)");
      obsArgs.add(orgFilter);
    }
    obsWhere.append(" and o.created_at >= date_sub(now(), interval ? day)");
    obsArgs.add(dayCount);

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("species", db.queryForObject("select count(*) from species where deleted=false", Integer.class));
    out.put(
        "animals",
        db.queryForObject("select count(*) from species where kind='动物' and deleted=false", Integer.class));
    out.put(
        "plants",
        db.queryForObject("select count(*) from species where kind='植物' and deleted=false", Integer.class));
    out.put("records", countObs(obsWhere, obsArgs));
    out.put("pending", countObs(new StringBuilder(obsWhere).append(" and o.state_code='PENDING'"), obsArgs));
    out.put(
        "accounts",
        db.queryForObject("select count(*) from account where deleted=false", Integer.class));
    // 作业区 / 计划点 / 单位 / 社区 / 专家问题 / 样本（任务书 3(3) 统计口径）
    out.put("areaCount", db.queryForObject("select count(*) from work_area where deleted=false", Integer.class));
    out.put(
        "pointCount",
        db.queryForObject(
            "select count(*) from field_point p join field_task t on t.id=p.task_id where t.deleted=false",
            Integer.class));
    out.put("unitCount", db.queryForObject("select count(*) from unit where deleted=false", Integer.class));
    out.put(
        "postCount",
        db.queryForObject("select count(*) from post where state_code='PUBLISHED' and deleted=false", Integer.class));
    out.put(
        "questionCount",
        db.queryForObject("select count(*) from expert_question where deleted=false", Integer.class));
    out.put(
        "sampleCount",
        db.queryForObject("select count(*) from species_sample where deleted=false", Integer.class));
    out.put(
        "samplesPending",
        db.queryForObject(
            "select count(*) from species_sample where species_id is null and deleted=false",
            Integer.class));
    // 任务数（受作业区/单位筛选）
    out.put("tasks", countTasks(areaFilter, orgFilter));
    // 观察状态分布（柱状图，同一套筛选）
    out.put(
        "statuses",
        db.queryForList(
            "select o.state_code,count(*) as qty from observation o" + obsWhere
                + " group by o.state_code order by qty desc",
            obsArgs.toArray()));
    // 任务状态分布
    out.put("taskStatuses", taskStatuses(areaFilter, orgFilter));
    // 近 N 天新增观察（折线图，同一套筛选）
    out.put(
        "trend",
        db.queryForList(
            "select date_format(o.created_at,'%Y-%m-%d') as ds,count(*) as qty from observation o" + obsWhere
                + " group by date_format(o.created_at,'%Y-%m-%d') order by 1",
            obsArgs.toArray()));
    // 各物种样本数（图像 / 音频，没有样本的物种显示 0——任务书要求）
    out.put(
        "speciesSamples",
        db.queryForList(
            "select s.id,s.cn,s.kind,"
                + " sum(case when sp.media_type='IMAGE' then 1 else 0 end) as img,"
                + " sum(case when sp.media_type='AUDIO' then 1 else 0 end) as aud"
                + " from species s left join species_sample sp on sp.species_id=s.id and sp.deleted=false"
                + " where s.deleted=false group by s.id,s.cn,s.kind order by s.kind,s.cn"));
    // 作业区（任务）列表（地图联动用）
    out.put(
        "areas",
        db.queryForList(
            "select t.id as task_id,t.title,t.area_name,t.state_code,"
                + " (select count(*) from field_point p where p.task_id=t.id) as point_count,"
                + " (select count(*) from field_visit v join field_point p2 on p2.id=v.point_id"
                + "  where p2.task_id=t.id) as visit_count"
                + " from field_task t where t.deleted=false"
                + (areaFilter.isBlank() ? "" : " and t.area_id='" + areaFilter.replace("'", "") + "'")
                + " order by t.created_at desc"));
    // 作业区边界（概览地图上画多边形，点击进入该作业区的筛选视图）
    out.put(
        "areaShapes",
        db.queryForList(
            "select id,name,center_lat,center_lng,boundary_json from work_area where deleted=false"));
    // 所有计划点坐标（画地图用）
    out.put(
        "points",
        db.queryForList(
            "select p.id,p.label,p.lat,p.lng,p.task_id,v.source_type,v.result_code"
                + " from field_point p join field_task t on t.id=p.task_id"
                + " left join field_visit v on v.point_id=p.id"
                + " where t.deleted=false"
                + (areaFilter.isBlank() ? "" : " and t.area_id='" + areaFilter.replace("'", "") + "'")
                + (orgFilter.isBlank() ? "" : " and t.org_code='" + orgFilter.replace("'", "") + "'")
                + " order by p.task_id,p.ord"));
    // 观察记录地理分布（有坐标的观察画在地图上）
    out.put(
        "obsPoints",
        db.queryForList(
            "select o.id,o.lat,o.lng,o.note,a.display_name as owner_name,s.cn as species_cn"
                + " from observation o join account a on a.id=o.owner_id"
                + " left join species s on s.id=o.sample_id"
                + " where o.deleted=false and o.lat is not null and o.lng is not null"));
    // 最近 10 条观察（明细表，同一套筛选）
    out.put(
        "recent",
        db.queryForList(
            "select o.id,o.state_code,o.uncertain,a.display_name as owner_name,"
                + " (select s.cn from candidate c join species s on s.id=c.species_id"
                + "  where c.observation_id=o.id and c.rank_no=1) as first_name,"
                + " date_format(o.created_at,'%Y-%m-%d %H:%i') as created"
                + " from observation o join account a on a.id=o.owner_id" + obsWhere
                + " order by o.created_at desc limit 10",
            obsArgs.toArray()));
    // 统计时间（任务书要求显示）
    out.put(
        "statTime",
        db.queryForObject("select date_format(current_timestamp,'%Y-%m-%d %H:%i')", String.class));
    // 最近操作日志
    out.put(
        "logs",
        db.queryForList(
            "select who,action_name,date_format(created_at,'%m-%d %H:%i') as created from"
                + " operation_log order by id desc limit 30"));
    return out;
  }

  /** 观察计数（复用筛选条件）。 */
  private int countObs(StringBuilder where, List<Object> args) {
    return db.queryForObject(
        "select count(*) from observation o" + where, Integer.class, args.toArray());
  }

  /** 任务计数（作业区/单位筛选）。 */
  private int countTasks(String area, String org) {
    StringBuilder sql = new StringBuilder("select count(*) from field_task where deleted=false");
    if (!area.isBlank()) {
      sql.append(" and area_id=?");
    }
    if (!org.isBlank()) {
      sql.append(" and org_code=?");
    }
    List<Object> args = new ArrayList<>();
    if (!area.isBlank()) {
      args.add(area);
    }
    if (!org.isBlank()) {
      args.add(org);
    }
    return db.queryForObject(sql.toString(), Integer.class, args.toArray());
  }

  /** 任务状态分布（作业区/单位筛选）。 */
  private List<Map<String, Object>> taskStatuses(String area, String org) {
    StringBuilder sql =
        new StringBuilder("select state_code,count(*) as qty from field_task where deleted=false");
    if (!area.isBlank()) {
      sql.append(" and area_id=?");
    }
    if (!org.isBlank()) {
      sql.append(" and org_code=?");
    }
    sql.append(" group by state_code");
    List<Object> args = new ArrayList<>();
    if (!area.isBlank()) {
      args.add(area);
    }
    if (!org.isBlank()) {
      args.add(org);
    }
    return db.queryForList(sql.toString(), args.toArray());
  }
}
