package cn.senzhi.community;

import static cn.senzhi.Accounts.current;
import static cn.senzhi.Accounts.require;

import cn.senzhi.Accounts;
import cn.senzhi.CommunityService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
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

  @GetMapping("/new")
  public String compose(HttpServletRequest request) {
    require(request);
    return "community/ask";
  }

  @PostMapping
  public String ask(HttpServletRequest request, @RequestParam String title,
      @RequestParam String body, RedirectAttributes redirect) {
    String id = community.ask(require(request), Map.of("title", title, "body", body));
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

  @PostMapping("/{id}/close")
  public String close(HttpServletRequest request, @PathVariable String id,
      @RequestParam(defaultValue = "false") boolean publicFlag, RedirectAttributes redirect) {
    community.close(require(request), id, Map.of("publicFlag", publicFlag));
    redirect.addFlashAttribute("message", "问题已关闭。");
    return "redirect:/community/questions/" + id;
  }
}
