package cn.senzhi;

import static cn.senzhi.Accounts.*;

import cn.senzhi.store.NatureMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.io.IOException;

@RestController
@RequestMapping("/api")
public class NatureApi {
  private final JdbcTemplate db;
  private final NatureMapper store;
  private final Accounts accounts;
  private final PhotoService photos;
  private final ClipClassifier clip;
  private final ObservationService observations;

  public NatureApi(
      JdbcTemplate db,
      NatureMapper store,
      Accounts accounts,
      PhotoService photos,
      ClipClassifier clip,
      ObservationService observations) {
    this.db = db;
    this.store = store;
    this.accounts = accounts;
    this.photos = photos;
    this.clip = clip;
    this.observations = observations;
  }
  @PostMapping("/chat")
  public Map<String, Object> chat(
          HttpServletRequest r,
          @RequestBody Map<String, Object> body) {

    // 1. 验证用户是否登录
    var a = require(r);

    // 2. 获取并检查用户问题
    Object rawQuestion = body == null ? null : body.get("question");

    if (rawQuestion == null) {
      throw bad("请输入问题");
    }

    String question = rawQuestion.toString().trim();

    if (question.isBlank()) {
      throw bad("请输入问题");
    }

    if (question.length() > 200) {
      throw bad("问题不能超过200字");
    }

    // 3. 读取 chat-qa.json
    ObjectMapper mapper = new ObjectMapper();

    List<Map<String, Object>> qaList;

    try (InputStream in =
                 getClass().getClassLoader().getResourceAsStream("chat-qa.json")) {

      if (in == null) {
        throw new IllegalStateException("找不到 chat-qa.json");
      }

      qaList = mapper.readValue(
              in,
              new TypeReference<List<Map<String, Object>>>() {}
      );

    } catch (IOException e) {
      throw new IllegalStateException("读取问答知识库失败", e);
    }

    // 4. 关键词匹配
    Map<String, Object> best = null;
    int maxMatches = 0;

    for (Map<String, Object> item : qaList) {

      Object rawKeywords = item.get("keywords");

      if (!(rawKeywords instanceof List<?> keywords)) {
        continue;
      }

      int matches = 0;

      for (Object keyword : keywords) {
        if (keyword != null
                && !keyword.toString().isBlank()
                && question.contains(keyword.toString())) {
          matches++;
        }
      }

      // 取命中关键词最多的一条
      if (matches > maxMatches) {
        maxMatches = matches;
        best = item;
      }
    }

    // 5. 生成答案
    String answer;
    String mode;
    String ref;

    if (best != null) {

      answer = String.valueOf(best.get("answer"));
      ref = String.valueOf(best.get("ref"));

      answer += "（来源：" + ref + "）";

      mode = "KEYWORD";

    } else {

      answer = "抱歉，这个问题超出我目前的知识范围。"
              + "你可以到物种图鉴搜索，或提交给专家解答。";

      mode = "OUT_OF_SCOPE";
      ref = "";
    }

    // 6. 保存问答记录
    db.update(
            "insert into chat_message(user_id,question,answer,mode)"
                    + " values(?,?,?,?)",
            a.id(),
            question,
            answer,
            mode
    );

    // 7. 返回结果
    Map<String, Object> result = new LinkedHashMap<>();

    result.put("answer", answer);
    result.put("mode", mode);
    result.put("ref", ref);

    return result;
  }
  @GetMapping("/chat/history")
  public List<Map<String, Object>> chatHistory(HttpServletRequest r) {

    // 验证登录
    var a = require(r);

    // 查询当前用户最近20条问答记录
    return db.queryForList(
            "select id,question,answer,mode,"
                    + "formatdatetime(created_at,'yyyy-MM-dd HH:mm:ss') as created_at "
                    + "from chat_message "
                    + "where user_id=? "
                    + "order by created_at desc,id desc "
                    + "limit 20",
            a.id()
    );
  }
  @GetMapping("/bootstrap")
  public Map<String, Object> bootstrap(HttpServletRequest r) {
    var a = current(r);
    var out = new LinkedHashMap<String, Object>();
    out.put("user", a);
    out.put("model", ClipClassifier.NAME);
    out.put("species", db.queryForObject("select count(*) from species", Integer.class));
    out.put(
        "animals",
        db.queryForObject("select count(*) from species where kind='动物'", Integer.class));
    if (a != null) {
      out.put(
          "mine",
          db.queryForObject(
              "select count(*) from observation where owner_id=? and deleted=false",
              Integer.class,
              a.id()));
      out.put(
          "unread",
          db.queryForObject(
              "select count(*) from notice where recipient=? and is_read=false",
              Integer.class,
              a.id()));
    }
    return out;
  }

