package cn.senzhi.identify;

import static cn.senzhi.Accounts.bad;
import static cn.senzhi.Accounts.missing;
import static cn.senzhi.Accounts.text;

import cn.senzhi.Accounts;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/** 知音的辨识与保存逻辑，供原接口和 JSP 控制器一起调用。 */
@Service
public class SoundRecognitionService {
  private static final String MODEL = "模拟接口（演示样例，非真实声谱分析）";
  private static final String[][] PRESETS = {
    {
      "白头鹎|Pycnonotus sinensis|0.86|鸣声清脆多音节，常在城市绿地出现",
      "麻雀|Passer montanus|0.71|短促唧喳声",
      "普通翠鸟|Alcedo atthis|0.58|尖锐单音节哨音"
    },
    {
      "普通翠鸟|Alcedo atthis|0.84|短促尖锐的哨声",
      "白头鹎|Pycnonotus sinensis|0.69|鸣声多音节",
      "家燕|Hirundo rustica|0.55|轻快颤音"
    },
    {
      "家燕|Hirundo rustica|0.87|轻快而细碎的颤音",
      "麻雀|Passer montanus|0.66|短促唧喳",
      "戴胜|Upupa epops|0.53|低沉的“呼—呼”声"
    }
  };

  private final JdbcTemplate db;
  private final ObjectMapper json;

  /** Spring 提供查库和处理 JSON 的工具。 */
  public SoundRecognitionService(JdbcTemplate db, ObjectMapper json) {
    this.db = db;
    this.json = json;
  }

  /** 读入的录音内容，以及播放器需要的格式、文件名和样例编号。 */
  public record Audio(byte[] data, String mime, String fileName, String sample) {}

  /** 读取上传录音或内置样例。文件头决定播放器使用的类型。 */
  public Audio read(MultipartFile file, String sample) {
    boolean hasFile = file != null && !file.isEmpty();
    boolean hasSample = sample != null && !sample.isBlank();
    if (hasFile == hasSample) {
      throw bad("请上传一个音频文件或选择一段演示录音");
    }

    try {
      if (hasSample) {
        if (!List.of("bird-1", "bird-2", "bird-3").contains(sample)) {
          throw bad("未知的演示音频");
        }
        String fileName = sample + ".wav";
        try (InputStream input =
            new ClassPathResource("static/audio/" + fileName).getInputStream()) {
          return new Audio(input.readAllBytes(), "audio/wav", fileName, sample);
        }
      }
      if (file.getSize() > 10 * 1024 * 1024L) {
        throw bad("音频超过 10 MB");
      }
      byte[] data = file.getBytes();
      return new Audio(data, mimeType(data), text(file.getOriginalFilename(), 200), null);
    } catch (IOException e) {
      throw bad("音频无法读取");
    }
  }

  /** 检查文件开头的字节，判断录音是 WAV、MP3 还是 WebM。 */
  private String mimeType(byte[] data) {
    if (data.length >= 12
        && data[0] == 'R'
        && data[1] == 'I'
        && data[2] == 'F'
        && data[3] == 'F'
        && data[8] == 'W'
        && data[9] == 'A'
        && data[10] == 'V'
        && data[11] == 'E') {
      return "audio/wav";
    }

    boolean id3 = data.length >= 10 && data[0] == 'I' && data[1] == 'D' && data[2] == '3';
    boolean mp3Frame = data.length >= 4 && (data[0] & 0xff) == 0xff && (data[1] & 0xe0) == 0xe0;
    if (id3 || mp3Frame) {
      return "audio/mpeg";
    }
    if (data.length >= 4
        && data[0] == 0x1a
        && data[1] == 0x45
        && (data[2] & 0xff) == 0xdf
        && (data[3] & 0xff) == 0xa3) {
      return "audio/webm";
    }

    throw bad("请选择有效的 WAV、MP3 或 WebM 音频");
  }

  /** 根据样例或音频内容选出固定的模拟候选，再把录音和结果保存到知音表。 */
  public String identify(Accounts.Actor actor, Audio audio) {
    int index;
    if (audio.sample() != null) {
      index = List.of("bird-1", "bird-2", "bird-3").indexOf(audio.sample());
    } else {
      int hash = 0;
      for (byte value : audio.data()) {
        hash = (hash * 31 + value) & 0x7fffffff;
      }
      index = hash % PRESETS.length;
    }
    ArrayNode candidates = json.createArrayNode();

    for (String preset : PRESETS[index]) {
      String[] fields = preset.split("\\|", 4);
      candidates
          .addObject()
          .put("name", fields[0])
          .put("latin", fields[1])
          .put("score", Double.parseDouble(fields[2]))
          .put("note", fields[3]);
    }
    String id = UUID.randomUUID().toString();
    db.update(
        "insert into sound_task(id,owner_id,audio_data,mime,file_name,candidates,model_name,uncertain)"
            + " values(?,?,?,?,?,?,?,false)",
        id,
        actor.getId(),
        audio.data(),
        audio.mime(),
        audio.fileName(),
        candidates.toString(),
        MODEL);

    return id;
  }

  /** 把数据库中保存的 JSON 字符串读成候选列表。 */
  public JsonNode readCandidates(String value) {
    try {
      JsonNode items = json.readTree(value);
      if (items != null && items.isArray()) {
        return items;
      }
    } catch (JsonProcessingException e) {
      // 旧记录即使无法解析候选，音频仍然可以播放。
    }
    return json.createArrayNode();
  }

  /** 供旧知音的保存入口使用，观察说明按默认规则生成。 */
  @Transactional
  public String saveObservation(Accounts.Actor actor, String soundId) {
    return saveObservation(actor, soundId, "");
  }

  /** 将知音结果保存为一条带录音的观察，重复保存时返回已有记录。 */
  @Transactional
  public String saveObservation(Accounts.Actor actor, String soundId, String note) {
    List<Map<String, Object>> rows =
        db.queryForList(
            "select file_name,candidates,model_name,uncertain from sound_task"
                + " where id=? and owner_id=? and deleted=false for update",
            soundId,
            actor.getId());
    if (rows.isEmpty()) {
      throw missing();
    }

    List<String> saved =
        db.queryForList(
            "select id from observation where sound_task_id=? and deleted=false",
            String.class,
            soundId);
    if (!saved.isEmpty()) {
      return saved.get(0);
    }

    Map<String, Object> task = rows.get(0);
    String id = UUID.randomUUID().toString();
    String observationNote = note.isBlank() ? "知音记录：" + task.get("file_name") : note;
    db.update(
        "insert into observation(id,owner_id,note,state_code,model_name,uncertain,task_type,sound_task_id)"
            + " values(?,?,?,'SAVED',?,?,'SOUND',?)",
        id,
        actor.getId(),
        observationNote,
        task.get("model_name"),
        task.get("uncertain"),
        soundId);
    // 用拉丁学名找到图鉴中的物种编号，再保存到观察候选表。
    int rank = 1;

    for (JsonNode candidate : readCandidates((String) task.get("candidates"))) {
      List<String> speciesIds =
          db.queryForList(
              "select id from species where latin=? order by id limit 1",
              String.class,
              candidate.path("latin").asText());
      if (!speciesIds.isEmpty()) {
        db.update(
            "insert into candidate(observation_id,rank_no,species_id,similarity) values(?,?,?,?)",
            id,
            rank,
            speciesIds.get(0),
            candidate.path("score").asDouble());
        rank++;
      }
    }
    db.update(
        "insert into review_event(observation_id,actor_id,event_type,body) values(?,?,'SAVED',?)",
        id,
        actor.getId(),
        "已保存声音辨识结果");

    return id;
  }
}
