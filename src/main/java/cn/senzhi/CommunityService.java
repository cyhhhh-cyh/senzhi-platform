package cn.senzhi;

import static cn.senzhi.Accounts.bad;
import static cn.senzhi.Accounts.denied;
import static cn.senzhi.Accounts.missing;
import static cn.senzhi.Accounts.required;
import static cn.senzhi.Accounts.text;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/** 社区帖子、举报和专家问答的业务处理，供 JSP 和原有接口共用。 */
@Service
public class CommunityService {

  private final JdbcTemplate db;
  private final PhotoService photos;

  public CommunityService(JdbcTemplate db, PhotoService photos) {
    this.db = db;
    this.photos = photos;
  }

  /** 发站内通知（复用 notice 表）。 */
  private void notify(String who, String target, String msg) {
    db.update("insert into notice(recipient,target_id,body) values(?,?,?)", who, target, text(msg, 250));
  }

  // ==================== 社区帖子 ====================

  /** 帖子列表：只显示已发布的；支持分类与分页；带作者、点赞数、评论数。 */
  public Map<String, Object> posts(String category, int offset) {
    String cat = text(category, 20);
    int start = Math.max(0, offset);
    String base =
        "select p.id,p.category,p.title,p.body,p.image_data is not null as has_image,p.state_code,"
            + " a.display_name as author,"
            + " (select count(*) from post_like l where l.post_id=p.id) as likes,"
            + " (select count(*) from post_comment c where c.post_id=p.id and c.hidden=false) as comments,"
            + " date_format(p.created_at,'%Y-%m-%d %H:%i') as created"
            + " from post p join account a on a.id=p.author_id"
            + " where p.state_code='PUBLISHED' and p.deleted=false";
    List<Map<String, Object>> items;
    int total;
    if (cat.isBlank()) {
      items = db.queryForList(base + " order by p.created_at desc,p.id limit 10 offset ?", start);
      total =
          db.queryForObject(
              "select count(*) from post where state_code='PUBLISHED' and deleted=false",
              Integer.class);
    } else {
      items =
          db.queryForList(
              base + " and p.category=? order by p.created_at desc,p.id limit 10 offset ?", cat, start);
      total =
          db.queryForObject(
              "select count(*) from post where state_code='PUBLISHED' and deleted=false and category=?",
              Integer.class,
              cat);
    }
    Map<String, Object> out = new LinkedHashMap<>();
    for (Map<String, Object> item : items) {
      item.put("has_image", Accounts.truthy(item.get("has_image")));
    }
    out.put("items", items);
    out.put("total", total);
    out.put("offset", start);
    return out;
  }

