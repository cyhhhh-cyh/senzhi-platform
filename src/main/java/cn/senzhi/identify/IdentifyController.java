package cn.senzhi.identify;

import static cn.senzhi.Accounts.current;
import static cn.senzhi.Accounts.require;
import static cn.senzhi.Accounts.required;
import static cn.senzhi.Accounts.text;

import cn.senzhi.Accounts;
import cn.senzhi.ObservationService;
import cn.senzhi.PhotoService;
import cn.senzhi.store.IdentifyTaskMapper;
import cn.senzhi.store.NatureMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** JSP 识图与知音的页面入口。 */
@Controller
@RequestMapping("/identify")
public class IdentifyController {
  private final IdentifyService identify;
  private final IdentifyTaskMapper tasks;
  private final ObservationService observations;
  private final NatureMapper catalog;
  private final PhotoService photos;

  /** Spring 把上传、查询和复核需要用到的对象传进来。 */
  public IdentifyController(
      IdentifyService identify,
      IdentifyTaskMapper tasks,
      ObservationService observations,
      NatureMapper catalog,
      PhotoService photos) {
    this.identify = identify;
    this.tasks = tasks;
    this.observations = observations;
    this.catalog = catalog;
    this.photos = photos;
  }

  /** 打开上传页，把登录状态和选中的演示样图交给 JSP。 */
  @GetMapping({"", "/upload"})
  public String uploadPage(
      HttpServletRequest request, @RequestParam(defaultValue = "") String sample, Model model) {
    model.addAttribute("actor", current(request));
    List<Map<String, Object>> imageSamples = catalog.identifySamples(sample);
    String type = "seed-closeup".equals(sample) ? "PLANT" : "ANIMAL";

    for (Map<String, Object> image : imageSamples) {
      if (sample.equals(image.get("id")) && "植物".equals(image.get("kind"))) {
        type = "PLANT";
      }
    }
    model.addAttribute("imageSamples", imageSamples);
    model.addAttribute("selectedSample", sample);
    model.addAttribute("imageType", type);

    return "identify/upload";
  }

  /** 游客提交照片或样图后，在上传页直接显示识别候选。 */
  @PostMapping("/try")
  public String trial(
      HttpServletRequest request,
      @RequestParam(required = false) MultipartFile file,
      @RequestParam(defaultValue = "") String sample,
      Model model) {
    String selectedSample = file != null && !file.isEmpty() ? "" : sample;
    model.addAttribute("trial", identify.trial(file, selectedSample));
    return uploadPage(request, selectedSample, model);
  }

  /** 接收登录用户提交的图片或录音，创建任务后打开结果页（可带可选经纬度）。 */
  @PostMapping("/tasks")
  public String upload(
      HttpServletRequest request,
      @RequestParam(defaultValue = "") String taskType,
      @RequestParam(required = false) MultipartFile file,
      @RequestParam(required = false) String sample,
      @RequestParam(defaultValue = "") String note,
      @RequestParam(required = false) Double lat,
      @RequestParam(required = false) Double lng) {
    Accounts.Actor user = require(request);
    // 简单坐标校验：两个都要填才保存，范围检查交给服务端惯例
    if ((lat == null) != (lng == null)) {
      throw Accounts.bad("纬度和经度要一起填写");
    }
    if (lat != null && (lat < -90 || lat > 90 || lng < -180 || lng > 180)) {
      throw Accounts.bad("经纬度超出范围");
    }

    String taskId = identify.upload(user, taskType, file, sample, note, lat, lng);

    return resultRedirect(taskId);
  }

  /** 按任务编号查详情，把任务状态和辨识结果交给结果页。 */
  @GetMapping("/tasks/{id}")
  public String result(HttpServletRequest request, @PathVariable String id, Model model) {
    Accounts.Actor actor = require(request);
    IdentifyTask task = identify.detail(id, actor);
    model.addAttribute("actor", actor);
    model.addAttribute("owner", task.getOwnerId().equals(actor.getId()));
    model.addAttribute("task", task);
    model.addAttribute("result", identify.result(task));

    return "identify/result";
  }

