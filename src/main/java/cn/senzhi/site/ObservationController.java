package cn.senzhi.site;

import cn.senzhi.Accounts;
import cn.senzhi.NatureApi;
import cn.senzhi.ObservationService;
import cn.senzhi.PhotoService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** 我的观察、观察详情与专家复核（刘子健分工对应的 JSP 页面）。 */
@Controller
public class ObservationController {
  private final NatureApi nature;
  private final ObservationService observations;
  private final PhotoService photos;

  public ObservationController(NatureApi nature, ObservationService observations,
      PhotoService photos) {
    this.nature = nature;
    this.observations = observations;
    this.photos = photos;
  }

  /** 我的观察列表（分页 + 每页条数 + 批量删除勾选框）。 */
  @GetMapping("/observations")
  public String records(HttpServletRequest request,
      @RequestParam(defaultValue = "0") int offset,
      @RequestParam(defaultValue = "20") int limit, Model model) {
    Accounts.require(request);
    model.addAttribute("section", "records");
    Map<String, Object> data = nature.list(request, false, offset, limit);
    model.addAttribute("items", data.get("items"));
    model.addAttribute("total", data.get("total"));
    model.addAttribute("offset", offset);
    model.addAttribute("limit", limit);
    model.addAttribute("hasNext", (Integer) data.get("total") > offset + limit);
    return "records";
  }

  /** 观察详情：候选 + 事件流水 + 复核操作表单。 */
  @GetMapping("/observations/{id}")
  public String detail(HttpServletRequest request, @PathVariable String id, Model model) {
    Accounts.Actor actor = Accounts.require(request);
    model.addAttribute("section", "records");
    Map<String, Object> detail = observations.detail(id, actor);
    detail.put("original_available", Accounts.truthy(detail.get("original_available")));
    model.addAttribute("obs", detail);
    model.addAttribute("events", detail.get("events"));
    model.addAttribute("candidates", detail.get("candidates"));
    model.addAttribute("mine", actor.getId().equals(detail.get("owner_id")));
    boolean assigned =
        "EXPERT".equals(actor.getRole()) && actor.getId().equals(detail.get("expert_id"));
    model.addAttribute("assignedExpert", assigned);
    if (assigned && "PENDING".equals(detail.get("state_code"))) {
      model.addAttribute("speciesList", nature.species("", "", "", 80, 0));
    }
    return "observation";
  }

  /** 观察者申请专家复核。 */
  @PostMapping("/observations/{id}/request")
  public String request(HttpServletRequest request, @PathVariable String id,
      @RequestParam(defaultValue = "") String note, RedirectAttributes redirect) {
    observations.submit(id, Accounts.require(request), Accounts.text(note, 1000));
    redirect.addFlashAttribute("flash", "已提交，等待鉴定专家处理。");
    return "redirect:/observations/" + id;
  }

  /** 专家答复（确认 / 要求补材料 / 暂不能确定）。 */
  @PostMapping("/observations/{id}/reply")
  public String reply(HttpServletRequest request, @PathVariable String id,
      @RequestParam String action, @RequestParam(defaultValue = "") String species,
      @RequestParam String note, RedirectAttributes redirect) {
    Accounts.Actor actor = Accounts.require(request, "EXPERT");
    observations.reply(id, actor, Accounts.text(action, 20), Accounts.text(species, 40),
        Accounts.required(note, 1000, "请写明鉴定依据或需要的材料"));
    redirect.addFlashAttribute("flash", "复核意见已送达观察者。");
    return "redirect:/observations/" + id;
  }

  /** 观察者补充材料。 */
  @PostMapping("/observations/{id}/supplement")
  public String supplement(HttpServletRequest request, @PathVariable String id,
      @RequestParam String note, @RequestParam(required = false) MultipartFile file,
      RedirectAttributes redirect) {
    Accounts.Actor actor = Accounts.require(request);
    byte[] bytes = (file == null || file.isEmpty()) ? null : photos.read(file, null).getJpeg();
    observations.supplement(id, actor, Accounts.required(note, 1000, "请补充说明"), bytes);
    redirect.addFlashAttribute("flash", "补充材料已送达专家。");
    return "redirect:/observations/" + id;
  }

  /** 批量删除我的观察（逻辑删除）。 */
  @PostMapping("/observations/batch-delete")
  public String batchDelete(HttpServletRequest request,
      @RequestParam(required = false) List<String> ids, RedirectAttributes redirect) {
    if (ids == null || ids.isEmpty()) {
      redirect.addFlashAttribute("errorMessage", "请先勾选要删除的记录");
      return "redirect:/observations";
    }
    Map<String, Object> result = nature.deleteObservations(request, Map.of("ids", ids));
    redirect.addFlashAttribute(
        "flash", "已删除 " + result.get("okCount") + " 条，失败 " + result.get("failCount") + " 条。");
    return "redirect:/observations";
  }

  /** 专家复核队列。 */
  @GetMapping("/expert")
  public String expertQueue(HttpServletRequest request,
      @RequestParam(defaultValue = "0") int offset, Model model) {
    Accounts.require(request, "EXPERT");
    model.addAttribute("section", "records");
    Map<String, Object> data = nature.list(request, true, offset, 20);
    model.addAttribute("items", data.get("items"));
    model.addAttribute("total", data.get("total"));
    model.addAttribute("offset", offset);
    model.addAttribute("hasNext", (Integer) data.get("total") > offset + 20);
    return "expert-queue";
  }
}
