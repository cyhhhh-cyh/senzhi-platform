package cn.senzhi.identify;

import static cn.senzhi.Accounts.bad;
import static cn.senzhi.Accounts.conflict;
import static cn.senzhi.Accounts.missing;
import static cn.senzhi.Accounts.text;

import cn.senzhi.Accounts;
import cn.senzhi.ClipClassifier;
import cn.senzhi.ObservationService;
import cn.senzhi.PhotoService;
import cn.senzhi.store.IdentifyTaskMapper;
import cn.senzhi.store.NatureMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/** 管理 JSP 识图和知音的任务，保存观察时调用项目已有服务。 */
@Service
public class IdentifyService {
  private static final Logger log = LoggerFactory.getLogger(IdentifyService.class);
  private static final Set<String> IMAGE_TYPES = Set.of("ANIMAL", "PLANT", "INDIVIDUAL", "COUNT");
  private static final List<String> INDIVIDUAL_SAMPLES = List.of("kingfisher", "hoopoe", "mallard");

  private final JdbcTemplate db;
  private final IdentifyTaskMapper tasks;
  private final NatureMapper catalog;
  private final PhotoService photos;
  private final ClipClassifier classifier;
  private final SoundRecognitionService sounds;
  private final ObservationService observations;
  private final TransactionTemplate transactions;
  private final ObjectMapper json;

  /** Spring 提供查库、读文件、辨识和保存观察需要用到的对象。 */
  public IdentifyService(
      JdbcTemplate db,
      IdentifyTaskMapper tasks,
      NatureMapper catalog,
      PhotoService photos,
      ClipClassifier classifier,
      SoundRecognitionService sounds,
      ObservationService observations,
      TransactionTemplate transactions,
      ObjectMapper json) {
    this.db = db;
    this.tasks = tasks;
    this.catalog = catalog;
    this.photos = photos;
    this.classifier = classifier;
    this.sounds = sounds;
    this.observations = observations;
    this.transactions = transactions;
    this.json = json;
  }

  /** 游客试用只计算候选，从图鉴读取物种信息。 */
  public Map<String, Object> trial(MultipartFile file, String sample) {
    PhotoService.Photo photo =
        "seed-closeup".equals(sample) && (file == null || file.isEmpty())
            ? photos.readSeedSample()
            : photos.read(file, sample);
    ClipClassifier.Result result = classifier.predict(photo.getPixels());
    List<Map<String, Object>> candidates = new ArrayList<>();

    for (ClipClassifier.Match match : result.getCandidates()) {
      Map<String, Object> species = catalog.species(match.getId());
      if (species != null) {
        Map<String, Object> candidate = new LinkedHashMap<>(species);
        candidate.put("similarity", match.getSimilarity());
        candidates.add(candidate);
      }
    }

    return Map.of(
        "model",
        ClipClassifier.NAME,
        "uncertain",
        result.isUncertain(),
        "trial",
        true,
        "candidates",
        candidates);
  }

  /** 根据任务类型读取并检查图片或录音，然后新建任务。 */
  public String upload(
      Accounts.Actor actor,
      String type,
      MultipartFile file,
      String sample,
      String note) {
    return upload(actor, type, file, sample, note, null, null);
  }

  /** 上传（带可选经纬度）。 */
  public String upload(
      Accounts.Actor actor,
      String type,
      MultipartFile file,
      String sample,
      String note,
      Double lat,
      Double lng) {
    if ("SOUND".equals(type)) {
      SoundRecognitionService.Audio audio = sounds.read(file, sample);
      return createTask(
          actor,
          type,
          audio.fileName(),
          audio.mime(),
          audio.data(),
          audio.sample(),
          note,
          lat,
          lng);
    }
    if (!IMAGE_TYPES.contains(type)) {
      throw bad("请选择一个识别任务类型");
    }
    if ("seed-closeup".equals(sample) && (file == null || file.isEmpty())) {
      PhotoService.Photo photo = photos.readSeedSample();
      String description = text(note, 1200);
      if (description.isBlank()) {
        description = "种子特写 · 摄影 Douglas Goldman，CC BY-SA，iNaturalist 照片 343545534。";
      }
      return createTask(
          actor,
          type,
          "种子特写.jpg",
          photo.getMime(),
          photo.getOriginal(),
          null,
          description,
          lat,
          lng);
    }

    PhotoService.Photo photo = photos.read(file, sample);
    String fileName =
        photo.getSample() == null
            ? text(file.getOriginalFilename(), 200)
            : photo.getSample() + ".jpg";

    return createTask(
        actor,
        type,
        fileName,
        photo.getMime(),
        photo.getOriginal(),
        photo.getSample(),
        note,
        lat,
        lng);
  }

