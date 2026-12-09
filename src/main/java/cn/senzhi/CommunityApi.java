package cn.senzhi;

import static cn.senzhi.Accounts.bad;
import static cn.senzhi.Accounts.denied;
import static cn.senzhi.Accounts.missing;
import static cn.senzhi.Accounts.require;
import static cn.senzhi.Accounts.required;
import static cn.senzhi.Accounts.text;

import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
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

/**
 * 社区交流与专家问答（毛熙正负责）。
 *
 * 社区帖子状态机：DRAFT 草稿 → PENDING 待审核 → PUBLISHED 已发布 → REJECTED 退回修改 / REMOVED 已下架。
 * 游客只能看已发布内容；点赞用“帖子+用户”组合主键保证一人一条；
 * 举报进管理列表，管理员处理意见留痕。
 *
 * 专家问题状态机：OPEN 待分配 → ASSIGNED 已分派 → REPLIED 已答复 → CLOSED 已关闭；
 * 专家拒绝接收回到 OPEN；未公开问题只有提问人、受理专家、管理员可见。
 */
@RestController
@RequestMapping("/api")
public class CommunityApi {

  private final JdbcTemplate db;

  public CommunityApi(JdbcTemplate db) {
    this.db = db;
  }

  /** 发站内通知（复用 notice 表）。 */
  private void notify(String who, String target, String msg) {
    db.update("insert into notice(recipient,target_id,body) values(?,?,?)", who, target, msg);
  }

  // ==================== 社区帖子 ====================

