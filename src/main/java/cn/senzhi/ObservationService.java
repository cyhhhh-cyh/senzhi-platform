package cn.senzhi;

import static cn.senzhi.Accounts.bad;
import static cn.senzhi.Accounts.conflict;
import static cn.senzhi.Accounts.denied;
import static cn.senzhi.Accounts.missing;

import cn.senzhi.store.NatureMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 观察记录服务：识别结果的保存、专家复核的状态流转、补充材料。
 * 刘子健负责（识图与专家复核）。
 *
 * 状态机：
 * SAVED（已保存）→ PENDING（待复核）→ CONFIRMED（专家确认）
 *                                   → MORE（需补材料）→ 观察者补充后回到 PENDING
 *                                   → UNRESOLVED（暂不能确定）
 * 机器识别候选（candidate 表）和专家结论（conclusion_id）分开保存，互不覆盖；
 * 每次状态变化都会写一条事件（review_event）并给对方法站内通知。
 */
@Service
public class ObservationService {

  private final NatureMapper store; // MyBatis 查询接口
  private final JdbcTemplate db; // 数据库操作

  public ObservationService(NatureMapper store, JdbcTemplate db) {
    this.store = store;
    this.db = db;
  }

  /** 创建观察记录：保存照片、模型候选、任务类型，初始状态 SAVED。整个过程一个事务。 */
  @Transactional
  public String create(
      Accounts.Actor actor,
      PhotoService.Photo photo,
      ClipClassifier.Result result,
      String note,
      String taskType) {
    return create(actor, photo, result, note, taskType,
        ClipClassifier.NAME, "已保存照片及本地模型的三个候选");
  }

  /** 新的辨识任务可以记录各自的结果来源和保存说明。 */
  @Transactional
  public String create(
      Accounts.Actor actor,
      PhotoService.Photo photo,
      ClipClassifier.Result result,
      String note,
      String taskType,
      String modelName,
      String savedMessage) {
    String id = UUID.randomUUID().toString();
    db.update(
        "insert into"
            + " observation(id,owner_id,note,sample_id,image_data,state_code,model_name,uncertain,"
            + " original_data,original_mime,task_type)"
            + " values(?,?,?,?,?,'SAVED',?,?,?,?,?)",
        id,
        actor.getId(),
        note,
        photo.getSample(),
        photo.getJpeg(),
        modelName,
        result.isUncertain(),
        photo.getOriginal(),
        photo.getMime(),
        taskType);
    // 保存模型返回的前三名候选（排名 + 物种 + 相似度）
    int rank = 1;
    for (ClipClassifier.Match cand : result.getCandidates()) {
      db.update(
          "insert into candidate values(?,?,?,?)",
          id,
          rank++,
          cand.getId(),
          cand.getSimilarity());
    }
    event(id, actor, "SAVED", savedMessage, null);
    return id;
  }

  /** 权限校验：只有本人、受理专家、管理员能看这条记录。 */
  public Map<String, Object> visible(String id, Accounts.Actor actor) {
    Map<String, Object> item = store.observation(id);
    if (item == null) {
      throw missing();
    }
    boolean owner = actor.getId().equals(item.get("owner_id"));
    boolean expert = actor.getId().equals(item.get("expert_id"));
    if (!owner && !expert && !"ADMIN".equals(actor.getRole())) {
      throw denied();
    }
    return item;
  }

  /** 详情 = 基本信息 + 候选列表 + 事件流水。 */
  public Map<String, Object> detail(String id, Accounts.Actor actor) {
    Map<String, Object> result = new LinkedHashMap<>(visible(id, actor));
    result.put("candidates", store.candidates(id));
    List<Map<String, Object>> events = store.history(id);
    for (Map<String, Object> event : events) {
      // MySQL 的 is not null 返回 0/1，JSP 里需要真布尔值
      event.put("has_photo", Accounts.truthy(event.get("has_photo")));
    }
    result.put("events", events);
    return result;
  }

  /** 写一条复核事件（谁、做了什么、说了什么、可选图片）。 */
  private void event(String id, Accounts.Actor actor, String type, String text, byte[] bytes) {
    db.update(
        "insert into review_event(observation_id,actor_id,event_type,body,image_data)"
            + " values(?,?,?,?,?)",
        id,
        actor.getId(),
        type,
        text,
        bytes);
  }