  /** 生成任务编号，把文件和说明以“待处理”状态写入任务表。 */
  private String createTask(
      Accounts.Actor actor,
      String type,
      String fileName,
      String mime,
      byte[] data,
      String sample,
      String note) {
    return createTask(actor, type, fileName, mime, data, sample, note, null, null);
  }

  /** 建任务（可带可选经纬度，保存观察时一起写入，供“观察记录地理分布”使用）。 */
  private String createTask(
      Accounts.Actor actor,
      String type,
      String fileName,
      String mime,
      byte[] data,
      String sample,
      String note,
      Double lat,
      Double lng) {
    String taskId = UUID.randomUUID().toString();
    db.update(
        """
        insert into identify_task(id,owner_id,task_type,file_name,mime,media_data,sample_id,note,status_code,lat,lng)
        values(?,?,?,?,?,?,?,?,'PENDING',?,?)
        """,
        taskId,
        actor.getId(),
        type,
        fileName.isBlank() ? "上传的文件" : fileName,
        mime,
        data,
        sample,
        text(note, 1200),
        lat,
        lng);
    return taskId;
  }

  /** 上传者可查看自己的任务，其他人按关联观察的权限查看。 */
  public IdentifyTask detail(String id, Accounts.Actor actor) {
    IdentifyTask task = tasks.find(id);
    if (task == null) {
      throw missing();
    }
    if (task.getOwnerId().equals(actor.getId())) {
      return task;
    }

    String observationId = task.getObservationId();
    if (observationId == null) {
      throw missing();
    }

    observations.visible(observationId, actor);

    return task;
  }

  /** 执行辨识和保存观察时，确认这条任务属于当前账号。 */
  private IdentifyTask ownTask(String id, Accounts.Actor actor) {
    IdentifyTask task = tasks.find(id);
    if (task == null || !task.getOwnerId().equals(actor.getId())) {
      throw missing();
    }
    return task;
  }

  /** 将当前账号勾选的新旧记录从个人历史列表移除。 */
  @Transactional
  public int removeHistory(Accounts.Actor actor, List<String> taskIds, List<String> soundIds) {
    int count = taskIds.size() + soundIds.size();
    if (count == 0) {
      throw bad("请先勾选要删除的辨识记录");
    }
    if (count > 20) {
      throw bad("一次最多删除本页的 20 条辨识记录");
    }

    int removed = 0;
    if (!taskIds.isEmpty()) {
      removed = tasks.hideHistory(actor.getId(), taskIds);
    }
    if (!soundIds.isEmpty()) {
      removed += tasks.hideLegacySoundHistory(actor.getId(), soundIds);
    }

    return removed;
  }

  /** 按顺序从任务、知音记录和观察记录里取出第一个有内容的文件。 */
  public byte[] media(IdentifyTask task) {
    return db.queryForObject(
        """
        select coalesce(t.media_data,s.audio_data,o.original_data) as media
        from identify_task t
        left join sound_task s on s.id=t.sound_task_id
        left join observation o on o.id=t.observation_id
        where t.id=?
        """,
        (rs, row) -> rs.getBytes("media"),
        task.getId());
  }

  /** 先提交“处理中”，再推理。超过五分钟的处理可重新开始。 */
  public void run(String taskId, Accounts.Actor actor) {
    IdentifyTask task = ownTask(taskId, actor);
    // 每次处理都有自己的编号，写回成功或失败时只更新当前这一次。
    String attemptId = UUID.randomUUID().toString();
    int updatedRows =
        db.update(
            """
        update identify_task set status_code='RUNNING',attempt_id=?,error_message=null,
          updated_at=current_timestamp
        where id=? and owner_id=? and (status_code in ('PENDING','FAILED') or
          (status_code='RUNNING' and updated_at < date_sub(current_timestamp, interval 5 minute)))
        """,
            attemptId,
            taskId,
            actor.getId());
    if (updatedRows != 1) {
      return;
    }

    try {
      byte[] mediaData = media(task);
      String imageResultJson;
      if (task.isSound()) {
        imageResultJson = null;
      } else {
        Map<String, Object> imageResult = recognizeImage(task, mediaData);
        imageResultJson = encode(imageResult);
      }
      transactions.executeWithoutResult(
          status -> finish(task, actor, attemptId, mediaData, imageResultJson));
    } catch (ResponseStatusException e) {
      failTask(taskId, attemptId, text(e.getReason(), 250));
    } catch (RuntimeException e) {
      log.warn("识别任务 {} 处理失败", taskId, e);
      failTask(taskId, attemptId, "识别暂时失败，请重试");
    }
  }