  /** 帖子列表：只显示已发布的；支持分类与分页；带作者、点赞数、评论数。 */
  @GetMapping("/posts")
  public Map<String, Object> posts(
      @RequestParam(defaultValue = "") String category, @RequestParam(defaultValue = "0") int offset) {
    String cat = text(category, 20);
    int start = Math.max(0, offset);
    String base =
        "select p.id,p.category,p.title,p.body,p.image_data is not null as has_image,p.state_code,"
            + " a.display_name as author,"
            + " (select count(*) from post_like l where l.post_id=p.id) as likes,"
            + " (select count(*) from post_comment c where c.post_id=p.id) as comments,"
            + " formatdatetime(p.created_at,'yyyy-MM-dd HH:mm') as created"
            + " from post p join account a on a.id=p.author_id"
            + " where p.state_code='PUBLISHED' and p.deleted=false";
    List<Map<String, Object>> items;
    int total;
    if (cat.isBlank()) {
      items = db.queryForList(base + " order by p.created_at desc limit 10 offset ?", start);
      total =
          db.queryForObject(
              "select count(*) from post where state_code='PUBLISHED' and deleted=false",
              Integer.class);
    } else {
      items =
          db.queryForList(
              base + " and p.category=? order by p.created_at desc limit 10 offset ?", cat, start);
      total =
          db.queryForObject(
              "select count(*) from post where state_code='PUBLISHED' and deleted=false and category=?",
              Integer.class,
              cat);
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("items", items);
    out.put("total", total);
    out.put("offset", start);
    return out;
  }

  /** 帖子详情 + 评论列表 + 我是否已点赞。 */
  @GetMapping("/posts/{id}")
  public Map<String, Object> postDetail(HttpServletRequest r, @PathVariable String id) {
    Accounts.Actor actor = Accounts.current(r);
    List<Map<String, Object>> rows =
        db.queryForList(
            "select p.id,p.category,p.title,p.body,p.image_data is not null as has_image,p.state_code,"
                + " a.display_name as author,"
                + " (select count(*) from post_like l where l.post_id=p.id) as likes,"
                + " (select count(*) from post_comment c where c.post_id=p.id) as comments,"
                + " formatdatetime(p.created_at,'yyyy-MM-dd HH:mm') as created"
                + " from post p join account a on a.id=p.author_id where p.id=? and p.deleted=false",
            id);
    if (rows.isEmpty()) {
      throw missing();
    }
    Map<String, Object> row = rows.get(0);
    boolean visible = "PUBLISHED".equals(row.get("state_code"));
    boolean mine = actor != null && actor.getId().equals(authorId(id));
    boolean admin = actor != null && "ADMIN".equals(actor.getRole());
    boolean draft = "DRAFT".equals(row.get("state_code"));
    if (!visible && !mine && (draft || !admin)) {
      throw denied();
    }
    Map<String, Object> out = new LinkedHashMap<>(row);
    out.put("mine", mine);
    out.put(
        "comments",
        db.queryForList(
            "select c.id,c.body,a.display_name as author,"
                + " formatdatetime(c.created_at,'yyyy-MM-dd HH:mm') as created"
                + " from post_comment c join account a on a.id=c.author_id"
                + " where c.post_id=? order by c.id",
            id));
    boolean liked =
        actor != null
            && db.queryForObject(
                    "select count(*) from post_like where post_id=? and user_id=?",
                    Integer.class,
                    id,
                    actor.getId())
                == 1;
    out.put("liked", liked);
    return out;
  }

  private String authorId(String postId) {
    return db.queryForObject("select author_id from post where id=?", String.class, postId);
  }

  /** 新建帖子或继续编辑自己的草稿，提交时进入待审核。 */
  @PostMapping({"/posts", "/posts/{id}"})
  @Transactional
  @Audited("保存社区帖子")
  public Map<String, String> savePost(
      HttpServletRequest r,
      @PathVariable(required = false) String id,
      @RequestParam String category,
      @RequestParam(defaultValue = "") String title,
      @RequestParam(defaultValue = "") String body,
      @RequestParam(required = false) MultipartFile file,
      @RequestParam(defaultValue = "false") boolean draft) {
    Accounts.Actor actor = require(r);
    String cat = text(category, 20);
    if (!List.of("NOTE", "SCIENCE", "IDENTIFY").contains(cat)) {
      throw bad("请选择帖子分类");
    }
    String t = draft ? text(title, 200) : required(title, 200, "请填写标题");
    String b = draft ? text(body, 4000) : required(body, 4000, "请填写正文");
    byte[] image = null;
    if (file != null && !file.isEmpty()) {
      if (file.getSize() > 10 * 1024 * 1024L) {
        throw bad("图片超过 10 MB");
      }
      try {
        image = file.getBytes();
      } catch (java.io.IOException e) {
        throw bad("图片无法读取");
      }
    }
    String state = draft ? "DRAFT" : "PENDING";
    if (id == null) {
      String newId = UUID.randomUUID().toString();
      db.update(
          "insert into post(id,author_id,category,title,body,image_data,state_code)"
              + " values(?,?,?,?,?,?,?)",
          newId, actor.getId(), cat, t, b, image, state);
      return Map.of("id", newId);
    }
    int updated = db.update(
        "update post set category=?,title=?,body=?,image_data=coalesce(?,image_data),state_code=?"
            + " where id=? and author_id=? and state_code='DRAFT' and deleted=false",
        cat, t, b, image, state, id, actor.getId());
    if (updated != 1) {
      throw Accounts.conflict("只能修改自己的草稿，或帖子状态已变化，请刷新");
    }
    return Map.of("id", id);
  }

  /** 我的帖子（含草稿/待审核/被退回的）。 */
  @GetMapping("/my/posts")
  public List<Map<String, Object>> myPosts(HttpServletRequest r) {
    Accounts.Actor actor = require(r);
    return db.queryForList(
        "select id,category,title,state_code,review_note,"
            + " formatdatetime(created_at,'yyyy-MM-dd HH:mm') as created"
            + " from post where author_id=? and deleted=false order by created_at desc",
        actor.getId());
  }

  /** 点赞/取消点赞（切换）。 */
  @PostMapping("/posts/{id}/like")
  @Transactional
  public Map<String, Boolean> like(HttpServletRequest r, @PathVariable String id) {
    Accounts.Actor actor = require(r);
    int available = db.queryForObject(
        "select count(*) from post where id=? and deleted=false and state_code<>'DRAFT'",
        Integer.class,
        id);
    if (available != 1) {
      throw missing();
    }
    int liked =
        db.queryForObject(
            "select count(*) from post_like where post_id=? and user_id=?",
            Integer.class,
            id,
            actor.getId());
    if (liked == 1) {
      db.update("delete from post_like where post_id=? and user_id=?", id, actor.getId());
    } else {
      try {
        db.update("insert into post_like(post_id,user_id) values(?,?)", id, actor.getId());
      } catch (DuplicateKeyException e) {
        // 并发下重复点赞，忽略即可
      }
    }
    return Map.of("ok", true);
  }

  /** 评论帖子（仅已发布）。 */
  @PostMapping("/posts/{id}/comments")
  @Audited("发表评论")
  public Map<String, Boolean> comment(
      HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> b) {
    Accounts.Actor actor = require(r);
    String body = required(b.get("body"), 1000, "请填写评论内容");
    int n =
        db.queryForObject(
            "select count(*) from post where id=? and state_code='PUBLISHED' and deleted=false",
            Integer.class,
            id);
    if (n != 1) {
      throw bad("帖子不存在或未发布");
    }
    db.update(
        "insert into post_comment(post_id,author_id,body) values(?,?,?)",
        id,
        actor.getId(),
        body);
    notify(authorId(id), id, actor.getName() + " 评论了你的帖子");
    return Map.of("ok", true);
  }

  /** 举报帖子。 */
  @PostMapping("/posts/{id}/report")
  @Audited("举报帖子")
  public Map<String, Boolean> report(
      HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> b) {
    Accounts.Actor actor = require(r);
    String reason = required(b.get("reason"), 400, "请填写举报原因");
    int n =
        db.queryForObject(
            "select count(*) from post where id=? and state_code='PUBLISHED' and deleted=false",
            Integer.class,
            id);
    if (n != 1) {
      throw bad("帖子不存在或未发布");
    }
    db.update(
        "insert into post_report(post_id,reporter_id,reason,state_code) values(?,?,?,'PENDING')",
        id,
        actor.getId(),
        reason);
    return Map.of("ok", true);
  }

  /** 管理员：待审核帖子列表（含举报列表的入口在概览页单独调）。 */
  @GetMapping("/admin/posts")
  public List<Map<String, Object>> adminPosts(
      HttpServletRequest r, @RequestParam(defaultValue = "PENDING") String state) {
    require(r, "ADMIN");
    String st = text(state, 20);
    return db.queryForList(
        "select p.id,p.category,p.title,p.state_code,p.review_note,"
            + " a.display_name as author,"
            + " formatdatetime(p.created_at,'yyyy-MM-dd HH:mm') as created"
            + " from post p join account a on a.id=p.author_id"
            + " where p.deleted=false and p.state_code=? and p.state_code<>'DRAFT'"
            + " order by p.created_at desc limit 50",
        st);
  }

  /** 管理员审核：APPROVED 发布 / REJECTED 退回修改（带原因）/ REMOVE 下架。 */
  @PostMapping("/admin/posts/{id}/review")
  @Transactional
  @Audited("审核社区帖子")
  public Map<String, Boolean> reviewPost(
      HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> b) {
    require(r, "ADMIN");
    String action = text(b.get("action"), 20);
    String note = text(b.get("note"), 400);
    String newState;
    if ("APPROVED".equals(action)) {
      newState = "PUBLISHED";
    } else if ("REJECTED".equals(action)) {
      newState = "REJECTED";
    } else if ("REMOVE".equals(action)) {
      newState = "REMOVED";
    } else {
      throw bad("未知的审核结论");
    }
    int n =
        db.update(
            "update post set state_code=?,review_note=? where id=? and state_code='PENDING'",
            newState,
            note,
            id);
    if (n != 1) {
      throw Accounts.conflict("帖子状态已变化，请刷新");
    }
    String msg =
        "APPROVED".equals(action)
            ? "你的帖子《" + titleOf(id) + "》已通过审核并公开"
            : "你的帖子《" + titleOf(id) + "》被处理：" + (note.isBlank() ? "请查看原因" : note);
    notify(authorId(id), id, msg);
    return Map.of("ok", true);
  }

  private String titleOf(String postId) {
    return db.queryForObject("select title from post where id=?", String.class, postId);
  }

  /** 管理员：举报列表（待处理在前）。 */
  @GetMapping("/admin/reports")
  public List<Map<String, Object>> reports(HttpServletRequest r) {
    require(r, "ADMIN");
    return db.queryForList(
        "select rp.id,rp.post_id,p.title,rp.reason,rp.state_code,rp.handle_note,"
            + " a.display_name as reporter,"
            + " formatdatetime(rp.created_at,'yyyy-MM-dd HH:mm') as created"
            + " from post_report rp join post p on p.id=rp.post_id join account a on a.id=rp.reporter_id"
            + " order by case when rp.state_code='PENDING' then 0 else 1 end, rp.id desc limit 50");
  }

  /** 管理员处理举报：REMOVE 下架帖子并留处理意见。 */
  @PostMapping("/admin/reports/{id}/handle")
  @Transactional
  @Audited("处理举报")
  public Map<String, Boolean> handleReport(
      HttpServletRequest r, @PathVariable long id, @RequestBody Map<String, Object> b) {
    require(r, "ADMIN");
    String note = required(b.get("note"), 400, "请填写处理意见");
    String action = text(b.get("action"), 20);
    int n =
        db.update(
            "update post_report set state_code='HANDLED',handle_note=? where id=? and state_code='PENDING'",
            note,
            id);
    if (n != 1) {
      throw Accounts.conflict("该举报已处理");
    }
    if ("REMOVE".equals(action)) {
      String postId = db.queryForObject("select post_id from post_report where id=?", String.class, id);
      db.update("update post set state_code='REMOVED' where id=?", postId);
    }
    return Map.of("ok", true);
  }

  /** 帖子图片。 */
  @GetMapping("/posts/{id}/image")
  public ResponseEntity<byte[]> postImage(HttpServletRequest r, @PathVariable String id) {
    postDetail(r, id);
    byte[] image = db.queryForObject("select image_data from post where id=?", byte[].class, id);
    if (image == null) {
      throw missing();
    }
    return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).cacheControl(CacheControl.noStore()).body(image);
  }

