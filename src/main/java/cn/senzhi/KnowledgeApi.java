package cn.senzhi;

import static cn.senzhi.Accounts.bad;
import static cn.senzhi.Accounts.missing;
import static cn.senzhi.Accounts.require;
import static cn.senzhi.Accounts.text;

import jakarta.servlet.http.HttpServletRequest;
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
 * 知识关系图谱与物种样本（张悦文负责）。
 *
 * 知识关系用关系库的“实体表 + 关系表”存三元组（任务书允许，不要求图数据库）：
 * 物种 --关系类型(栖息于/取食/被观察于)--> 知识实体（生境/食物/观察地点等）。
 * 物种样本：一份媒体一条样本；物种可空表示“待鉴定”；介质分图像/音频；
 * 同一附件只对应一条样本，删除用逻辑删除。
 */
@RestController
@RequestMapping("/api")
public class KnowledgeApi {

  private final JdbcTemplate db;

  public KnowledgeApi(JdbcTemplate db) {
    this.db = db;
  }

  // ==================== 知识关系图谱 ====================

  /** 某物种的关系图：返回节点和边，前端画 SVG 关系图。 */
  @GetMapping("/knowledge/graph")
  public Map<String, Object> graph(@RequestParam String speciesId) {
    String sid = text(speciesId, 40);
    Map<String, Object> species =
        db.queryForList("select id,cn,latin from species where id=? and deleted=false", sid).isEmpty()
            ? null
            : db.queryForList("select id,cn,latin from species where id=? and deleted=false", sid).get(0);
    if (species == null) {
      throw missing();
    }
    List<Map<String, Object>> nodes = new ArrayList<>();
    List<Map<String, Object>> edges = new ArrayList<>();
    Map<String, Object> center = new LinkedHashMap<>();
    center.put("id", species.get("id"));
    center.put("name", species.get("cn"));
    center.put("type", "SPECIES");
    nodes.add(center);
    // 该物种的所有关系（三元组）
    List<Map<String, Object>> rels =
        db.queryForList(
            "select r.rel_type,r.note,e.id as eid,e.name,e.type as etype"
                + " from knowledge_relation r join knowledge_entity e on e.id=r.entity_id"
                + " where r.species_id=?",
            sid);
    for (Map<String, Object> rel : rels) {
      Map<String, Object> node = new LinkedHashMap<>();
      node.put("id", rel.get("eid"));
      node.put("name", rel.get("name"));
      node.put("type", rel.get("etype"));
      nodes.add(node);
      Map<String, Object> edge = new LinkedHashMap<>();
      edge.put("from", species.get("id"));
      edge.put("to", rel.get("eid"));
      edge.put("rel", rel.get("rel_type"));
      edge.put("note", rel.get("note"));
      edges.add(edge);
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("nodes", nodes);
    out.put("edges", edges);
    return out;
  }

  /** 点某个知识实体：返回与它关联的物种列表（点击跳转）。 */
  @GetMapping("/knowledge/entity/{id}/species")
  public List<Map<String, Object>> entitySpecies(@PathVariable String id) {
    String eid = text(id, 50);
    return db.queryForList(
        "select s.id,s.cn,s.latin,s.photo,r.rel_type,r.note"
            + " from knowledge_relation r join species s on s.id=r.species_id"
            + " where r.entity_id=? and s.deleted=false order by s.id",
        eid);
  }

  // ==================== 物种样本 ====================

  /** 样本列表：按物种/介质/来源筛选 + 分页；species=__none__ 只看待鉴定样本。 */
  @GetMapping("/samples")
  public Map<String, Object> samples(
      @RequestParam(defaultValue = "") String species,
      @RequestParam(defaultValue = "") String media,
      @RequestParam(defaultValue = "") String source,
      @RequestParam(defaultValue = "0") int offset) {
    String sid = text(species, 40);
    String mt = text(media, 10);
    String src = text(source, 20);
    int start = Math.max(0, offset);
    StringBuilder where =
        new StringBuilder(
            " from species_sample s left join species sp on sp.id=s.species_id"
                + " left join account a on a.id=s.uploader_id"
                + " where s.deleted=false");
    List<Object> args = new ArrayList<>();
    if ("__none__".equals(sid)) {
      where.append(" and s.species_id is null");
    } else if (!sid.isBlank()) {
      where.append(" and s.species_id=?");
      args.add(sid);
    }
    if (!mt.isBlank()) {
      where.append(" and s.media_type=?");
      args.add(mt);
    }
    if (!src.isBlank()) {
      where.append(" and s.source_type=?");
      args.add(src);
    }
    int total = db.queryForObject("select count(*)" + where, Integer.class, args.toArray());
    List<Object> pageArgs = new ArrayList<>(args);
    pageArgs.add(start);
    List<Map<String, Object>> items =
        db.queryForList(
            "select s.id,s.species_id,sp.cn,s.media_type,s.file_name,s.source_type,"
                + " s.uploader_id,a.display_name as uploader_name,a.role_code as uploader_role,"
                + " s.file_data is not null as has_file,"
                + " date_format(s.created_at,'%Y-%m-%d %H:%i') as created"
                + where
                + " order by s.created_at desc limit 12 offset ?",
            pageArgs.toArray());
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("items", items);
    out.put("offset", start);
    out.put("total", total);
    out.put("hasMore", start + items.size() < total);
    return out;
  }

  /** 兼容旧调用（管理员样本管理只按物种/介质筛选）。 */
  public Map<String, Object> samples(String species, String media, int offset) {
    return samples(species, media, "", offset);
  }

  /** 样本计数（概览与物种详情用）：按物种、介质分组 + 待鉴定数。 */
  @GetMapping("/samples/stats")
  public Map<String, Object> stats() {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put(
        "total",
        db.queryForObject("select count(*) from species_sample where deleted=false", Integer.class));
    out.put(
        "pending",
        db.queryForObject(
            "select count(*) from species_sample where species_id is null and deleted=false",
            Integer.class));
    out.put(
        "bySpecies",
        db.queryForList(
            "select s.species_id,sp.cn,s.media_type,count(*) as qty"
                + " from species_sample s left join species sp on sp.id=s.species_id"
                + " where s.deleted=false and s.species_id is not null"
                + " group by s.species_id,sp.cn,s.media_type order by s.species_id"));
    return out;
  }

  /** 上传样本：IMAGE/AUDIO 均可；物种可空 = 待鉴定；来源选 识别/观察/录入。 */
  @PostMapping("/samples")
  @Transactional
  @Audited("录入样本")
  public Map<String, String> uploadSample(
      HttpServletRequest r,
      @RequestParam(required = false) String species,
      @RequestParam String media,
      @RequestParam String source,
      @RequestParam MultipartFile file) {
    Accounts.Actor actor = require(r);
    if (!List.of("IMAGE", "AUDIO").contains(media)) {
      throw bad("介质只能是 IMAGE 或 AUDIO");
    }
    if (!List.of("识别", "观察", "录入").contains(source)) {
      throw bad("请选择样本来源");
    }
    if (file.isEmpty() || file.getSize() > 10 * 1024 * 1024L) {
      throw bad("请上传 10 MB 以内的媒体文件");
    }
    String mime = file.getContentType() == null ? "" : file.getContentType();
    boolean okType;
    if ("IMAGE".equals(media)) {
      okType = mime.contains("image/jpeg") || mime.contains("image/png");
    } else {
      okType = mime.contains("wav") || mime.contains("mpeg") || mime.contains("webm");
    }
    if (!okType) {
      throw bad(media.equals("IMAGE") ? "图片只支持 JPG/PNG" : "音频只支持 WAV/MP3/WebM");
    }
    String sid = text(species, 40);
    if (!sid.isBlank() && db.queryForObject("select count(*) from species where id=? and deleted=false", Integer.class, sid) != 1) {
      throw bad("物种不存在");
    }
    byte[] data;
    try {
      data = file.getBytes();
    } catch (java.io.IOException e) {
      throw bad("文件无法读取");
    }
    String id = UUID.randomUUID().toString();
    db.update(
        "insert into species_sample(id,species_id,media_type,file_data,mime,file_name,source_type,uploader_id)"
            + " values(?,?,?,?,?,?,?,?)",
        id,
        sid.isBlank() ? null : sid,
        media,
        data,
        mime,
        text(file.getOriginalFilename() == null ? "sample" : file.getOriginalFilename(), 200),
        source,
        actor.getId());
    return Map.of("id", id);
  }

  /** 样本媒体文件（图片直接显示、音频浏览器播放）。 */
  @GetMapping("/samples/{id}/file")
  public ResponseEntity<byte[]> file(@PathVariable String id) {
    List<Map<String, Object>> rows =
        db.queryForList(
            "select file_data,mime from species_sample where id=? and deleted=false and file_data is not null",
            id);
    if (rows.isEmpty()) {
      throw missing();
    }
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(String.valueOf(rows.get(0).get("mime"))))
        .cacheControl(CacheControl.noStore())
        .body((byte[]) rows.get(0).get("file_data"));
  }

  /** 批量删除样本：逻辑删除，历史观察引用不受影响。 */
  @PostMapping("/samples/batch-delete")
  @Transactional
  @Audited("批量删除样本")
  public Map<String, Object> deleteSamples(HttpServletRequest r, @RequestBody Map<String, Object> b) {
    require(r, "ADMIN");
    Object ids = b.get("ids");
    if (!(ids instanceof List) || ((List<?>) ids).isEmpty() || ((List<?>) ids).size() > 200) {
      throw bad("请先勾选要删除的样本");
    }
    List<Map<String, Object>> results = new ArrayList<>();
    int ok = 0;
    for (Object raw : (List<?>) ids) {
      String id = text(raw, 50);
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("id", id);
      int n =
          db.update(
              "update species_sample set deleted=true where id=? and deleted=false", id);
      if (n != 1) {
        item.put("ok", false);
        item.put("reason", "样本不存在或已删除");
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