  /** 保存图片辨识结果或关联知音记录，并把任务标成成功。 */
  private void finish(
      IdentifyTask task,
      Accounts.Actor actor,
      String attempt,
      byte[] data,
      String result) {
    String soundId = null;
    if (task.isSound()) {
      SoundRecognitionService.Audio audio =
          new SoundRecognitionService.Audio(
              data, task.getMime(), task.getFileName(), task.getSampleId());
      soundId = sounds.identify(actor, audio);
    }
    int finished =
        db.update(
            """
        update identify_task set status_code='SUCCEEDED',result_json=?,sound_task_id=?,
          media_data=case when task_type='SOUND' then null else media_data end,
          attempt_id=null,updated_at=current_timestamp
        where id=? and status_code='RUNNING' and attempt_id=?
        """,
            result,
            soundId,
            task.getId(),
            attempt);
    if (finished != 1) {
      throw conflict("这次处理已被新的重试接管");
    }
  }

  /** 记录这次处理的失败原因，供结果页显示。 */
  private void failTask(String id, String attempt, String reason) {
    db.update(
        """
        update identify_task set status_code='FAILED',error_message=?,attempt_id=null,
          updated_at=current_timestamp where id=? and attempt_id=?
        """,
        reason,
        id,
        attempt);
  }

  /** 按类型处理图片。动植物调用 CLIP，个体比对和计数返回演示结果。 */
  private Map<String, Object> recognizeImage(IdentifyTask task, byte[] data) {
    if ("INDIVIDUAL".equals(task.getTaskType())) {
      return matchIndividual(task.getSampleId(), data);
    }
    if ("COUNT".equals(task.getTaskType())) {
      return countTargets(data);
    }

    PhotoService.Photo photo = photos.readStored(data, task.getSampleId());
    String kind = "ANIMAL".equals(task.getTaskType()) ? "动物" : "植物";
    List<String> ids =
        db.queryForList(
            "select id from species where kind=? and deleted=false", String.class, kind);
    ClipClassifier.Result result = classifier.predict(photo.getPixels(), new HashSet<>(ids));
    List<Map<String, Object>> candidates = new ArrayList<>();

    for (ClipClassifier.Match match : result.getCandidates()) {
      Map<String, Object> species = catalog.species(match.getId());
      if (species != null) {
        candidates.add(
            Map.of(
                "id",
                match.getId(),
                "name",
                species.get("cn"),
                "latin",
                species.get("latin"),
                "score",
                match.getSimilarity()));
      }
    }

    return Map.of(
        "model",
        ClipClassifier.NAME,
        "candidates",
        candidates,
        "uncertain",
        result.isUncertain() || candidates.isEmpty());
  }

  /** 按样图编号或文件内容选取固定的演示个体编号和参考档案。 */
  private Map<String, Object> matchIndividual(String sampleId, byte[] data) {
    int index = sampleId == null ? -1 : INDIVIDUAL_SAMPLES.indexOf(sampleId);
    if (index < 0) {
      index = Math.floorMod(Arrays.hashCode(data), INDIVIDUAL_SAMPLES.size());
    }
    String reference = INDIVIDUAL_SAMPLES.get(index);
    Map<String, Object> species = catalog.species(reference);
    String name = species == null ? reference : String.valueOf(species.get("cn"));

    return Map.of(
        "model",
        "个体比对（模拟）",
        "individualId",
        "DEMO-00" + (index + 1),
        "referenceId",
        reference,
        "referenceName",
        name,
        "explanation",
        "按样图或文件内容选取演示个体，用于验证编号和档案的展示。");
  }

