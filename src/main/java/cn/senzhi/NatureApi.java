package cn.senzhi;

import static cn.senzhi.Accounts.*;

import cn.senzhi.store.NatureMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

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
              "select count(*) from observation where owner_id=?", Integer.class, a.id()));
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
      @RequestParam(defaultValue = "50") int limit,
      @RequestParam(defaultValue = "0") int offset) {
    return store.catalog(
        text(kind, 10), text(q, 100), Math.max(1, Math.min(80, limit)), Math.max(0, offset));
  }

  @GetMapping("/species/{id}")
  public Map<String, Object> speciesOne(@PathVariable String id) {
    var item = store.species(id);
    if (item == null) throw missing();
    return item;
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
            "select count(*) from observation where " + (queue ? "expert_id" : "owner_id") + "=?",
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
      @RequestParam(defaultValue = "") String note) {
    var a = require(r);
    String memo = text(note, 1200);
    var photo = photos.read(file, sample);
    String id = observations.create(a, photo, clip.predict(photo.pixels()), memo);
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
    return Map.of(
        "species",
        db.queryForObject("select count(*) from species", Integer.class),
        "records",
        db.queryForObject("select count(*) from observation", Integer.class),
        "tasks",
        db.queryForObject("select count(*) from field_task", Integer.class),
        "statuses",
        db.queryForList("select state_code,count(*) as qty from observation group by state_code"),
        "logs",
        db.queryForList(
            "select who,action_name,formatdatetime(created_at,'MM-dd HH:mm') as created from"
                + " operation_log order by id desc limit 30"));
  }
}
