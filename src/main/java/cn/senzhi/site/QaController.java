package cn.senzhi.site;

import cn.senzhi.Accounts;
import cn.senzhi.NatureApi;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** 智能问答（岳家齐分工对应的 JSP 页面）。 */
@Controller
public class QaController {
  private final NatureApi nature;
  private final org.springframework.jdbc.core.JdbcTemplate db;

  public QaController(NatureApi nature, org.springframework.jdbc.core.JdbcTemplate db) {
    this.nature = nature;
    this.db = db;
  }

  /** 问答页：提问表单 + 回答区域 + 历史记录。 */
  @GetMapping("/qa")
  public String qa(HttpServletRequest request, Model model) {
    Accounts.require(request);
    model.addAttribute("section", "qa");
    model.addAttribute("history", nature.chatHistory(request));
    return "qa";
  }

  /** 提问：关键词匹配知识库；超出范围会明确提示。 */
  @PostMapping("/qa/ask")
  public String ask(HttpServletRequest request, @RequestParam String question, Model model) {
    Accounts.require(request);
    Map<String, Object> answer = nature.chat(request, Map.of("question", question));
    answer.put("question", question);
    model.addAttribute("section", "qa");
    model.addAttribute("answer", answer);
    model.addAttribute("history", nature.chatHistory(request));
    return "qa";
  }

  /** 批量删除问答历史。 */
  @PostMapping("/qa/history/batch-delete")
  public String batchHistory(HttpServletRequest request,
      @RequestParam(required = false) List<String> ids, RedirectAttributes redirect) {
    Accounts.Actor actor = Accounts.require(request);
    int removed = 0;
    if (ids != null) {
      for (String id : ids) {
        try {
          removed +=
              db.update(
                  "delete from chat_message where id=? and user_id=?",
                  Long.parseLong(id), actor.getId());
        } catch (NumberFormatException ignore) {
          // 非数字编号跳过
        }
      }
    }
    redirect.addFlashAttribute("flash", "已删除 " + removed + " 条问答历史。");
    return "redirect:/qa";
  }

  /** 答不上来就转专家：把问答上下文写成一条 OPEN 专家问题。 */
  @PostMapping("/qa/to-expert")
  public String toExpert(HttpServletRequest request, @RequestParam String question,
      @RequestParam(defaultValue = "") String answer,
      @RequestParam(defaultValue = "") String note, RedirectAttributes redirect) {
    nature.chatToExpert(request, Map.of("question", question, "answer", answer, "note", note));
    redirect.addFlashAttribute("flash", "已转给专家，等待管理员分派。");
    return "redirect:/community/questions";
  }
}