  /** 处理“开始辨识”和“重试辨识”按钮，再回到同一个结果页。 */
  @PostMapping("/tasks/{id}/run")
  public String run(HttpServletRequest request, @PathVariable("id") String taskId) {
    Accounts.Actor user = require(request);
    identify.run(taskId, user);
    return resultRedirect(taskId);
  }

  /** 返回图片或录音的内容，供结果页和复核页显示或播放。 */
  @GetMapping("/tasks/{id}/media")
  public ResponseEntity<byte[]> media(HttpServletRequest request, @PathVariable String id) {
    IdentifyTask task = identify.detail(id, require(request));
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .contentType(MediaType.parseMediaType(task.getMime()))
        .body(identify.media(task));
  }

  /** 把辨识结果保存到“我的观察”，然后打开该记录的复核页。 */
  @PostMapping("/tasks/{id}/save")
  public String save(HttpServletRequest request, @PathVariable("id") String taskId) {
    Accounts.Actor user = require(request);
    identify.saveObservation(taskId, user);
    return "redirect:/identify/tasks/" + taskId + "/review";
  }

  /** 分页查询当前账号的辨识历史，每页最多显示 20 条。 */
  @GetMapping("/history")
  public String history(
      HttpServletRequest request, @RequestParam(defaultValue = "0") int offset, Model model) {
    Accounts.Actor actor = require(request);
    int start = Math.max(0, Math.min(offset, Integer.MAX_VALUE - 20));
    return listPage(model, actor, tasks.history(actor.getId(), start), start, false);
  }

  /** 接收被勾选的新旧历史记录，把删除数量带回列表页。 */
  @PostMapping("/history/batch-delete")
  public String deleteHistory(
      HttpServletRequest request,
      @RequestParam(required = false) List<String> taskIds,
      @RequestParam(required = false) List<String> soundIds,
      @RequestParam(defaultValue = "0") int offset,
      RedirectAttributes redirect) {
    Accounts.Actor actor = require(request);
    List<String> newTasks = taskIds == null ? List.of() : taskIds;
    List<String> oldSounds = soundIds == null ? List.of() : soundIds;
    int removed = identify.removeHistory(actor, newTasks, oldSounds);
    int skipped = new HashSet<>(newTasks).size() + new HashSet<>(oldSounds).size() - removed;
    String message = "已删除 " + removed + " 条辨识历史。";
    if (skipped > 0) {
      message += "另有 " + skipped + " 条记录已删除或不可操作。";
    }
    redirect.addFlashAttribute("historyMessage", message);

    int start = Math.max(0, Math.min(offset, Integer.MAX_VALUE - 20));
    if (start > 0 && !tasks.history(actor.getId(), start).isEmpty()) {
      redirect.addAttribute("offset", start);
    }

    return "redirect:/identify/history";
  }

  /** 专家打开待复核列表时，查询分配给自己处理的任务。 */
  @GetMapping("/expert")
  public String expertQueue(
      HttpServletRequest request, @RequestParam(defaultValue = "0") int offset, Model model) {
    Accounts.Actor actor = require(request, "EXPERT");
    int start = Math.max(0, Math.min(offset, Integer.MAX_VALUE - 20));
    return listPage(model, actor, tasks.expertQueue(actor.getId(), start), start, true);
  }

  /** 历史和复核队列共用一个 JSP，第 21 条用来判断是否还有下一页。 */
  private String listPage(
      Model model,
      Accounts.Actor actor,
      List<IdentifyTask> rows,
      int offset,
      boolean expertQueue) {
    model.addAttribute("actor", actor);
    model.addAttribute("tasks", rows.subList(0, Math.min(rows.size(), 20)));
    model.addAttribute("hasNext", rows.size() > 20);
    model.addAttribute("offset", offset);
    model.addAttribute("previousOffset", Math.max(0, offset - 20));
    model.addAttribute("expertQueue", expertQueue);

    return "identify/history";
  }

