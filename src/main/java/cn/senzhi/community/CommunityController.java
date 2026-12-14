package cn.senzhi.community;

import static cn.senzhi.Accounts.current;
import static cn.senzhi.Accounts.require;

import cn.senzhi.CommunityService;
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
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** 社区帖子、评论和内容审核的 JSP 入口。 */
@Controller
@RequestMapping("/community")
public class CommunityController {
  private final CommunityService community;

  public CommunityController(CommunityService community) {
    this.community = community;
  }

  @GetMapping({"", "/"})
  public String board(@RequestParam(defaultValue = "") String category,
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "0") int offset, Model model) {
    Map<String, Object> listing = community.posts(category, q, offset);
    model.addAttribute("q", q.strip());
    model.addAttribute("listing", listing);
    model.addAttribute("items", listing.get("items"));
    model.addAttribute("category", category);
    return "community/board";
  }

  @GetMapping("/mine")
  public String mine(HttpServletRequest request, Model model) {
    model.addAttribute("mine", true);
    model.addAttribute("items", community.myPosts(require(request)));
    return "community/board";
  }

  /** 批量删除我的帖子（逻辑删除）。 */
  @PostMapping("/posts/batch-delete")
  public String batchDeletePosts(HttpServletRequest request,
      @RequestParam(required = false) List<String> ids, RedirectAttributes redirect) {
    Map<String, Object> result =
        community.deleteMyPosts(require(request), ids == null ? List.of() : ids);
    redirect.addFlashAttribute("message", "已删除 " + result.get("okCount") + " 条。");
    return "redirect:/community/mine";
  }

  @GetMapping("/posts/new")
  public String compose(HttpServletRequest request,
      @RequestParam(required = false) String id, Model model) {
    require(request);
    // 毛熙正：带 id 进入时预填自己的草稿，继续编辑
    if (id != null && !id.isBlank()) {
      model.addAttribute("draft", community.postDetail(current(request), id));
    }
    return "community/compose";
  }

  @PostMapping("/posts")
  public String create(HttpServletRequest request, @RequestParam String category,
      @RequestParam(defaultValue = "") String title,
      @RequestParam(defaultValue = "") String body,
      @RequestParam(required = false) MultipartFile file,
      @RequestParam(defaultValue = "false") boolean draft,
      @RequestParam(required = false) String id, RedirectAttributes redirect) {
    String newId = community.createPost(require(request), category, title, body, file, draft, id);
    redirect.addFlashAttribute("message", draft ? "草稿已保存，仅自己可见。" : "已提交审核，通过后公开。");
    return "redirect:/community/posts/" + newId;
  }

  @GetMapping("/posts/{id}")
  public String post(HttpServletRequest request, @PathVariable String id,
      @RequestParam(defaultValue = "false") boolean published, Model model) {
    model.addAttribute("post", community.postDetail(current(request), id, published));
    return "community/post";
  }

  @PostMapping("/posts/{id}/like")
  public String like(HttpServletRequest request, @PathVariable String id) {
    community.like(require(request), id);
    return "redirect:/community/posts/" + id;
  }

  @PostMapping("/posts/{id}/comments")
  public String comment(HttpServletRequest request, @PathVariable String id,
      @RequestParam(defaultValue = "") String body, RedirectAttributes redirect) {
    community.comment(require(request), id, Map.of("body", body));
    redirect.addFlashAttribute("message", "评论已发表。");
    return "redirect:/community/posts/" + id + "#comments";
  }

  @PostMapping("/posts/{id}/report")
  public String report(HttpServletRequest request, @PathVariable String id,
      @RequestParam(defaultValue = "") String reason, RedirectAttributes redirect) {
    community.report(require(request), id, Map.of("reason", reason));
    redirect.addFlashAttribute("message", "举报已提交。");
    return "redirect:/community/posts/" + id;
  }

  @GetMapping("/moderation")
  public String moderation(HttpServletRequest request, Model model) {
    require(request, "ADMIN");
    model.addAttribute("pendingPosts", community.adminPosts("PENDING"));
    model.addAttribute("comments", community.recentComments());
    model.addAttribute("reports", community.reports());
    model.addAttribute("questions", community.pendingQuestions());
    return "community/moderation";
  }

  @PostMapping("/moderation/posts/{id}")
  public String reviewPost(HttpServletRequest request, @PathVariable String id,
      @RequestParam String action, @RequestParam(defaultValue = "") String note,
      RedirectAttributes redirect) {
    community.reviewPost(require(request, "ADMIN"), id, Map.of("action", action, "note", note));
    redirect.addFlashAttribute("message", "帖子审核已完成。");
    return "redirect:/community/moderation#posts";
  }

  @PostMapping("/moderation/comments/{id}/hide")
  public String hideComment(HttpServletRequest request, @PathVariable long id,
      RedirectAttributes redirect) {
    require(request, "ADMIN");
    community.hideComment(id);
    redirect.addFlashAttribute("message", "评论已隐藏。");
    return "redirect:/community/moderation#comments";
  }

  @PostMapping("/moderation/reports/{id}")
  public String handleReport(HttpServletRequest request, @PathVariable long id,
      @RequestParam String action, @RequestParam(defaultValue = "") String note,
      RedirectAttributes redirect) {
    community.handleReport(require(request, "ADMIN"), id, Map.of("action", action, "note", note));
    redirect.addFlashAttribute("message", "举报已处理。");
    return "redirect:/community/moderation#reports";
  }
}
