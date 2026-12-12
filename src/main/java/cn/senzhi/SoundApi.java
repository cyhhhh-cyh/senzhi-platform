package cn.senzhi;

import static cn.senzhi.Accounts.bad;
import static cn.senzhi.Accounts.require;
import static cn.senzhi.Accounts.text;

import cn.senzhi.identify.SoundRecognitionService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 * 知音：声音上传与辨识（刘子健负责）。
 *
 * 任务书允许“可重复验证的模拟接口”：本模块用预置样例返回预设候选，
 * 界面上明确标注“模拟辨识”，真实声谱分析列为扩展功能。
 * 流程：上传/选样 → 试听 → 提交辨识 → 查看候选 → 保存为观察记录。
 */
@RestController
@RequestMapping("/api/sound")
public class SoundApi {

  private final JdbcTemplate db;
  private final ObservationService observations;
  private final SoundRecognitionService sounds;

  public SoundApi(JdbcTemplate db, ObservationService observations, SoundRecognitionService sounds) {
    this.db = db;
    this.observations = observations;
    this.sounds = sounds;
  }

  @PostMapping("/identify")
  @Transactional
  @Audited("声音辨识")
  public Map<String, Object> identify(
      HttpServletRequest r,
      @RequestParam(required = false) MultipartFile file,
      @RequestParam(required = false) String sample) {
    Accounts.Actor actor = require(r);
    String id = sounds.identify(actor, sounds.read(file, sample));
    return buildDetail(id, actor);
  }

  /** 我的声音辨识历史。 */
  @GetMapping("/tasks")
  public List<Map<String, Object>> tasks(HttpServletRequest r) {
    Accounts.Actor actor = require(r);
    return db.queryForList(
        "select id,file_name,model_name,uncertain,candidates,"
            + " formatdatetime(created_at,'yyyy-MM-dd HH:mm') as created"
            + " from sound_task where owner_id=? and deleted=false order by created_at desc,id desc",
        actor.getId());
  }

  /** 单条辨识详情。 */
  @GetMapping("/tasks/{id}")
  public Map<String, Object> detail(HttpServletRequest r, @PathVariable String id) {
    Accounts.Actor actor = require(r);
    return buildDetail(id, actor);
  }

  /** 拼详情：基本信息 + 解析好的候选数组。 */
  private Map<String, Object> buildDetail(String id, Accounts.Actor actor) {
    List<Map<String, Object>> rows =
        db.queryForList(
            "select id,file_name,model_name,uncertain,candidates,"
                + " formatdatetime(created_at,'yyyy-MM-dd HH:mm') as created"
                + " from sound_task where id=? and owner_id=? and deleted=false",
            id,
            actor.getId());
    if (rows.isEmpty()) {
      throw Accounts.missing();
    }
    Map<String, Object> out = new LinkedHashMap<>(rows.get(0));
    out.put("candidateList", sounds.readCandidates((String) out.get("candidates")));
    return out;
  }

  @PostMapping("/tasks/{id}/save-observation")
  @Audited("保存声音观察")
  public Map<String, String> saveObservation(HttpServletRequest r, @PathVariable String id) {
    return Map.of("id", sounds.saveObservation(require(r), id));
  }

  /** 播放音频（浏览器 <audio> 直接引用）。 */
  @GetMapping("/tasks/{id}/audio")
  public ResponseEntity<byte[]> audio(HttpServletRequest r, @PathVariable String id) {
    Accounts.Actor actor = require(r);
    List<Map<String, Object>> rows =
        db.queryForList(
            "select audio_data,mime from sound_task where id=? and owner_id=? and deleted=false",
            id,
            actor.getId());
    return audioResponse(rows);
  }

  /** 能查看观察详情的用户可以播放该观察关联的音频。 */
  @GetMapping("/observations/{id}/audio")
  public ResponseEntity<byte[]> observationAudio(HttpServletRequest r, @PathVariable String id) {
    Map<String, Object> observation = observations.visible(id, require(r));
    List<Map<String, Object>> rows = db.queryForList(
        "select audio_data,mime from sound_task where id=?", observation.get("sound_task_id"));
    return audioResponse(rows);
  }

  private ResponseEntity<byte[]> audioResponse(List<Map<String, Object>> rows) {
    if (rows.isEmpty()) {
      throw Accounts.missing();
    }
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(String.valueOf(rows.get(0).get("mime"))))
        .cacheControl(CacheControl.noStore())
        .body((byte[]) rows.get(0).get("audio_data"));
  }

  /** 批量删除我的辨识历史（逻辑删除）。 */
  @PostMapping("/tasks/batch-delete")
  @Transactional
  @Audited("批量删除声音辨识")
  public Map<String, Object> deleteTasks(HttpServletRequest r, @RequestBody Map<String, Object> b) {
    Accounts.Actor actor = require(r);
    Object ids = b.get("ids");
    if (!(ids instanceof List) || ((List<?>) ids).isEmpty() || ((List<?>) ids).size() > 200) {
      throw bad("请先勾选要删除的记录");
    }
    List<Map<String, Object>> results = new ArrayList<>();
    int ok = 0;
    for (Object raw : (List<?>) ids) {
      String id = text(raw, 50);
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("id", id);
      int n =
          db.update(
              "update sound_task set deleted=true where id=? and owner_id=? and deleted=false",
              id,
              actor.getId());
      if (n != 1) {
        item.put("ok", false);
        item.put("reason", "记录不存在或已删除");
      } else {
        item.put("ok", true);
        ok++;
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