  /** 发站内通知。 */
  private void notify(String who, String id, String msg) {
    db.update("insert into notice(recipient,target_id,body) values(?,?,?)", who, id, msg);
  }

  /** 观察者申请复核：SAVED → PENDING，通知专家。 */
  @Transactional
  public void submit(String id, Accounts.Actor actor, String why) {
    Map<String, Object> row = visible(id, actor);
    if (!actor.getId().equals(row.get("owner_id"))) {
      throw denied();
    }
    // 只允许从 SAVED 发起；并发重复提交时 update 影响行数不是 1，直接报冲突
    int n =
        db.update(
            "update observation set"
                + " state_code='PENDING',expert_id='expert',updated_at=current_timestamp"
                + " where id=? and state_code='SAVED'",
            id);
    if (n != 1) {
      throw conflict("这条观察已经发起过复核，请刷新");
    }
    event(id, actor, "REQUEST", why.isBlank() ? "希望专家核对这条观察。" : why, null);
    notify("expert", id, actor.getName() + " 提交了一条待复核的观察");
  }

  /** 专家答复：CONFIRMED 确认物种 / MORE 要求补材料 / UNRESOLVED 暂不能确定。 */
  @Transactional
  public void reply(
      String id, Accounts.Actor actor, String action, String species, String opinion) {
    Map<String, Object> row = visible(id, actor);
    if (!"EXPERT".equals(actor.getRole()) || !actor.getId().equals(row.get("expert_id"))) {
      throw denied();
    }
    if (!Set.of("CONFIRMED", "MORE", "UNRESOLVED").contains(action)) {
      throw bad("请选择复核结论");
    }
    if ("CONFIRMED".equals(action) && (species == null || store.species(species) == null)) {
      throw bad("请选择确认的物种");
    }
    // 只能处理 PENDING 状态，防止重复答复
    int n =
        db.update(
            "update observation set state_code=?,conclusion_id=?,updated_at=current_timestamp"
                + " where id=? and state_code='PENDING' and expert_id=?",
            action,
            "CONFIRMED".equals(action) ? species : null,
            id,
            actor.getId());
    if (n != 1) {
      throw conflict("观察状态已更新，请刷新");
    }
    event(id, actor, action, opinion, null);
    notify(
        (String) row.get("owner_id"),
        id,
        "MORE".equals(action) ? "专家希望你补充观察材料" : "专家已答复你的观察");
  }

  /** 观察者补充材料：MORE → PENDING，再请专家复核。 */
  @Transactional
  public void supplement(String id, Accounts.Actor actor, String text, byte[] image) {
    Map<String, Object> row = visible(id, actor);
    if (!actor.getId().equals(row.get("owner_id"))) {
      throw denied();
    }
    int n =
        db.update(
            "update observation set state_code='PENDING',updated_at=current_timestamp"
                + " where id=? and state_code='MORE'",
            id);
    if (n != 1) {
      throw conflict("此观察目前不需要补充");
    }
    event(id, actor, "SUPPLEMENT", text, image);
    notify((String) row.get("expert_id"), id, "观察者已补充材料，请再次复核");
  }

  /** 原始上传文件（下载用）。 */
  public static class Original {
    private final byte[] data;
    private final String mime;

    public Original(byte[] data, String mime) {
      this.data = data;
      this.mime = mime;
    }

    public byte[] getData() {
      return data;
    }

    public String getMime() {
      return mime;
    }
  }

  /** 取原始上传文件（任务书要求：不得覆盖原始识别结果，原图单独保留）。 */
  public Original original(String id, Accounts.Actor actor) {
    visible(id, actor);
    List<Original> rows =
        db.query(
            "select original_data,original_mime from observation where id=? and original_data is"
                + " not null",
            (rs, n) -> new Original(rs.getBytes(1), rs.getString(2)),
            id);
    if (rows.isEmpty()) {
      throw missing();
    }
    return rows.get(0);
  }

  /** 显示用图片：event 为空取记录主图，否则取某次补充材料的图片。 */
  public byte[] image(String id, Accounts.Actor actor, Long event) {
    visible(id, actor);
    if (event == null) {
      return db.queryForObject("select image_data from observation where id=?", byte[].class, id);
    }
    List<byte[]> list =
        db.query(
            "select image_data from review_event where observation_id=? and id=? and image_data is"
                + " not null",
            (rs, n) -> rs.getBytes(1),
            id,
            event);
    if (list.isEmpty()) {
      throw missing();
    }
    return list.get(0);
  }
}
