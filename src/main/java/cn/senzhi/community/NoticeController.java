package cn.senzhi.community;

import static cn.senzhi.Accounts.require;

import cn.senzhi.NoticeService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** 站内通知收件箱。 */
@Controller
@RequestMapping("/community/notices")
public class NoticeController {
  private final NoticeService notices;

  public NoticeController(NoticeService notices) {
    this.notices = notices;
  }

  @GetMapping
  public String inbox(HttpServletRequest request, Model model) {
    String recipient = require(request).getId();
    model.addAttribute("notices", notices.inbox(recipient));
    model.addAttribute("unread", notices.unread(recipient));
    return "community/notices";
  }

  @PostMapping("/{id}/open")
  public String open(HttpServletRequest request, @PathVariable long id) {
    return "redirect:" + notices.open(require(request).getId(), id);
  }

  @PostMapping("/read-all")
  public String readAll(HttpServletRequest request, RedirectAttributes redirect) {
    notices.markAll(require(request).getId());
    redirect.addFlashAttribute("message", "已全部标记为已读。");
    return "redirect:/community/notices";
  }

  @PostMapping("/delete")
  public String delete(HttpServletRequest request, @RequestParam(required = false) List<String> ids,
      RedirectAttributes redirect) {
    Map<String, Object> result = notices.delete(require(request).getId(), ids);
    int count = (Integer) result.get("okCount");
    int skipped = (Integer) result.get("failCount");
    String message = "已删除 " + count + " 条通知。";
    if (skipped > 0) {
      message += "另有 " + skipped + " 条通知已删除或不可操作。";
    }
    redirect.addFlashAttribute("message", message);
    return "redirect:/community/notices";
  }
}
