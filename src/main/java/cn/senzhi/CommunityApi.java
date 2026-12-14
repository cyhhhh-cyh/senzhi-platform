package cn.senzhi;

import static cn.senzhi.Accounts.current;
import static cn.senzhi.Accounts.require;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** 原有社区 JSON 接口，业务逻辑由 CommunityService 提供。 */
@RestController
@RequestMapping("/api")
public class CommunityApi {
  private final CommunityService community;

  public CommunityApi(CommunityService community) {
    this.community = community;
  }

  @GetMapping("/posts")
  public Map<String, Object> posts(@RequestParam(defaultValue = "") String category,
      @RequestParam(defaultValue = "0") int offset) {
    return community.posts(category, offset);
  }

  /** 新建帖子或继续编辑自己的草稿，提交时进入待审核。 */
  @PostMapping({"/posts", "/posts/{id}"})
  public Map<String, String> savePost(
      HttpServletRequest request,
      @PathVariable(required = false) String id,
      @RequestParam String category,
      @RequestParam(defaultValue = "") String title,
      @RequestParam(defaultValue = "") String body,
      @RequestParam(required = false) MultipartFile file,
      @RequestParam(defaultValue = "false") boolean draft) {
    return Map.of(
        "id",
        community.createPost(require(request), category, title, body, file, draft, id));
  }

  @GetMapping("/posts/{id}")
  public Map<String, Object> postDetail(HttpServletRequest request, @PathVariable String id) {
    return community.postDetail(current(request), id);
  }

  @GetMapping("/my/posts")
  public List<Map<String, Object>> myPosts(HttpServletRequest request) {
    return community.myPosts(require(request));
  }

  @PostMapping("/posts/{id}/like")
  public Map<String, Boolean> like(HttpServletRequest request, @PathVariable String id) {
    community.like(require(request), id);
    return Map.of("ok", true);
  }

  @PostMapping("/posts/{id}/comments")
  public Map<String, Boolean> comment(HttpServletRequest request, @PathVariable String id,
      @RequestBody Map<String, Object> body) {
    community.comment(require(request), id, body);
    return Map.of("ok", true);
  }

  @PostMapping("/posts/{id}/report")
  public Map<String, Boolean> report(HttpServletRequest request, @PathVariable String id,
      @RequestBody Map<String, Object> body) {
    community.report(require(request), id, body);
    return Map.of("ok", true);
  }

  @GetMapping("/admin/posts")
  public List<Map<String, Object>> adminPosts(
      HttpServletRequest r, @RequestParam(defaultValue = "PENDING") String state) {
    require(r, "ADMIN");
    return community.adminPosts(state);
  }

  @PostMapping("/admin/posts/{id}/review")
  public Map<String, Boolean> reviewPost(HttpServletRequest request, @PathVariable String id,
      @RequestBody Map<String, Object> body) {
    community.reviewPost(require(request, "ADMIN"), id, body);
    return Map.of("ok", true);
  }

  @GetMapping("/admin/reports")
  public List<Map<String, Object>> reports(HttpServletRequest request) {
    require(request, "ADMIN");
    return community.reports();
  }

  @PostMapping("/admin/reports/{id}/handle")
  public Map<String, Boolean> handleReport(HttpServletRequest request, @PathVariable long id,
      @RequestBody Map<String, Object> body) {
    community.handleReport(require(request, "ADMIN"), id, body);
    return Map.of("ok", true);
  }

  @GetMapping("/posts/{id}/image")
  public ResponseEntity<byte[]> postImage(HttpServletRequest request, @PathVariable String id,
      @RequestParam(defaultValue = "false") boolean published) {
    return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).cacheControl(CacheControl.noStore())
        .body(community.postImage(current(request), id, published));
  }

  @PostMapping("/questions")
  public Map<String, String> ask(HttpServletRequest request, @RequestBody Map<String, Object> body) {
    return Map.of("id", community.ask(require(request), body, null));
  }

  @GetMapping("/questions")
  public Map<String, Object> questions(HttpServletRequest request) {
    return community.questions(current(request));
  }

  @GetMapping("/questions/{id}")
  public Map<String, Object> questionDetail(HttpServletRequest request, @PathVariable String id) {
    return community.questionDetail(current(request), id);
  }

  @PostMapping("/questions/{id}/assign")
  public Map<String, Boolean> assign(HttpServletRequest request, @PathVariable String id,
      @RequestBody Map<String, Object> body) {
    require(request, "ADMIN");
    community.assign(id, body);
    return Map.of("ok", true);
  }

  @PostMapping("/questions/{id}/reply")
  public Map<String, Boolean> reply(HttpServletRequest request, @PathVariable String id,
      @RequestBody Map<String, Object> body) {
    community.reply(require(request, "EXPERT"), id, body);
    return Map.of("ok", true);
  }

  @PostMapping("/questions/{id}/accept")
  public Map<String, Boolean> accept(HttpServletRequest request, @PathVariable String id) {
    community.accept(require(request, "EXPERT"), id);
    return Map.of("ok", true);
  }

  @PostMapping("/questions/{id}/reject")
  public Map<String, Boolean> reject(HttpServletRequest request, @PathVariable String id,
      @RequestBody Map<String, Object> body) {
    community.rejectQuestion(require(request, "EXPERT"), id, body);
    return Map.of("ok", true);
  }

  @PostMapping("/questions/{id}/more")
  public Map<String, Boolean> more(HttpServletRequest request, @PathVariable String id,
      @RequestBody Map<String, Object> body) {
    community.requestSupplement(require(request, "EXPERT"), id, body);
    return Map.of("ok", true);
  }

  @PostMapping("/questions/{id}/supplement")
  public Map<String, Boolean> supplement(HttpServletRequest request, @PathVariable String id,
      @RequestBody Map<String, Object> body) {
    community.supplement(require(request), id, body, null);
    return Map.of("ok", true);
  }

  @PostMapping("/questions/{id}/close")
  public Map<String, Boolean> close(HttpServletRequest request, @PathVariable String id,
      @RequestBody Map<String, Object> body) {
    community.close(require(request), id, body);
    return Map.of("ok", true);
  }
}