  // ==================== 专家问答 ====================

  /** 提问：进 OPEN 待分配。 */
  @PostMapping("/questions")
  @Audited("提交专家问题")
  public Map<String, String> ask(HttpServletRequest r, @RequestBody Map<String, Object> b) {
    Accounts.Actor actor = require(r);
    String title = required(b.get("title"), 200, "请填写问题标题");
    String body = required(b.get("body"), 2000, "请填写问题背景");
    String id = UUID.randomUUID().toString();
    db.update(
        "insert into expert_question(id,asker_id,title,body,state_code) values(?,?,?,?,'OPEN')",
        id,
        actor.getId(),
        title,
        body);
    return Map.of("id", id);
  }

  /** 问题列表：公开的 + 我提的 + 分给我的。 */
  @GetMapping("/questions")
  public Map<String, Object> questions(HttpServletRequest r) {
    Accounts.Actor actor = Accounts.current(r);
    List<Map<String, Object>> items;
    if (actor == null) {
      items =
          db.queryForList(
              "select q.id,q.title,q.state_code, a.display_name as asker,"
                  + " formatdatetime(q.created_at,'yyyy-MM-dd HH:mm') as created"
                  + " from expert_question q join account a on a.id=q.asker_id"
                  + " where q.public_flag=true and q.deleted=false order by q.created_at desc limit 50");
    } else if ("ADMIN".equals(actor.getRole())) {
      items =
          db.queryForList(
              "select q.id,q.title,q.state_code,q.public_flag, a.display_name as asker,"
                  + " ea.display_name as expert,"
                  + " formatdatetime(q.created_at,'yyyy-MM-dd HH:mm') as created"
                  + " from expert_question q join account a on a.id=q.asker_id"
                  + " left join account ea on ea.id=q.expert_id"
                  + " where q.deleted=false order by q.created_at desc limit 50");
    } else if ("EXPERT".equals(actor.getRole())) {
      items =
          db.queryForList(
              "select q.id,q.title,q.state_code,q.public_flag, a.display_name as asker,"
                  + " formatdatetime(q.created_at,'yyyy-MM-dd HH:mm') as created"
                  + " from expert_question q join account a on a.id=q.asker_id"
                  + " where q.deleted=false and (q.expert_id=? or q.public_flag=true)"
                  + " order by q.created_at desc limit 50",
              actor.getId());
    } else {
      items =
          db.queryForList(
              "select q.id,q.title,q.state_code,q.public_flag, a.display_name as asker,"
                  + " formatdatetime(q.created_at,'yyyy-MM-dd HH:mm') as created"
                  + " from expert_question q join account a on a.id=q.asker_id"
                  + " where q.deleted=false and (q.asker_id=? or q.public_flag=true)"
                  + " order by q.created_at desc limit 50",
              actor.getId());
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("items", items);
    return out;
  }

  /** 问题详情 + 全部答复；未公开问题只有提问人/受理专家/管理员可见。 */
  @GetMapping("/questions/{id}")
  public Map<String, Object> questionDetail(HttpServletRequest r, @PathVariable String id) {
    Accounts.Actor actor = Accounts.current(r);
    List<Map<String, Object>> rows =
        db.queryForList(
            "select q.id,q.title,q.body,q.state_code,q.public_flag,q.expert_id,"
                + " a.display_name as asker, ea.display_name as expert,"
                + " formatdatetime(q.created_at,'yyyy-MM-dd HH:mm') as created"
                + " from expert_question q join account a on a.id=q.asker_id"
                + " left join account ea on ea.id=q.expert_id where q.id=? and q.deleted=false",
            id);
    if (rows.isEmpty()) {
      throw missing();
    }
    Map<String, Object> row = rows.get(0);
    boolean canSee =
        Boolean.TRUE.equals(row.get("public_flag"))
            || (actor != null
                && (actor.getId().equals(row.get("asker_id"))
                    || actor.getId().equals(row.get("expert_id"))
                    || "ADMIN".equals(actor.getRole())));
    if (!canSee) {
      throw denied();
    }
    Map<String, Object> out = new LinkedHashMap<>(row);
    out.put(
        "replies",
        db.queryForList(
            "select r.id,r.body,a.display_name as author,"
                + " formatdatetime(r.created_at,'yyyy-MM-dd HH:mm') as created"
                + " from expert_reply r join account a on a.id=r.author_id"
                + " where r.question_id=? order by r.id",
            id));
    return out;
  }

  /** 管理员分派：OPEN/ASSIGNED → 指定专家。 */
  @PostMapping("/questions/{id}/assign")
  @Transactional
  @Audited("分派专家问题")
  public Map<String, Boolean> assign(
      HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> b) {
    require(r, "ADMIN");
    String expertId = required(b.get("expertId"), 50, "请选择受理专家");
    int n =
        db.update(
            "update expert_question set expert_id=?,state_code='ASSIGNED'"
                + " where id=? and state_code in ('OPEN','ASSIGNED')",
            expertId,
            id);
    if (n != 1) {
      throw Accounts.conflict("问题状态已变化，请刷新");
    }
    notify(expertId, id, "管理员给你分派了一个专家问题：" + titleOfQuestion(id));
    return Map.of("ok", true);
  }

  /** 专家答复：ASSIGNED/REPLIED → REPLIED，通知提问人。 */
  @PostMapping("/questions/{id}/reply")
  @Transactional
  @Audited("答复专家问题")
  public Map<String, Boolean> reply(
      HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> b) {
    Accounts.Actor actor = require(r, "EXPERT");
    String body = required(b.get("body"), 2000, "请填写答复内容");
    int n =
        db.queryForObject(
            "select count(*) from expert_question where id=? and expert_id=? and deleted=false",
            Integer.class,
            id,
            actor.getId());
    if (n != 1) {
      throw denied();
    }
    db.update(
        "insert into expert_reply(question_id,author_id,body) values(?,?,?)",
        id,
        actor.getId(),
        body);
    db.update(
        "update expert_question set state_code='REPLIED' where id=? and state_code in ('ASSIGNED','REPLIED')",
        id);
    notify(askerId(id), id, "专家已答复你的问题：" + titleOfQuestion(id));
    return Map.of("ok", true);
  }

  /** 提问人关闭问题：可选是否公开问答。 */
  @PostMapping("/questions/{id}/close")
  @Audited("关闭专家问题")
  public Map<String, Boolean> close(
      HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> b) {
    Accounts.Actor actor = require(r);
    boolean publicFlag = Boolean.TRUE.equals(b.get("publicFlag"));
    int n =
        db.update(
            "update expert_question set state_code='CLOSED',public_flag=? where id=? and asker_id=?",
            publicFlag,
            id,
            actor.getId());
    if (n != 1) {
      throw Accounts.conflict("只能关闭自己提出的问题");
    }
    return Map.of("ok", true);
  }

  private String titleOfQuestion(String qid) {
    return db.queryForObject("select title from expert_question where id=?", String.class, qid);
  }

  private String askerId(String qid) {
    return db.queryForObject("select asker_id from expert_question where id=?", String.class, qid);
  }
}