  /** 帖子详情 + 评论列表 + 我是否已点赞。 */
  public Map<String, Object> postDetail(Accounts.Actor actor, String id) {
    List<Map<String, Object>> rows =
        db.queryForList(
            "select p.id,p.author_id,p.category,p.title,p.body,p.review_note,"
                + " p.image_data is not null as has_image,p.state_code,"
                + " a.display_name as author,"
                + " (select count(*) from post_like l where l.post_id=p.id) as likes,"
                + " date_format(p.created_at,'%Y-%m-%d %H:%i') as created"
                + " from post p join account a on a.id=p.author_id where p.id=? and p.deleted=false",
            id);
    if (rows.isEmpty()) {
      throw missing();
    }
    Map<String, Object> row = rows.get(0);
    boolean visible = "PUBLISHED".equals(row.get("state_code"));
    boolean mine = actor != null && actor.getId().equals(row.get("author_id"));
    boolean admin = actor != null && "ADMIN".equals(actor.getRole());
    if (!visible && !mine && !admin) {
      throw denied(); // 游客和非作者只能看已发布
    }
    Map<String, Object> out = new LinkedHashMap<>(row);
    out.put("has_image", Accounts.truthy(row.get("has_image")));
    if (!mine && !admin) {
      out.remove("review_note");
    }
    out.put(
        "comments",
        db.queryForList(
            "select c.id,c.body,a.display_name as author,"
                + " date_format(c.created_at,'%Y-%m-%d %H:%i') as created"
                + " from post_comment c join account a on a.id=c.author_id"
                + " where c.post_id=? and c.hidden=false order by c.id",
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

  /** 发布帖子：登录用户，进待审核（PENDING），审核通过后公开。 */
  @Transactional
  @Audited("发布社区帖子")
  public String createPost(Accounts.Actor actor, String category, String title,
      String body, MultipartFile file) {
    return createPost(actor, category, title, body, file, false, null);
  }

  /** 毛熙正：发布或保存草稿；草稿可免填标题正文，再次提交时更新原草稿。 */
  @Transactional
  @Audited("发布社区帖子")
  public String createPost(Accounts.Actor actor, String category, String title,
      String body, MultipartFile file, boolean draft, String id) {
    String cat = text(category, 20);
    if (!List.of("NOTE", "SCIENCE", "IDENTIFY").contains(cat)) {
      throw bad("请选择帖子分类");
    }
    String t = draft ? text(title, 200) : required(title, 200, "请填写标题");
    String b = draft ? text(body, 4000) : required(body, 4000, "请填写正文");
    byte[] image = file == null || file.isEmpty() ? null : photos.read(file, null).getJpeg();
    String state = draft ? "DRAFT" : "PENDING";
    if (id == null || id.isBlank()) {
      String newId = UUID.randomUUID().toString();
      db.update(
          "insert into post(id,author_id,category,title,body,image_data,state_code)"
              + " values(?,?,?,?,?,?,?)",
          newId, actor.getId(), cat, t, b, image, state);
      return newId;
    }
    int updated =
        db.update(
            "update post set category=?,title=?,body=?,image_data=coalesce(?,image_data),"
                + " state_code=?,review_note=null"
                + " where id=? and author_id=? and state_code in ('DRAFT','REJECTED','PUBLISHED') and deleted=false",
            cat, t, b, image, state, id, actor.getId());
    if (updated != 1) {
      throw Accounts.conflict("只能修改自己的草稿、被退回或已发布的内容，或状态已变化，请刷新");
    }
    return id;
  }

  /** 我的帖子（含草稿/待审核/被退回的）。 */
  public List<Map<String, Object>> myPosts(Accounts.Actor actor) {
    return db.queryForList(
        "select id,category,title,state_code,review_note,"
            + " date_format(created_at,'%Y-%m-%d %H:%i') as created"
            + " from post where author_id=? and deleted=false order by created_at desc",
        actor.getId());
  }

  /** 点赞/取消点赞（切换）。 */
  @Transactional
  public void like(Accounts.Actor actor, String id) {
    publishedAuthor(id);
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
  }

  /** 评论帖子（仅已发布）。 */
  @Transactional
  @Audited("发表评论")
  public void comment(
      Accounts.Actor actor, String id, Map<String, Object> b) {
    String body = required(b.get("body"), 1000, "请填写评论内容");
    String author = publishedAuthor(id);
    db.update(
        "insert into post_comment(post_id,author_id,body) values(?,?,?)",
        id,
        actor.getId(),
        body);
    notify(author, id, actor.getName() + " 评论了你的帖子");
  }

  /** 举报帖子。 */
  @Transactional
  @Audited("举报帖子")
  public void report(
      Accounts.Actor actor, String id, Map<String, Object> b) {
    String reason = required(b.get("reason"), 400, "请填写举报原因");
    publishedAuthor(id);
    db.update(
        "insert into post_report(post_id,reporter_id,reason,state_code) values(?,?,?,'PENDING')",
        id,
        actor.getId(),
        reason);
  }

  /** 锁定帖子，避免管理员下架时继续写入互动。 */
  private String publishedAuthor(String id) {
    List<String> owners = db.queryForList(
        "select author_id from post where id=? and state_code='PUBLISHED' and deleted=false for update",
        String.class, id);
    if (owners.isEmpty()) {
      throw bad("帖子不存在或未发布");
    }
    return owners.get(0);
  }

  public List<Map<String, Object>> recentComments() {
    return db.queryForList("""
        select c.id,c.post_id,c.body,p.title,a.display_name as author,
          date_format(c.created_at,'%Y-%m-%d %H:%i') as created
        from post_comment c join post p on p.id=c.post_id join account a on a.id=c.author_id
        where c.hidden=false and p.deleted=false and p.state_code='PUBLISHED'
        order by c.id desc limit 50
        """);
  }

  @Audited("隐藏社区评论")
  public void hideComment(long id) {
    int changed = db.update("update post_comment set hidden=true where id=? and hidden=false", id);
    if (changed != 1) {
      throw Accounts.conflict("评论已处理，请刷新");
    }
  }

  /** 管理员：待审核帖子列表（含举报列表的入口在概览页单独调）。 */
  public List<Map<String, Object>> adminPosts(String state) {
    String st = text(state, 20);
    return db.queryForList(
        "select p.id,p.category,p.title,p.state_code,p.review_note,"
            + " a.display_name as author,"
            + " date_format(p.created_at,'%Y-%m-%d %H:%i') as created"
            + " from post p join account a on a.id=p.author_id"
            + " where p.deleted=false and p.state_code=? and p.state_code<>'DRAFT' order by p.created_at desc limit 50",
        st);
  }

  /** 管理员审核：APPROVED 发布 / REJECTED 退回修改（带原因）/ REMOVE 下架。 */
  @Transactional
  @Audited("审核社区帖子")
  public void reviewPost(String id, Map<String, Object> b) {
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
            "update post set state_code=?,review_note=? where id=? and state_code='PENDING' and deleted=false",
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
  }

  private String titleOf(String postId) {
    return db.queryForObject("select title from post where id=?", String.class, postId);
  }

  /** 管理员：举报列表（待处理在前）。 */
  public List<Map<String, Object>> reports() {
    return db.queryForList(
        "select rp.id,rp.post_id,p.title,rp.reason,rp.state_code,rp.handle_note,"
            + " a.display_name as reporter,"
            + " date_format(rp.created_at,'%Y-%m-%d %H:%i') as created"
            + " from post_report rp join post p on p.id=rp.post_id join account a on a.id=rp.reporter_id"
            + " order by case when rp.state_code='PENDING' then 0 else 1 end, rp.id desc limit 50");
  }

  /** 管理员处理举报：REMOVE 下架帖子并留处理意见。 */
  @Transactional
  @Audited("处理举报")
  public void handleReport(long id, Map<String, Object> b) {
    String note = text(b.get("note"), 400);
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
  }

  /** 帖子图片。 */
  public byte[] postImage(Accounts.Actor actor, String id) {
    postDetail(actor, id);
    byte[] image = db.queryForObject("select image_data from post where id=?", byte[].class, id);
    if (image == null) {
      throw missing();
    }
    return image;
  }

  // ==================== 专家问答 ====================

  /** 提问：进 OPEN 待分配。可带图片附件或关联一条自己的观察记录（任务书要求）。 */
  @Audited("提交专家问题")
  public String ask(Accounts.Actor actor, Map<String, Object> b) {
    String title = required(b.get("title"), 200, "请填写问题标题");
    String body = required(b.get("body"), 2000, "请填写问题背景");
    byte[] attachment = (byte[]) b.get("attachment");
    String attachmentMime = text((String) b.get("attachmentMime"), 30);
    String observationId = text(b.get("observationId"), 50);
    // 关联观察记录必须是自己且未删除的
    if (!observationId.isBlank()) {
      int mine =
          db.queryForObject(
              "select count(*) from observation where id=? and owner_id=? and deleted=false",
              Integer.class,
              observationId,
              actor.getId());
      if (mine != 1) {
        throw bad("只能关联自己的观察记录");
      }
    }
    String id = UUID.randomUUID().toString();
    db.update(
        "insert into expert_question(id,asker_id,title,body,state_code,attachment_data,attachment_mime,observation_id)"
            + " values(?,?,?,?,'OPEN',?,?,?)",
        id,
        actor.getId(),
        title,
        body,
        attachment,
        attachmentMime.isBlank() ? null : attachmentMime,
        observationId.isBlank() ? null : observationId);
    return id;
  }

  /** 问题列表：公开的 + 我提的 + 分给我的。 */
  public Map<String, Object> questions(Accounts.Actor actor) {
    List<Map<String, Object>> items;
    if (actor == null) {
      items =
          db.queryForList(
              "select q.id,q.title,q.state_code, a.display_name as asker,"
                  + " date_format(q.created_at,'%Y-%m-%d %H:%i') as created"
                  + " from expert_question q join account a on a.id=q.asker_id"
                  + " where q.public_flag=true and q.deleted=false order by q.created_at desc limit 50");
    } else if ("ADMIN".equals(actor.getRole())) {
      items =
          db.queryForList(
              "select q.id,q.title,q.state_code,q.public_flag, a.display_name as asker,"
                  + " ea.display_name as expert,"
                  + " date_format(q.created_at,'%Y-%m-%d %H:%i') as created"
                  + " from expert_question q join account a on a.id=q.asker_id"
                  + " left join account ea on ea.id=q.expert_id"
                  + " where q.deleted=false order by q.created_at desc limit 50");
    } else if ("EXPERT".equals(actor.getRole())) {
      items =
          db.queryForList(
              "select q.id,q.title,q.state_code,q.public_flag, a.display_name as asker,"
                  + " date_format(q.created_at,'%Y-%m-%d %H:%i') as created"
                  + " from expert_question q join account a on a.id=q.asker_id"
                  + " where q.deleted=false and (q.expert_id=? or q.asker_id=? or q.public_flag=true)"
                  + " order by q.created_at desc limit 50",
              actor.getId(),
              actor.getId());
    } else {
      items =
          db.queryForList(
              "select q.id,q.title,q.state_code,q.public_flag, a.display_name as asker,"
                  + " date_format(q.created_at,'%Y-%m-%d %H:%i') as created"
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
  public Map<String, Object> questionDetail(Accounts.Actor actor, String id) {
    List<Map<String, Object>> rows =
        db.queryForList(
            "select q.id,q.title,q.body,q.state_code,q.public_flag,q.asker_id,q.expert_id,"
                + " q.attachment_data is not null as has_attachment,q.observation_id,"
                + " a.display_name as asker, ea.display_name as expert,"
                + " date_format(q.created_at,'%Y-%m-%d %H:%i') as created"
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
    out.put("has_attachment", Accounts.truthy(row.get("has_attachment")));
    if (out.get("observation_id") != null) {
      List<Map<String, Object>> linked =
          db.queryForList(
              "select id,note from observation where id=? and deleted=false",
              out.get("observation_id"));
      if (!linked.isEmpty()) {
        out.put("linked_observation_note", linked.get(0).get("note"));
      }
    }
    out.put(
        "replies",
        db.queryForList(
            "select r.id,r.body,a.display_name as author,"
                + " date_format(r.created_at,'%Y-%m-%d %H:%i') as created"
                + " from expert_reply r join account a on a.id=r.author_id"
                + " where r.question_id=? order by r.id",
            id));
    return out;
  }

  public List<Map<String, Object>> pendingQuestions() {
    return db.queryForList("""
        select q.id,q.title,q.state_code,a.display_name as asker,e.display_name as expert
        from expert_question q join account a on a.id=q.asker_id
        left join account e on e.id=q.expert_id
        where q.deleted=false and q.state_code in ('OPEN','ASSIGNED')
        order by q.created_at,q.id limit 50
        """);
  }

  /** 可以受理问答的专家列表。 */
  public List<Map<String, Object>> experts() {
    return db.queryForList("""
        select id,display_name from account
        where role_code='EXPERT' and disabled=false and deleted=false
        order by display_name,id
        """);
  }

  /** 管理员分派：OPEN/ASSIGNED → 指定专家（进入“待接收”）。 */
  @Transactional
  @Audited("分派专家问题")
  public void assign(String id, Map<String, Object> b) {
    String expertId = required(b.get("expertId"), 50, "请选择受理专家");
    int activeExperts = db.queryForObject(
        "select count(*) from account where id=? and role_code='EXPERT' and disabled=false and deleted=false",
        Integer.class, expertId);
    if (activeExperts != 1) {
      throw bad("请选择有效的受理专家");
    }
    int n =
        db.update(
            "update expert_question set expert_id=?,state_code='ASSIGNED'"
                + " where id=? and state_code in ('OPEN','ASSIGNED') and deleted=false",
            expertId,
            id);
    if (n != 1) {
      throw Accounts.conflict("问题状态已变化，请刷新");
    }
    notify(expertId, id, "管理员给你分派了一个专家问题：" + titleOfQuestion(id));
  }

  /** 专家接受分派：ASSIGNED（待接收）→ ACCEPTED（处理中）。 */
  @Transactional
  @Audited("接受专家问题")
  public void accept(Accounts.Actor actor, String id) {
    int n = db.update(
        "update expert_question set state_code='ACCEPTED'"
            + " where id=? and expert_id=? and state_code='ASSIGNED' and deleted=false",
        id, actor.getId());
    if (n != 1) {
      throw Accounts.conflict("只能接受分派给自己的问题");
    }
    notify(askerId(id), id, "专家已受理你的问题：" + titleOfQuestion(id));
  }

  /** 专家拒绝分派：ASSIGNED（待接收）→ 回到 OPEN（待分配），管理员重新分派。 */
  @Transactional
  @Audited("拒收专家问题")
  public void rejectQuestion(Accounts.Actor actor, String id, Map<String, Object> b) {
    String why = required(b.get("note"), 400, "请填写拒收原因");
    int n = db.update(
        "update expert_question set state_code='OPEN',expert_id=null"
            + " where id=? and expert_id=? and state_code='ASSIGNED' and deleted=false",
        id, actor.getId());
    if (n != 1) {
      throw Accounts.conflict("只能拒收分派给自己的问题");
    }
    db.update("insert into expert_reply(question_id,author_id,body) values(?,?,?)",
        id, actor.getId(), "（专家拒收）" + why);
    notify(askerId(id), id, "专家暂时无法受理，管理员将重新分派：" + titleOfQuestion(id));
  }

  /** 专家要求补充材料：ACCEPTED（处理中）→ WAIT_SUPP（待补充）。 */
  @Transactional
  @Audited("要求补充材料")
  public void requestSupplement(Accounts.Actor actor, String id, Map<String, Object> b) {
    String body = required(b.get("body"), 2000, "请说明需要补充什么材料");
    int n = db.update(
        "update expert_question set state_code='WAIT_SUPP'"
            + " where id=? and expert_id=? and state_code='ACCEPTED' and deleted=false",
        id, actor.getId());
    if (n != 1) {
      throw Accounts.conflict("当前状态不能要求补充材料");
    }
    db.update("insert into expert_reply(question_id,author_id,body) values(?,?,?)",
        id, actor.getId(), "（需要补充材料）" + body);
    notify(askerId(id), id, "专家请你补充材料：" + titleOfQuestion(id));
  }

  /** 提问人补充材料：WAIT_SUPP（待补充）→ ACCEPTED（处理中），补充内容作为一条答复记录。 */
  @Transactional
  @Audited("补充问题材料")
  public void supplement(Accounts.Actor actor, String id, Map<String, Object> b) {
    String body = required(b.get("body"), 2000, "请填写补充内容");
    int n = db.update(
        "update expert_question set state_code='ACCEPTED'"
            + " where id=? and asker_id=? and state_code='WAIT_SUPP' and deleted=false",
        id, actor.getId());
    if (n != 1) {
      throw Accounts.conflict("当前状态不需要补充材料");
    }
    db.update("insert into expert_reply(question_id,author_id,body) values(?,?,?)",
        id, actor.getId(), "（提问人补充）" + body);
    // 补充材料提醒应发给受理专家，让专家继续处理
    String expertId =
        db.queryForObject("select expert_id from expert_question where id=?", String.class, id);
    if (expertId != null) {
      notify(expertId, id, "提问人已补充材料：" + titleOfQuestion(id));
    }
  }

  /** 专家答复：ACCEPTED（处理中）→ REPLIED（已答复），通知提问人。 */
  @Transactional
  @Audited("答复专家问题")
  public void reply(
      Accounts.Actor actor, String id, Map<String, Object> b) {
    String body = required(b.get("body"), 2000, "请填写答复内容");
    int n = db.update("""
        update expert_question set state_code='REPLIED'
        where id=? and expert_id=? and state_code in ('ACCEPTED','REPLIED') and deleted=false
        """, id, actor.getId());
    if (n != 1) {
      throw denied();
    }
    db.update(
        "insert into expert_reply(question_id,author_id,body) values(?,?,?)",
        id,
        actor.getId(),
        body);
    notify(askerId(id), id, "专家已答复你的问题：" + titleOfQuestion(id));
  }

  /** 提问人关闭问题：可选是否公开问答。 */
  @Audited("关闭专家问题")
  public void close(
      Accounts.Actor actor, String id, Map<String, Object> b) {
    boolean publicFlag = Boolean.TRUE.equals(b.get("publicFlag"));
    int n =
        db.update(
            "update expert_question set state_code='CLOSED',public_flag=? where id=? and asker_id=? and deleted=false",
            publicFlag,
            id,
            actor.getId());
    if (n != 1) {
      throw Accounts.conflict("只能关闭自己提出的问题");
    }
  }

  /** 批量归档我的帖子（逻辑删除，历史评论保留）。 */
  @Transactional
  @Audited("批量删除帖子")
  public Map<String, Object> deleteMyPosts(Accounts.Actor actor, List<String> ids) {
    int ok = 0;
    for (String id : ids) {
      ok +=
          db.update(
              "update post set deleted=true where id=? and author_id=? and deleted=false",
              text(id, 50), actor.getId());
    }
    return Map.of("okCount", ok, "failCount", ids.size() - ok);
  }

  /** 批量归档我提出的专家问题（逻辑删除）。 */
  @Transactional
  @Audited("批量删除专家问题")
  public Map<String, Object> deleteMyQuestions(Accounts.Actor actor, List<String> ids) {
    int ok = 0;
    for (String id : ids) {
      ok +=
          db.update(
              "update expert_question set deleted=true where id=? and asker_id=? and deleted=false",
              text(id, 50), actor.getId());
    }
    return Map.of("okCount", ok, "failCount", ids.size() - ok);
  }

  /** 读取问题附件的图片字节（没有附件返回 null）。 */
  public byte[] questionAttachment(Accounts.Actor actor, String id) {
    questionDetail(actor, id); // 复用可见性校验
    List<Map<String, Object>> rows =
        db.queryForList(
            "select attachment_data,attachment_mime from expert_question where id=?", id);
    return rows.isEmpty() ? null : (byte[]) rows.get(0).get("attachment_data");
  }

  private String titleOfQuestion(String qid) {
    return db.queryForObject("select title from expert_question where id=?", String.class, qid);
  }

  private String askerId(String qid) {
    return db.queryForObject("select asker_id from expert_question where id=?", String.class, qid);
  }
}