  /** 生成模拟目标数量和标注框，坐标用图片宽高的百分比表示。 */
  private Map<String, Object> countTargets(byte[] data) {
    int count = 1 + Math.floorMod(Arrays.hashCode(data), 3);
    List<Map<String, Integer>> boxes = new ArrayList<>();

    for (int i = 0; i < count; i++) {
      boxes.add(Map.of("x", 10 + i * 27, "y", 20 + i * 12, "width", 18, "height", 24));
    }

    return Map.of(
        "model", "影像目标计数（模拟）", "count", count, "boxes", boxes, "explanation", "演示框的坐标按图片宽高的百分比保存。");
  }

  /** 读取已完成任务的结果，整理成 JSP 可以显示的数据。 */
  public Map<String, Object> result(IdentifyTask task) {
    if (!"SUCCEEDED".equals(task.getStatusCode())) {
      return Map.of();
    }
    if (task.isSound()) {
      Map<String, Object> sound =
          db.queryForMap(
              "select candidates,model_name,uncertain from sound_task where id=?",
              task.getSoundTaskId());
      List<Map<String, Object>> candidates =
          json.convertValue(
              sounds.readCandidates((String) sound.get("candidates")), new TypeReference<>() {});
      return Map.of(
          "model",
          sound.get("model_name"),
          "candidates",
          candidates,
          "uncertain",
          sound.get("uncertain"));
    }
    try {
      return json.readValue(task.getResultJson(), new TypeReference<>() {});
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("无法读取保存的识图结果", e);
    }
  }

  /** 将成功的任务保存为观察，重复点击时返回已有的观察编号。 */
  @Transactional
  public String saveObservation(String taskId, Accounts.Actor actor) {
    // 锁住当前任务，避免同一条任务同时被保存两次。
    List<String> lockedTaskIds =
        db.queryForList(
            "select id from identify_task where id=? and owner_id=? for update",
            String.class,
            taskId,
            actor.getId());
    if (lockedTaskIds.isEmpty()) {
      throw missing();
    }

    IdentifyTask task = ownTask(taskId, actor);
    if (!"SUCCEEDED".equals(task.getStatusCode())) {
      throw conflict("请先完成辨识");
    }
    if (task.getObservationId() != null) {
      return task.getObservationId();
    }

    String observationId;
    if (task.isSound()) {
      observationId = sounds.saveObservation(actor, task.getSoundTaskId(), task.getNote());
    } else {
      observationId = saveImageObservation(task, actor);
    }
    // 记住观察编号，原文件之后从观察或知音记录里读取。
    db.update(
        "update identify_task set observation_id=?,media_data=null where id=?",
        observationId,
        taskId);

    return observationId;
  }

  /** 将图片的辨识结果和原图交给观察服务保存。 */
  private String saveImageObservation(IdentifyTask task, Accounts.Actor actor) {
    Map<String, Object> imageResult = result(task);
    JsonNode values = json.valueToTree(imageResult);
    List<ClipClassifier.Match> matches = new ArrayList<>();

    for (JsonNode candidate : values.path("candidates")) {
      String speciesId = candidate.path("id").asText();
      double score = candidate.path("score").asDouble();
      matches.add(new ClipClassifier.Match(speciesId, score));
    }
    byte[] originalImage = media(task);
    PhotoService.Photo photo = photos.readStored(originalImage, task.getSampleId());
    String note = task.getNote();
    if (values.has("individualId")) {
      note = "模拟个体编号：" + values.get("individualId").asText() + "。 " + note;
    } else if (values.has("count")) {
      note = "模拟目标数量：" + values.get("count").asInt() + "。 " + note;
    }
    ClipClassifier.Result candidates =
        new ClipClassifier.Result(matches, values.path("uncertain").asBoolean());
    String observationId =
        observations.create(
            actor,
            photo,
            candidates,
            text(note, 1200),
            task.getTaskType(),
            values.path("model").asText(),
            "已保存识图结果，原辨识记录保留在识别历史中");
    // 上传时填了经纬度的话，一起写到观察记录（供地理分布统计）
    if (task.getLat() != null && task.getLng() != null) {
      db.update(
          "update observation set lat=?,lng=? where id=?",
          task.getLat(),
          task.getLng(),
          observationId);
    }

    return observationId;
  }

  /** 将图片辨识结果转成 JSON 字符串，方便写进任务表。 */
  private String encode(Map<String, Object> result) {
    try {
      return json.writeValueAsString(result);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("无法保存识图结果", e);
    }
  }
}
