package cn.senzhi;

import static cn.senzhi.Accounts.bad;
import static cn.senzhi.Accounts.require;
import static cn.senzhi.Accounts.text;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.core.io.ClassPathResource;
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
  private final ObjectMapper json;

  public SoundApi(JdbcTemplate db, ObservationService observations, ObjectMapper json) {
    this.db = db;
    this.observations = observations;
    this.json = json;
  }

  /** 三个内置演示音频对应的“模拟辨识结果”（bird-1/2/3 各一行）。 */
  private static final String[][] PRESET_CANDIDATES = {
    {"白头鹎|Pycnonotus sinensis|0.86|鸣声清脆多音节，常在城市绿地出现", "麻雀|Passer montanus|0.71|短促唧喳声", "普通翠鸟|Alcedo atthis|0.58|尖锐单音节哨音"},
    {"普通翠鸟|Alcedo atthis|0.84|短促尖锐的哨声", "白头鹎|Pycnonotus sinensis|0.69|鸣声多音节", "家燕|Hirundo rustica|0.55|轻快颤音"},
    {"家燕|Hirundo rustica|0.87|轻快而细碎的颤音", "麻雀|Passer montanus|0.66|短促唧喳", "戴胜|Upupa epops|0.53|低沉的“呼—呼”声"},
  };

  /** 把候选数组拼成 JSON 字符串存库。 */
  private static String candidatesJson(String[] arr) {
    StringBuilder sb = new StringBuilder("[");
    for (int i = 0; i < arr.length; i++) {
      if (i > 0) {
        sb.append(",");
      }
      sb.append("{\"name\":\"")
          .append(arr[i].split("\\|")[0])
          .append("\",\"latin\":\"")
          .append(arr[i].split("\\|")[1])
          .append("\",\"score\":")
          .append(arr[i].split("\\|")[2])
          .append(",\"note\":\"")
          .append(arr[i].split("\\|")[3])
          .append("\"}");
    }
    sb.append("]");
    return sb.toString();
  }

  /**
   * 提交辨识：支持上传音频文件（WAV/MP3/WebM，≤10MB）或选内置演示音频。
   * 上传的文件按内容哈希映射到一组预设结果（可重复验证），并标注模拟。
   */
  @PostMapping("/identify")
  @Transactional
  @Audited("声音辨识")
  public Map<String, Object> identify(
      HttpServletRequest r,
      @RequestParam(required = false) MultipartFile file,
      @RequestParam(required = false) String sample) {
    Accounts.Actor actor = require(r);
    boolean hasFile = file != null && !file.isEmpty();
    if (!hasFile && (sample == null || sample.isBlank())) {
      throw bad("请上传音频或选择演示音频");
    }
    if (hasFile && sample != null && !sample.isBlank()) {
      throw bad("上传音频和演示音频只能选一个");
    }

    byte[] data;
    String mime;
    String fileName;
    String presetKey;
    try {
      if (!hasFile) {
        // 内置演示音频
        if (!List.of("bird-1", "bird-2", "bird-3").contains(sample)) {
          throw bad("未知的演示音频");
        }
        try (InputStream in = new ClassPathResource("static/audio/" + sample + ".wav").getInputStream()) {
          data = in.readAllBytes();
        }
        mime = "audio/wav";
        fileName = sample + ".wav";
        presetKey = sample;
      } else {
        // 校验类型与大小
        String contentType = file.getContentType() == null ? "" : file.getContentType();
        String name = file.getOriginalFilename() == null ? "audio" : file.getOriginalFilename().toLowerCase();
        boolean okType =
            contentType.contains("wav") || contentType.contains("mpeg")
                || contentType.contains("webm") || name.endsWith(".wav")
                || name.endsWith(".mp3") || name.endsWith(".webm");
        if (!okType) {
          throw bad("请上传 WAV、MP3 或 WebM 音频");
        }
        if (file.getSize() > 10 * 1024 * 1024L) {
          throw bad("音频超过 10 MB");
        }
        data = file.getBytes();
        mime = contentType.isBlank() ? "audio/wav" : contentType;
        fileName = file.getOriginalFilename() == null ? "upload" : file.getOriginalFilename();
        // 模拟接口：按内容哈希选一组预设结果，保证同一文件结果可重复
        int hash = 0;
        for (byte b : data) {
          hash = (hash * 31 + b) & 0x7fffffff;
        }
        presetKey = "bird-" + ((hash % 3) + 1);
      }
    } catch (java.io.IOException e) {
      throw bad("音频无法读取");
    }

    String[] preset = PRESET_CANDIDATES[Integer.parseInt(presetKey.substring(5)) - 1];
    String id = UUID.randomUUID().toString();
    db.update(
        "insert into sound_task(id,owner_id,audio_data,mime,file_name,candidates,model_name,uncertain)"
            + " values(?,?,?,?,?,?,?,?)",
        id,
        actor.getId(),
        data,
        mime,
        text(fileName, 200),
        candidatesJson(preset),
        "模拟接口（演示样例，非真实声谱分析）",
        false);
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
    out.put("candidateList", readCandidates((String) out.get("candidates")));
    return out;
  }

  /** 把数据库里的候选 JSON 转为数组。 */
  private JsonNode readCandidates(String value) {
    try {
      JsonNode candidates = json.readTree(value);
      if (candidates.isArray()) {
        return candidates;
      }
    } catch (JsonProcessingException e) {
      // 无法解析旧结果时仍允许查看音频。
    }
    return json.createArrayNode();
  }

  /** 把本人一次知音辨识保存到「我的观察」。 */
  @PostMapping("/tasks/{id}/save-observation")
  @Transactional
  @Audited("保存声音观察")
  public Map<String, String> saveObservation(HttpServletRequest r, @PathVariable String id) {
    Accounts.Actor actor = require(r);
    // 锁住这条辨识，等保存完成后再处理同一个辨识的下一次点击。
    List<Map<String, Object>> tasks = db.queryForList(
        "select file_name,candidates,model_name,uncertain from sound_task"
            + " where id=? and owner_id=? and deleted=false for update",
        id, actor.getId());
    if (tasks.isEmpty()) {
      throw Accounts.missing();
    }
    List<String> saved = db.queryForList(
        "select id from observation where sound_task_id=? and deleted=false",
        String.class, id);
    if (!saved.isEmpty()) {
      return Map.of("id", saved.get(0));
    }

    Map<String, Object> task = tasks.get(0);
    String observationId = UUID.randomUUID().toString();
    // 观察记录保存辨识编号，播放时通过它取原音频。
    db.update(
        "insert into observation(id,owner_id,note,state_code,model_name,uncertain,task_type,sound_task_id)"
            + " values(?,?,?,'SAVED',?,?,'SOUND',?)",
        observationId, actor.getId(), "知音记录：" + task.get("file_name"),
        task.get("model_name"), task.get("uncertain"), id);

    // 用学名查到图鉴里的物种编号，再保存候选的顺序和分值。
    int rank = 1;
    for (JsonNode candidate : readCandidates((String) task.get("candidates"))) {
      List<String> speciesIds = db.queryForList(
          "select id from species where latin=? order by id limit 1",
          String.class, candidate.path("latin").asText());
      if (!speciesIds.isEmpty()) {
        db.update("insert into candidate(observation_id,rank_no,species_id,similarity) values(?,?,?,?)",
            observationId, rank, speciesIds.get(0), candidate.path("score").asDouble());
        rank++;
      }
    }
    db.update("insert into review_event(observation_id,actor_id,event_type,body) values(?,?,'SAVED',?)",
        observationId, actor.getId(), "已保存声音辨识结果");
    return Map.of("id", observationId);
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