  /** 找到任务对应的观察记录，并把观察内容和操作者身份交给复核页。 */
  @GetMapping("/tasks/{id}/review")
  public String review(HttpServletRequest request, @PathVariable String id, Model model) {
    Accounts.Actor actor = require(request);
    IdentifyTask task = identify.detail(id, actor);
    String observationId = task.getObservationId();
    if (observationId == null) {
      return resultRedirect(id);
    }

    Map<String, Object> observation = observations.detail(observationId, actor);
    model.addAttribute("actor", actor);
    model.addAttribute("task", task);
    model.addAttribute("observation", observation);
    model.addAttribute("owner", actor.getId().equals(observation.get("owner_id")));
    boolean assignedExpert =
        "EXPERT".equals(actor.getRole()) && actor.getId().equals(observation.get("expert_id"));
    model.addAttribute("assignedExpert", assignedExpert);
    if (assignedExpert && "PENDING".equals(task.getReviewState())) {
      model.addAttribute("species", catalog.catalog("", "", 80, 0));
    }

    return "identify/review";
  }

  /** 观察者提交复核说明，把这条观察送给专家。 */
  @PostMapping("/tasks/{id}/review/request")
  public String requestReview(
      HttpServletRequest request,
      @PathVariable String id,
      @RequestParam(defaultValue = "") String note) {
    Accounts.Actor actor = require(request);
    String observationId = observationId(id, actor);
    observations.submit(observationId, actor, text(note, 1000));

    return "redirect:/identify/tasks/" + id + "/review";
  }

  /** 专家提交确认、要求补材料或暂无法确定等意见。 */
  @PostMapping("/tasks/{id}/review/reply")
  public String reply(
      HttpServletRequest request,
      @PathVariable String id,
      @RequestParam String action,
      @RequestParam(required = false) String species,
      @RequestParam String opinion) {
    Accounts.Actor actor = require(request, "EXPERT");
    observations.reply(
        observationId(id, actor),
        actor,
        action,
        text(species, 40),
        required(opinion, 1000, "请填写复核意见"));
    return "redirect:/identify/tasks/" + id + "/review";
  }

  /** 观察者提交补充说明和选填照片，供专家继续复核。 */
  @PostMapping("/tasks/{id}/review/supplement")
  public String supplement(
      HttpServletRequest request,
      @PathVariable String id,
      @RequestParam String note,
      @RequestParam(required = false) MultipartFile file) {
    Accounts.Actor actor = require(request);
    String observationId = observationId(id, actor);
    byte[] image = file == null || file.isEmpty() ? null : photos.read(file, null).getJpeg();
    observations.supplement(observationId, actor, required(note, 1000, "请填写补充说明"), image);

    return "redirect:/identify/tasks/" + id + "/review";
  }

  /** 根据任务编号查出已保存的观察编号，供复核操作使用。 */
  private String observationId(String taskId, Accounts.Actor actor) {
    String id = identify.detail(taskId, actor).getObservationId();
    if (id == null) {
      throw Accounts.conflict("请先保存为观察记录");
    }
    return id;
  }

  /** 用任务编号拼出结果页的跳转地址。 */
  private String resultRedirect(String id) {
    return "redirect:/identify/tasks/" + id;
  }

  /** 将业务错误的原因和 HTTP 状态码交给 JSP 错误页。 */
  @ExceptionHandler(ResponseStatusException.class)
  public String errorPage(
      ResponseStatusException error,
      HttpServletRequest request,
      HttpServletResponse response,
      Model model) {
    response.setStatus(error.getStatusCode().value());
    model.addAttribute("actor", current(request));
    model.addAttribute("status", error.getStatusCode().value());
    model.addAttribute("message", error.getReason());

    return "identify/error";
  }
}
