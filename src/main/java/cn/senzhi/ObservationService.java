package cn.senzhi;

import static cn.senzhi.Accounts.*;

import cn.senzhi.store.NatureMapper;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ObservationService {
  private final NatureMapper store;
  private final JdbcTemplate db;

  public ObservationService(NatureMapper store, JdbcTemplate db) {
    this.store = store;
    this.db = db;
  }

  @Transactional
  public String create(
      Actor actor, PhotoService.Photo photo, ClipClassifier.Result result, String note,
      String taskType) {
    String id = UUID.randomUUID().toString();
    db.update(
        "insert into"
            + " observation(id,owner_id,note,sample_id,image_data,state_code,model_name,uncertain,original_data,original_mime,task_type)"
            + " values(?,?,?,?,?,'SAVED',?,?,?,?,?)",
        id,
        actor.id(),
        note,
        photo.sample(),
        photo.jpeg(),
        ClipClassifier.NAME,
        result.uncertain(),
        photo.original(),
        photo.mime(),
        taskType);
    int rank = 1;
    for (var cand : result.candidates())
      db.update("insert into candidate values(?,?,?,?)", id, rank++, cand.id(), cand.similarity());
    event(id, actor, "SAVED", "已保存照片及本地模型的三个候选", null);
    return id;
  }

  public Map<String, Object> visible(String id, Actor actor) {
    var item = store.observation(id);
    if (item == null) throw missing();
    if (!actor.id().equals(item.get("owner_id"))
        && !actor.id().equals(item.get("expert_id"))
        && !"ADMIN".equals(actor.role())) throw denied();
    return item;
  }

  public Map<String, Object> detail(String id, Actor actor) {
    var result = new LinkedHashMap<String, Object>(visible(id, actor));
    result.put("candidates", store.candidates(id));
    result.put("events", store.history(id));
    return result;
  }

  private void event(String id, Actor a, String type, String text, byte[] bytes) {
    db.update(
        "insert into review_event(observation_id,actor_id,event_type,body,image_data)"
            + " values(?,?,?,?,?)",
        id,
        a.id(),
        type,
        text,
        bytes);
  }

  private void notify(String who, String id, String msg) {
    db.update("insert into notice(recipient,target_id,body) values(?,?,?)", who, id, msg);
  }

  @Transactional
  public void submit(String id, Actor actor, String why) {
    var row = visible(id, actor);
    if (!actor.id().equals(row.get("owner_id"))) throw denied();
    int n =
        db.update(
            "update observation set"
                + " state_code='PENDING',expert_id='expert',updated_at=current_timestamp where id=?"
                + " and state_code='SAVED'",
            id);
    if (n != 1) throw conflict("这条观察已经发起过复核，请刷新");
    event(id, actor, "REQUEST", why.isBlank() ? "希望专家核对这条观察。" : why, null);
    notify("expert", id, actor.name() + " 提交了一条待复核的观察");
  }

  @Transactional
  public void reply(String id, Actor actor, String action, String species, String opinion) {
    var row = visible(id, actor);
    if (!actor.role().equals("EXPERT") || !actor.id().equals(row.get("expert_id"))) throw denied();
    if (!Set.of("CONFIRMED", "MORE", "UNRESOLVED").contains(action)) throw bad("请选择复核结论");
    if (action.equals("CONFIRMED") && (species == null || store.species(species) == null))
      throw bad("请选择确认的物种");
    int n =
        db.update(
            "update observation set state_code=?,conclusion_id=?,updated_at=current_timestamp where"
                + " id=? and state_code='PENDING' and expert_id=?",
            action,
            action.equals("CONFIRMED") ? species : null,
            id,
            actor.id());
    if (n != 1) throw conflict("观察状态已更新，请刷新");
    event(id, actor, action, opinion, null);
    notify((String) row.get("owner_id"), id, action.equals("MORE") ? "专家希望你补充观察材料" : "专家已答复你的观察");
  }

  @Transactional
  public void supplement(String id, Actor actor, String text, byte[] image) {
    var row = visible(id, actor);
    if (!actor.id().equals(row.get("owner_id"))) throw denied();
    int n =
        db.update(
            "update observation set state_code='PENDING',updated_at=current_timestamp where id=?"
                + " and state_code='MORE'",
            id);
    if (n != 1) throw conflict("此观察目前不需要补充");
    event(id, actor, "SUPPLEMENT", text, image);
    notify((String) row.get("expert_id"), id, "观察者已补充材料，请再次复核");
  }

  public record Original(byte[] data, String mime) {}

  public Original original(String id, Actor actor) {
    visible(id, actor);
    var rows =
        db.query(
            "select original_data,original_mime from observation where id=? and original_data is"
                + " not null",
            (rs, n) -> new Original(rs.getBytes(1), rs.getString(2)),
            id);
    if (rows.isEmpty()) throw missing();
    return rows.get(0);
  }

  public byte[] image(String id, Actor actor, Long event) {
    visible(id, actor);
    if (event == null)
      return db.queryForObject("select image_data from observation where id=?", byte[].class, id);
    var list =
        db.query(
            "select image_data from review_event where observation_id=? and id=? and image_data is"
                + " not null",
            (rs, n) -> rs.getBytes(1),
            id,
            event);
    if (list.isEmpty()) throw missing();
    return list.get(0);
  }
}