  @PostMapping("/session/login")
  public Actor login(HttpServletRequest r, @RequestBody Map<String, Object> body) {
    return accounts.login(r, text(body.get("username"), 50), text(body.get("password"), 100));
  }

  @PostMapping("/session/register")
  public Actor register(HttpServletRequest r, @RequestBody Map<String, Object> b) {
    String user = text(b.get("username"), 32),
        name = required(b.get("name"), 64, "请填写显示姓名"),
        pass = text(b.get("password"), 100);
    accounts.register(user, name, pass);
    return accounts.login(r, user, pass);
  }

  @PostMapping("/session/logout")
  public Map<String, Boolean> logout(HttpServletRequest r) {
    var s = r.getSession(false);
    if (s != null) s.invalidate();
    return Map.of("ok", true);
  }

  @GetMapping("/species")
  public List<?> species(
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "") String kind,
      @RequestParam(defaultValue = "") String taxon,
      @RequestParam(defaultValue = "50") int limit,
      @RequestParam(defaultValue = "0") int offset) {
    int page = Math.max(1, Math.min(80, limit)), start = Math.max(0, offset);
    String node = text(taxon, 50);
    if (!node.isBlank())
      return db.queryForList(
          """
          WITH RECURSIVE sub(id) AS (
            SELECT id FROM taxon WHERE id=?
            UNION ALL
            SELECT t.id FROM taxon t JOIN sub s ON t.parent_id=s.id
          )
          SELECT * FROM species WHERE taxon_id IN (SELECT id FROM sub) AND deleted=false ORDER BY id LIMIT ? OFFSET ?
          """,
          node,
          page,
          start);
    return store.catalog(text(kind, 10), text(q, 100), page, start);
  }

  @GetMapping("/species/{id}")
  public Map<String, Object> speciesOne(@PathVariable String id) {
    var item = store.species(id);
    if (item == null) throw missing();
    return item;
  }

  @GetMapping("/taxon")
  public List<Map<String, Object>> taxon() {
    var rows = db.queryForList("select id,parent_id,name,latin,rank_code,ord from taxon order by ord");
    var byId = new HashMap<String, Map<String, Object>>();
    List<Map<String, Object>> roots = new ArrayList<>();
    for (var r : rows) {
      var node = new LinkedHashMap<String, Object>();
      node.put("id", r.get("id"));
      node.put("parent", r.get("parent_id"));
      node.put("name", r.get("name"));
      node.put("latin", r.get("latin"));
      node.put("rank", r.get("rank_code"));
      node.put("count", 0);
      node.put("children", new ArrayList<Map<String, Object>>());
      byId.put((String) r.get("id"), node);
    }
    for (var s : db.queryForList("select taxon_id from species where taxon_id is not null")) {
      String cur = (String) s.get("taxon_id");
      while (cur != null) {
        var node = byId.get(cur);
        if (node == null) break;
        node.put("count", (Integer) node.get("count") + 1);
        cur = (String) node.get("parent");
      }
    }
    for (var node : byId.values()) {
      Object parent = node.get("parent");
      node.remove("parent");
      if (parent == null) roots.add(node);
      else {
        @SuppressWarnings("unchecked")
        var kids = (List<Map<String, Object>>) byId.get(parent).get("children");
        kids.add(node);
      }
    }
    roots.sort(Comparator.comparing(n -> (String) n.get("id")));
    return roots;
  }

  @PostMapping("/try")
  public Map<String, Object> trial(
      @RequestParam(required = false) MultipartFile file,
      @RequestParam(required = false) String sample) {
    var photo = photos.read(file, sample);
    var result = clip.predict(photo.pixels());
    var out = new LinkedHashMap<String, Object>();
    out.put("model", ClipClassifier.NAME);
    out.put("uncertain", result.uncertain());
    out.put("trial", true);
    var candidates = new ArrayList<Map<String, Object>>();
    for (var c : result.candidates()) {
      var s = store.species(c.id());
      if (s == null) continue;
      var m = new LinkedHashMap<String, Object>(s);
      m.put("similarity", c.similarity());
      candidates.add(m);
    }
    out.put("candidates", candidates);
    return out;
  }

  @PostMapping("/expert/apply")
  @Audited("申请专家")
  public Map<String, Boolean> apply(HttpServletRequest r, @RequestBody Map<String, Object> b) {
    var a = require(r);
    if ("EXPERT".equals(a.role())) throw conflict("你已经是鉴定专家");
    String direction = required(b.get("direction"), 60, "请选择专业方向");
    String intro = required(b.get("intro"), 600, "请填写专业经历或证明材料说明");
    int n =
        db.queryForObject(
            "select count(*) from expert_apply where user_id=? and state_code='PENDING'",
            Integer.class,
            a.id());
    if (n > 0) throw conflict("已有一份待审核的申请");
    db.update(
        "insert into expert_apply(user_id,direction,intro,state_code) values(?,?,?,'PENDING')",
        a.id(),
        direction,
        intro);
    return Map.of("ok", true);
  }

  @GetMapping("/admin/applies")
  public List<?> applies(HttpServletRequest r) {
    require(r, "ADMIN");
    return db.queryForList(
        "select p.id,p.user_id,p.direction,p.intro,p.state_code,p.review_note,"
            + " a.display_name,formatdatetime(p.created_at,'yyyy-MM-dd HH:mm') as created"
            + " from expert_apply p join account a on a.id=p.user_id"
            + " order by case when p.state_code='PENDING' then 0 else 1 end, p.id desc limit 50");
  }

  @GetMapping("/admin/db")
  public Map<String, Object> dbView(
      HttpServletRequest r, @RequestParam(defaultValue = "account") String table) {
    require(r, "ADMIN");
    var tables = new ArrayList<String>();
    for (var t : db.queryForList("show tables")) tables.add(String.valueOf(t.values().iterator().next()));
    String name = table.toLowerCase().replaceAll("[^a-z0-9_]", "");
    if (name.isBlank() || !tables.contains(name)) name = "account";
    var rows = db.queryForList("select * from " + name + " limit 100");
    for (var row : rows)
      for (var entry : row.entrySet())
        if (entry.getValue() instanceof byte[] bytes)
          entry.setValue("BLOB（" + bytes.length + " 字节）");
    return Map.of(
        "tables",
        tables,
        "name",
        name,
        "rows",
        rows,
        "time",
        db.queryForObject("select formatdatetime(current_timestamp,'yyyy-MM-dd HH:mm:ss')", String.class));
  }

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
    if (n != 1) throw conflict("该申请已处理");
    if (approve)
      db.update(
          "update account set role_code='EXPERT' where"
              + " id=(select user_id from expert_apply where id=?) and role_code='OBSERVER'",
          id);
    return Map.of("ok", true);
  }

  @PostMapping("/observations/batch-delete")
  @Transactional
  @Audited("批量删除观察")
  public Map<String, Object> deleteObservations(
      HttpServletRequest r, @RequestBody Map<String, Object> b) {
    var a = require(r);
    List<Object> raw = rawIds(b);
    var results = new ArrayList<Map<String, Object>>();
    int ok = 0;
    for (Object rawId : raw) {
      String id = text(rawId, 50);
      var item = new LinkedHashMap<String, Object>();
      item.put("id", id);
      try {
        var row = observations.visible(id, a);
        if (!a.id().equals(row.get("owner_id")) && !"ADMIN".equals(a.role())) throw denied();
        int n = db.update("update observation set deleted=true where id=? and deleted=false", id);
        if (n != 1) throw conflict("记录不存在或已删除");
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

  @PostMapping("/notices/batch-delete")
  @Audited("批量删除通知")
  public Map<String, Object> deleteNotices(HttpServletRequest r, @RequestBody Map<String, Object> b) {
    var a = require(r);
    var results = new ArrayList<Map<String, Object>>();
    int ok = 0;
    for (Object rawId : rawIds(b)) {
      String id = text(rawId, 20);
      var item = new LinkedHashMap<String, Object>();
      item.put("id", id);
      try {
        int n =
            db.update(
                "delete from notice where id=? and recipient=?",
                Long.parseLong(id),
                a.id());
        if (n != 1) throw missing();
        item.put("ok", true);
        ok++;
      } catch (RuntimeException e) {
        item.put("ok", false);
        item.put("reason", e instanceof ResponseStatusException && e.getMessage() != null ? e.getMessage() : "删除失败");
      }
      results.add(item);
    }
    return batchResult(results, ok);
  }

  @GetMapping("/admin/accounts")
  public Map<String, Object> accountsAdmin(
      HttpServletRequest r,
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "0") int offset) {
    require(r, "ADMIN");
    String query = text(q, 50);
    int start = Math.max(0, offset);
    var items =
        query.isBlank()
            ? db.queryForList(
                "select id,username,display_name,role_code,org_code,disabled,deleted,"
                    + " formatdatetime(created_at,'yyyy-MM-dd HH:mm') as created"
                    + " from account order by deleted,disabled desc,id limit 20 offset ?",
                start)
            : db.queryForList(
                "select id,username,display_name,role_code,org_code,disabled,deleted,"
                    + " formatdatetime(created_at,'yyyy-MM-dd HH:mm') as created"
                    + " from account where username like ? or display_name like ?"
                    + " order by deleted,disabled desc,id limit 20 offset ?",
                "%" + query + "%",
                "%" + query + "%",
                start);
    int total =
        db.queryForObject(
            query.isBlank()
                ? "select count(*) from account"
                : "select count(*) from account where username like ? or display_name like ?",
            Integer.class,
            query.isBlank() ? new Object[0] : new Object[] {"%" + query + "%", "%" + query + "%"});
    return Map.of("items", items, "total", total, "offset", start);
  }

  @PostMapping("/admin/accounts/{id}/toggle")
  @Transactional
  @Audited("账号停用调整")
  public Map<String, Boolean> toggleAccount(
      HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> b) {
    var admin = require(r, "ADMIN");
    boolean disable = Boolean.TRUE.equals(b.get("disabled"));
    var row = accountRow(id);
    if (row == null) throw missing();
    if (id.equals(admin.id()) && disable) throw conflict("不能停用自己的账号");
    if ("ADMIN".equals(row.get("role_code")) && disable) {
      int active =
          db.queryForObject(
              "select count(*) from account where role_code='ADMIN' and disabled=false and deleted=false",
              Integer.class);
      if (active <= 1) throw conflict("不能停用最后一个有效的超级管理员");
    }
    db.update("update account set disabled=? where id=?", disable, id);
    return Map.of("ok", true);
  }

  @PostMapping("/admin/accounts/batch-delete")
  @Transactional
  @Audited("批量删除账号")
  public Map<String, Object> deleteAccounts(
      HttpServletRequest r, @RequestBody Map<String, Object> b) {
    var admin = require(r, "ADMIN");
    var results = new ArrayList<Map<String, Object>>();
    int ok = 0;
    for (Object rawId : rawIds(b)) {
      String id = text(rawId, 50);
      var item = new LinkedHashMap<String, Object>();
      item.put("id", id);
      try {
        var row = accountRow(id);
        if (row == null) throw missing();
        if (id.equals(admin.id())) throw conflict("不能删除自己的账号");
        if ("ADMIN".equals(row.get("role_code"))
            && (Boolean.TRUE.equals(row.get("deleted")) || !Boolean.TRUE.equals(row.get("disabled")))) {
          int active =
              db.queryForObject(
                  "select count(*) from account where role_code='ADMIN' and disabled=false and deleted=false",
                  Integer.class);
          if (active <= 1) throw conflict("不能删除最后一个有效的超级管理员");
        }
        int n = db.update("update account set deleted=true where id=? and deleted=false", id);
        if (n != 1) throw conflict("账号不存在或已删除");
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

  @PostMapping("/admin/species/batch-delete")
  @Transactional
  @Audited("批量删除物种")
  public Map<String, Object> deleteSpecies(
      HttpServletRequest r, @RequestBody Map<String, Object> b) {
    require(r, "ADMIN");
    var results = new ArrayList<Map<String, Object>>();
    int ok = 0;
    for (Object rawId : rawIds(b)) {
      String id = text(rawId, 40);
      var item = new LinkedHashMap<String, Object>();
      item.put("id", id);
      try {
        int n = db.update("update species set deleted=true where id=? and deleted=false", id);
        if (n != 1) throw conflict("物种不存在或已删除");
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

  @SuppressWarnings("unchecked")
  private static List<Object> rawIds(Map<String, Object> body) {
    Object ids = body == null ? null : body.get("ids");
    if (!(ids instanceof List)) throw bad("请先勾选要操作的对象");
    var list = (List<Object>) ids;
    if (list.isEmpty() || list.size() > 200) throw bad("每次操作 1–200 条记录");
    return list;
  }

  private static Map<String, Object> batchResult(List<Map<String, Object>> results, int ok) {
    return Map.of(
        "results",
        results,
        "okCount",
        ok,
        "failCount",
        results.size() - ok);
  }

  private Map<String, Object> accountRow(String id) {
    var rows = db.queryForList("select * from account where id=?", id);
    return rows.isEmpty() ? null : rows.get(0);
  }

  @GetMapping("/observations")
  public Map<String, Object> list(
      HttpServletRequest r,
      @RequestParam(defaultValue = "false") boolean queue,
      @RequestParam(defaultValue = "0") int offset) {
    var a = queue ? require(r, "EXPERT") : require(r);
    int start = Math.max(offset, 0);
    int total =
        db.queryForObject(
            "select count(*) from observation where "
                + (queue ? "expert_id" : "owner_id")
                + "=? and deleted=false",
            Integer.class,
            a.id());
    return Map.of(
        "items", store.observations(a.id(), queue, 20, start), "total", total, "offset", start);
  }

  @PostMapping("/observations")
  @Audited("图片识别")
  public Map<String, Object> identify(
      HttpServletRequest r,
      @RequestParam(required = false) MultipartFile file,
      @RequestParam(required = false) String sample,
      @RequestParam(defaultValue = "") String note,
      @RequestParam(defaultValue = "GENERAL") String taskType) {
    var a = require(r);
    if (!Set.of("GENERAL", "ANIMAL", "PLANT", "INDIVIDUAL", "COUNT").contains(taskType))
      throw bad("未知的任务类型");
    String memo = text(note, 1200);
    var photo = photos.read(file, sample);
    String id = observations.create(a, photo, clip.predict(photo.pixels()), memo, taskType);
    return observations.detail(id, a);
  }

  @GetMapping("/observations/{id}")
  public Map<String, Object> detail(HttpServletRequest r, @PathVariable String id) {
    return observations.detail(id, require(r));
  }

  @GetMapping("/observations/{id}/original")
  public ResponseEntity<byte[]> original(HttpServletRequest r, @PathVariable String id) {
    var source = observations.original(id, require(r));
    String extension = "image/png".equals(source.mime()) ? ".png" : ".jpg";
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(source.mime()))
        .cacheControl(CacheControl.noStore())
        .header("Content-Disposition", "attachment; filename=observation-" + id + extension)
        .body(source.data());
  }

  @GetMapping("/observations/{id}/photo")
  public ResponseEntity<byte[]> photo(
      HttpServletRequest r, @PathVariable String id, @RequestParam(required = false) Long event) {
    return ResponseEntity.ok()
        .contentType(MediaType.IMAGE_JPEG)
        .cacheControl(CacheControl.noStore())
        .body(observations.image(id, require(r), event));
  }

  @PostMapping("/observations/{id}/request")
  @Audited("申请专家复核")
  public Map<String, Object> request(
      HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> b) {
    var a = require(r);
    observations.submit(id, a, text(b.get("note"), 1000));
    return observations.detail(id, a);
  }

  @PostMapping("/observations/{id}/reply")
  @Audited("专家复核")
  public Map<String, Object> reply(
      HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> b) {
    var a = require(r, "EXPERT");
    observations.reply(
        id,
        a,
        text(b.get("action"), 20),
        text(b.get("species"), 40),
        required(b.get("note"), 1000, "请写明鉴定依据或需要的材料"));
    return observations.detail(id, a);
  }

  @PostMapping("/observations/{id}/supplement")
  @Audited("观察补充材料")
  public Map<String, Object> supplement(
      HttpServletRequest r,
      @PathVariable String id,
      @RequestParam String note,
      @RequestParam(required = false) MultipartFile file) {
    var a = require(r);
    var bytes = (file == null || file.isEmpty()) ? null : photos.read(file, null).jpeg();
    observations.supplement(id, a, required(note, 1000, "请补充说明"), bytes);
    return observations.detail(id, a);
  }

  @GetMapping("/notices")
  public List<?> notices(HttpServletRequest r) {
    return db.queryForList(
        "select id,target_id,body,is_read,formatdatetime(created_at,'yyyy-MM-dd HH:mm') as created"
            + " from notice where recipient=? order by id desc limit 50",
        require(r).id());
  }

  @PostMapping("/notices/{id}/read")
  public Map<String, Boolean> mark(HttpServletRequest r, @PathVariable long id) {
    db.update("update notice set is_read=true where id=? and recipient=?", id, require(r).id());
    return Map.of("ok", true);
  }

  @GetMapping("/admin")
  public Map<String, Object> admin(HttpServletRequest r) {
    require(r, "ADMIN");
    var out = new LinkedHashMap<String, Object>();
    out.put("species", db.queryForObject("select count(*) from species where deleted=false", Integer.class));
    out.put("animals", db.queryForObject("select count(*) from species where kind='动物' and deleted=false", Integer.class));
    out.put("plants", db.queryForObject("select count(*) from species where kind='植物' and deleted=false", Integer.class));
    out.put("records", db.queryForObject("select count(*) from observation where deleted=false", Integer.class));
    out.put(
        "pending",
        db.queryForObject(
            "select count(*) from observation where state_code='PENDING' and deleted=false", Integer.class));
    out.put(
        "accounts",
        db.queryForObject("select count(*) from account where deleted=false", Integer.class));
    out.put("tasks", db.queryForObject("select count(*) from field_task where deleted=false", Integer.class));
    out.put(
        "statuses",
        db.queryForList(
            "select state_code,count(*) as qty from observation where deleted=false group by state_code order by qty desc"));
    out.put(
        "taskStatuses",
        db.queryForList(
            "select state_code,count(*) as qty from field_task where deleted=false group by state_code"));
    out.put(
        "trend",
        db.queryForList(
            "select formatdatetime(created_at,'yyyy-MM-dd') as ds,count(*) as qty from observation"
                + " where created_at >= current_date - 6 and deleted=false"
                + " group by formatdatetime(created_at,'yyyy-MM-dd') order by 1"));
    out.put(
        "areas",
        db.queryForList(
            "select t.id as task_id,t.title,t.area_name,t.state_code,"
                + " (select count(*) from field_point p where p.task_id=t.id) as point_count,"
                + " (select count(*) from field_visit v join field_point p2 on p2.id=v.point_id where p2.task_id=t.id) as visit_count"
                + " from field_task t where t.deleted=false order by t.created_at desc"));
    out.put(
        "points",
        db.queryForList(
            "select p.id,p.label,p.lat,p.lng,p.task_id,v.source_type,v.result_code"
                + " from field_point p join field_task t on t.id=p.task_id"
                + " left join field_visit v on v.point_id=p.id where t.deleted=false order by p.task_id,p.ord"));
    out.put(
        "recent",
        db.queryForList(
            "select o.id,o.state_code,o.uncertain,a.display_name as owner_name,"
                + " (select s.cn from candidate c join species s on s.id=c.species_id"
                + "  where c.observation_id=o.id and c.rank_no=1) as first_name,"
                + " formatdatetime(o.created_at,'yyyy-MM-dd HH:mm') as created"
                + " from observation o join account a on a.id=o.owner_id"
                + " where o.deleted=false order by o.created_at desc limit 10"));
    out.put(
        "statTime",
        db.queryForObject("select formatdatetime(current_timestamp,'yyyy-MM-dd HH:mm')", String.class));
    out.put(
        "logs",
        db.queryForList(
            "select who,action_name,formatdatetime(created_at,'MM-dd HH:mm') as created from"
                + " operation_log order by id desc limit 30"));
    return out;
  }
}
