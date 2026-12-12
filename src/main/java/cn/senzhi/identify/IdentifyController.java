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

  public IdentifyController(IdentifyService identify, IdentifyTaskMapper tasks,
      ObservationService observations, NatureMapper catalog, PhotoService photos) {
    this.identify = identify;
    this.tasks = tasks;
    this.observations = observations;
    this.catalog = catalog;
    this.photos = photos;
  }

  @GetMapping({"", "/upload"})
  public String uploadPage(HttpServletRequest request, @RequestParam(defaultValue = "") String sample,
      Model model) {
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

  @PostMapping("/try")
  public String trial(HttpServletRequest request, @RequestParam(required = false) MultipartFile file,
      @RequestParam(defaultValue = "") String sample, Model model) {
    String selectedSample = file != null && !file.isEmpty() ? "" : sample;
    model.addAttribute("trial", identify.trial(file, selectedSample));
    return uploadPage(request, selectedSample, model);
  }

  @PostMapping("/tasks")
  public String upload(HttpServletRequest request, @RequestParam(defaultValue = "") String taskType,
      @RequestParam(required = false) MultipartFile file,
      @RequestParam(required = false) String sample, @RequestParam(defaultValue = "") String note) {
    String id = identify.upload(require(request), taskType, file, sample, note);
    return resultRedirect(id);
  }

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

  @PostMapping("/tasks/{id}/run")
  public String run(HttpServletRequest request, @PathVariable String id) {
    identify.run(id, require(request));
    return resultRedirect(id);
  }

  @GetMapping("/tasks/{id}/media")
  public ResponseEntity<byte[]> media(HttpServletRequest request, @PathVariable String id) {
    IdentifyTask task = identify.detail(id, require(request));
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .contentType(MediaType.parseMediaType(task.getMime())).body(identify.media(task));
  }

  @PostMapping("/tasks/{id}/save")
  public String save(HttpServletRequest request, @PathVariable String id) {
    identify.saveObservation(id, require(request));
    return "redirect:/identify/tasks/" + id + "/review";
  }

  @GetMapping("/history")
  public String history(HttpServletRequest request, @RequestParam(defaultValue = "0") int offset,
      Model model) {
    Accounts.Actor actor = require(request);
    int start = Math.max(0, Math.min(offset, Integer.MAX_VALUE - 20));
    return listPage(model, actor, tasks.history(actor.getId(), start), start, false);
  }

  @PostMapping("/history/batch-delete")
  public String deleteHistory(HttpServletRequest request,
      @RequestParam(required = false) List<String> taskIds,
      @RequestParam(required = false) List<String> soundIds,
      @RequestParam(defaultValue = "0") int offset, RedirectAttributes redirect) {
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

  @GetMapping("/expert")
  public String expertQueue(HttpServletRequest request, @RequestParam(defaultValue = "0") int offset,
      Model model) {
    Accounts.Actor actor = require(request, "EXPERT");
    int start = Math.max(0, Math.min(offset, Integer.MAX_VALUE - 20));
    return listPage(model, actor, tasks.expertQueue(actor.getId(), start), start, true);
  }

  private String listPage(Model model, Accounts.Actor actor, List<IdentifyTask> rows,
      int offset, boolean expertQueue) {
    model.addAttribute("actor", actor);
    model.addAttribute("tasks", rows.subList(0, Math.min(rows.size(), 20)));
    model.addAttribute("hasNext", rows.size() > 20);
    model.addAttribute("offset", offset);
    model.addAttribute("previousOffset", Math.max(0, offset - 20));
    model.addAttribute("expertQueue", expertQueue);
    return "identify/history";
  }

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
    boolean assignedExpert = "EXPERT".equals(actor.getRole())
        && actor.getId().equals(observation.get("expert_id"));
    model.addAttribute("assignedExpert", assignedExpert);
    if (assignedExpert && "PENDING".equals(task.getReviewState())) {
      model.addAttribute("species", catalog.catalog("", "", 80, 0));
    }
    return "identify/review";
  }

  @PostMapping("/tasks/{id}/review/request")
  public String requestReview(HttpServletRequest request, @PathVariable String id,
      @RequestParam(defaultValue = "") String note) {
    Accounts.Actor actor = require(request);
    String observationId = observationId(id, actor);
    observations.submit(observationId, actor, text(note, 1000));
    return "redirect:/identify/tasks/" + id + "/review";
  }

  @PostMapping("/tasks/{id}/review/reply")
  public String reply(HttpServletRequest request, @PathVariable String id,
      @RequestParam String action, @RequestParam(required = false) String species,
      @RequestParam String opinion) {
    Accounts.Actor actor = require(request, "EXPERT");
    observations.reply(observationId(id, actor), actor, action, text(species, 40),
        required(opinion, 1000, "请填写复核意见"));
    return "redirect:/identify/tasks/" + id + "/review";
  }

  @PostMapping("/tasks/{id}/review/supplement")
  public String supplement(HttpServletRequest request, @PathVariable String id,
      @RequestParam String note, @RequestParam(required = false) MultipartFile file) {
    Accounts.Actor actor = require(request);
    String observationId = observationId(id, actor);
    byte[] image = file == null || file.isEmpty() ? null : photos.read(file, null).getJpeg();
    observations.supplement(observationId, actor, required(note, 1000, "请填写补充说明"), image);
    return "redirect:/identify/tasks/" + id + "/review";
  }

  private String observationId(String taskId, Accounts.Actor actor) {
    String id = identify.detail(taskId, actor).getObservationId();
    if (id == null) {
      throw Accounts.conflict("请先保存为观察记录");
    }
    return id;
  }

  private String resultRedirect(String id) {
    return "redirect:/identify/tasks/" + id;
  }

  @ExceptionHandler(ResponseStatusException.class)
  public String errorPage(ResponseStatusException error, HttpServletRequest request,
      HttpServletResponse response, Model model) {
    response.setStatus(error.getStatusCode().value());
    model.addAttribute("actor", current(request));
    model.addAttribute("status", error.getStatusCode().value());
    model.addAttribute("message", error.getReason());
    return "identify/error";
  }
}
