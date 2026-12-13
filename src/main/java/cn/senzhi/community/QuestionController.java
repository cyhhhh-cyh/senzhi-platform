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
  public String compose(HttpServletRequest request) {
    require(request);
    return "community/ask";
  }

  @PostMapping
  public String ask(HttpServletRequest request, @RequestParam String title,
      @RequestParam String body,
      @RequestParam(required = false) org.springframework.web.multipart.MultipartFile file,
      @RequestParam(defaultValue = "") String observationId, RedirectAttributes redirect) {
    Map<String, Object> b = new java.util.HashMap<>();
    b.put("title", title);
    b.put("body", body);
    b.put("observationId", observationId);
    if (file != null && !file.isEmpty()) {
      if (file.getSize() > 10 * 1024 * 1024L) {
        throw Accounts.bad("附件图片不能超过 10 MB");
      }
      try {
        b.put("attachment", file.getBytes());
        b.put("attachmentMime", file.getContentType());
      } catch (java.io.IOException e) {
        throw Accounts.bad("附件读取失败");
      }
    }
    String id = community.ask(require(request), b);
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

  /** 问题附件图片。 */
  @GetMapping("/{id}/attachment")
  public ResponseEntity<byte[]> attachment(HttpServletRequest request, @PathVariable String id) {
    byte[] data = community.questionAttachment(current(request), id);
    if (data == null) {
      throw Accounts.missing();
    }
    return ResponseEntity.ok()
        .contentType(MediaType.IMAGE_JPEG)
        .cacheControl(CacheControl.noStore())
        .body(data);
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
    return "redirect:/community/questions/" + id;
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
      @RequestParam(defaultValue = "") String body, RedirectAttributes redirect) {
    community.supplement(require(request), id, Map.of("body", body));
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
