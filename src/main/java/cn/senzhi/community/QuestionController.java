package cn.senzhi.community;

import static cn.senzhi.Accounts.current;
import static cn.senzhi.Accounts.require;

import cn.senzhi.Accounts;
import cn.senzhi.CommunityService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** 提问、分派、答复和公开问答。 */
@Controller
@RequestMapping("/community/questions")
public class QuestionController {
  private final CommunityService community;

  public QuestionController(CommunityService community) {
    this.community = community;
  }

  @GetMapping
  public String list(HttpServletRequest request, Model model) {
    model.addAttribute("questions", community.questions(current(request)).get("items"));
    return "community/questions";
  }

  /** 批量删除我提出的问题（逻辑删除）。 */
  @PostMapping("/batch-delete")
  public String batchDelete(HttpServletRequest request,
      @RequestParam(required = false) List<String> ids, RedirectAttributes redirect) {
    Map<String, Object> result =
        community.deleteMyQuestions(require(request), ids == null ? List.of() : ids);
    redirect.addFlashAttribute("message", "已删除 " + result.get("okCount") + " 条。");
    return "redirect:/community/questions";
  }

  @GetMapping("/new")
  public String compose(HttpServletRequest request, Model model) {
    require(request);
    model.addAttribute("experts", community.experts());
    return "community/ask";
  }

  @PostMapping
  public String ask(HttpServletRequest request, @RequestParam String title,
      @RequestParam String body,
      @RequestParam(required = false) MultipartFile file,
      @RequestParam(defaultValue = "") String preferredExpertId,
      @RequestParam(defaultValue = "") String direction,
      @RequestParam(defaultValue = "") String observationId, RedirectAttributes redirect) {
    String id = community.ask(require(request), Map.of("title", title, "body", body,
        "preferredExpertId", preferredExpertId, "direction", direction, "observationId", observationId), file);
    redirect.addFlashAttribute("message", "问题已提交，等待管理员分派。");
    return "redirect:/community/questions/" + id;
  }

  @GetMapping("/{id}")
  public String detail(HttpServletRequest request, @PathVariable String id, Model model) {
    Accounts.Actor actor = current(request);
    model.addAttribute("question", community.questionDetail(actor, id));
    if (actor != null && "ADMIN".equals(actor.getRole())) {
      model.addAttribute("experts", community.experts());
    }
    return "community/question";
  }

  /** 问题和每次补充的附件独立保存。 */
  @GetMapping({"/{id}/attachment", "/{id}/replies/{replyId}/attachment"})
  public ResponseEntity<byte[]> attachment(HttpServletRequest request, @PathVariable String id,
      @PathVariable(required = false) Long replyId) {
    CommunityService.Attachment file = community.questionAttachment(current(request), id, replyId);
    return ResponseEntity.ok().contentType(MediaType.parseMediaType(file.mime()))
        .cacheControl(CacheControl.noStore()).body(file.data());
  }

  @PostMapping("/{id}/assign")
  public String assign(HttpServletRequest request, @PathVariable String id,
      @RequestParam String expertId, RedirectAttributes redirect) {
    require(request, "ADMIN");
    community.assign(id, Map.of("expertId", expertId));
    redirect.addFlashAttribute("message", "已分派给专家。");
    return "redirect:/community/questions/" + id;
  }

  @PostMapping("/{id}/reply")
  public String reply(HttpServletRequest request, @PathVariable String id,
      @RequestParam(defaultValue = "") String body, RedirectAttributes redirect) {
    community.reply(require(request, "EXPERT"), id, Map.of("body", body));
    redirect.addFlashAttribute("message", "答复已发送。");
    return "redirect:/community/questions/" + id;
  }

  @PostMapping("/{id}/accept")
  public String accept(HttpServletRequest request, @PathVariable String id,
      RedirectAttributes redirect) {
    community.accept(require(request, "EXPERT"), id);
    redirect.addFlashAttribute("message", "已受理该问题，进入处理中。");
    return "redirect:/community/questions/" + id;
  }

  @PostMapping("/{id}/reject")
  public String reject(HttpServletRequest request, @PathVariable String id,
      @RequestParam(defaultValue = "") String note, RedirectAttributes redirect) {
    community.rejectQuestion(require(request, "EXPERT"), id, Map.of("note", note));
    redirect.addFlashAttribute("message", "已拒收，等待管理员重新分派。");
    // 拒收后不再是受理专家，不能继续查看私密问题。
    return "redirect:/community/questions";
  }

  @PostMapping("/{id}/more")
  public String more(HttpServletRequest request, @PathVariable String id,
      @RequestParam(defaultValue = "") String body, RedirectAttributes redirect) {
    community.requestSupplement(require(request, "EXPERT"), id, Map.of("body", body));
    redirect.addFlashAttribute("message", "已请提问人补充材料。");
    return "redirect:/community/questions/" + id;
  }

  @PostMapping("/{id}/supplement")
  public String supplement(HttpServletRequest request, @PathVariable String id,
      @RequestParam(defaultValue = "") String body,
      @RequestParam(required = false) MultipartFile file, RedirectAttributes redirect) {
    community.supplement(require(request), id, Map.of("body", body), file);
    redirect.addFlashAttribute("message", "补充材料已提交。");
    return "redirect:/community/questions/" + id;
  }

  @PostMapping("/{id}/close")
  public String close(HttpServletRequest request, @PathVariable String id,
      @RequestParam(defaultValue = "false") boolean publicFlag, RedirectAttributes redirect) {
    community.close(require(request), id, Map.of("publicFlag", publicFlag));
    redirect.addFlashAttribute("message", "问题已关闭。");
    return "redirect:/community/questions/" + id;
  }
}
