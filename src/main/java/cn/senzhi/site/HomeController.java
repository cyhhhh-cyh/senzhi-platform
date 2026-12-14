package cn.senzhi.site;

import static cn.senzhi.Accounts.require;

import cn.senzhi.Accounts;
import cn.senzhi.ClipClassifier;
import cn.senzhi.NatureApi;
import cn.senzhi.NoticeService;
import cn.senzhi.identify.IdentifyService;
import cn.senzhi.store.NatureMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** 首页与登录注册（蔡元涵）：JSP + Controller + JdbcTemplate 的课程风格入口。 */
@Controller
public class HomeController {
  private final JdbcTemplate db;
  private final NatureApi api; // 复用已测试的会话与识别逻辑
  private final NatureMapper catalog;
  private final NoticeService notices;
  private final IdentifyService identify;

  public HomeController(JdbcTemplate db, NatureApi api, NatureMapper catalog,
      NoticeService notices, IdentifyService identify) {
    this.db = db;
    this.api = api;
    this.catalog = catalog;
    this.notices = notices;
    this.identify = identify;
  }

  /** 首页：平台简介 + 四个核心入口 + 演示物种 + 科普内容 + 游客试用识别。 */
  @GetMapping("/")
  public String home(HttpServletRequest request, Model model) {
    model.addAttribute("section", "home");
    model.addAttribute("species", catalog.catalog("", "", 8, 0));
    model.addAttribute("recentPosts", db.queryForList(
        "select p.id,p.title,a.display_name as author,"
            + " date_format(p.created_at,'%Y-%m-%d') as created"
            + " from post p join account a on a.id=p.author_id"
            + " where p.state_code='PUBLISHED' and p.deleted=false and p.category='SCIENCE'"
            + " order by p.created_at desc limit 3"));
    model.addAttribute(
        "stats",
        Map.of(
            "物种档案",
            db.queryForObject("select count(*) from species where deleted=false", Integer.class),
            "观察记录",
            db.queryForObject("select count(*) from observation where deleted=false", Integer.class),
            "公开分享",
            db.queryForObject(
                "select count(*) from post where state_code='PUBLISHED' and deleted=false", Integer.class),
            "调查任务",
            db.queryForObject("select count(*) from field_task where deleted=false", Integer.class)));
    return "home";
  }

  /** 登录页。 */
  @GetMapping("/login")
  public String loginPage(HttpServletRequest request, Model model) {
    model.addAttribute(
        "demoAccounts",
        List.of(
            Map.of("username", "observer", "label", "观察者 observer"),
            Map.of("username", "expert", "label", "专家 expert"),
            Map.of("username", "ranger", "label", "队员 ranger"),
            Map.of("username", "manager", "label", "带队人 manager"),
            // 湿地单位账号：演示"两个单位数据互相看不到"时用来切换对比
            Map.of("username", "ranger2", "label", "湿地队员 ranger2"),
            Map.of("username", "manager2", "label", "湿地带队人 manager2"),
            Map.of("username", "sysadmin", "label", "系统管理员 sysadmin"),
            Map.of("username", "admin", "label", "超级管理员 admin")));
    return "login";
  }

  /** 登录（表单提交，与 /api/session/login 同一套会话逻辑）。 */
  @PostMapping("/login")
  public String login(HttpServletRequest request, @RequestParam String username,
      @RequestParam String password, RedirectAttributes redirect) {
    Accounts.Actor actor = api.login(request, Map.of("username", username, "password", password));
    redirect.addFlashAttribute("flash", "欢迎回来，" + actor.getName() + "。");
    return "redirect:/";
  }

  /** 个人资料与改密。 */
  @GetMapping("/profile")
  public String profilePage(HttpServletRequest request, Model model) {
    Accounts.require(request);
    model.addAttribute("section", "");
    return "profile";
  }

  /** 保存资料（改名 / 改密）。 */
  @PostMapping("/profile")
  public String profile(HttpServletRequest request, @RequestParam(defaultValue = "") String name,
      @RequestParam(defaultValue = "") String oldPassword,
      @RequestParam(defaultValue = "") String newPassword, RedirectAttributes redirect) {
    api.profile(request, Map.of("name", name, "oldPassword", oldPassword, "newPassword", newPassword));
    redirect.addFlashAttribute("flash", "资料已保存。");
    return "redirect:/profile";
  }

  /** 申请成为鉴定专家。 */
  @PostMapping("/expert/apply")
  public String apply(HttpServletRequest request, @RequestParam String direction,
      @RequestParam String intro, RedirectAttributes redirect) {
    api.apply(request, Map.of("direction", direction, "intro", intro));
    redirect.addFlashAttribute("flash", "申请已提交，等待管理员审核。");
    return "redirect:/profile";
  }

  /** 退出登录。 */
  @PostMapping("/logout")
  public String logout(HttpServletRequest request) {
    HttpSession session = request.getSession(false);
    if (session != null) {
      session.invalidate();
    }
    return "redirect:/";
  }

  /** 注册（仅观察者身份，带密保问题）。 */
  @PostMapping("/register")
  public String register(HttpServletRequest request, @RequestParam String username,
      @RequestParam String displayName, @RequestParam String password,
      @RequestParam(defaultValue = "") String question,
      @RequestParam(defaultValue = "") String answer, RedirectAttributes redirect) {
    api.register(
        request,
        Map.of(
            "username", username,
            "name", displayName,
            "password", password,
            "question", question,
            "answer", answer));
    redirect.addFlashAttribute("flash", "注册成功，已自动登录。");
    return "redirect:/";
  }

  /** 忘记密码页。 */
  @GetMapping("/forgot-password")
  public String forgotPage(HttpServletRequest request, Model model) {
    model.addAttribute("section", "");
    return "forgot-password";
  }

  /** 自助重置：答对密保问题后设置新密码（任务书：重置密码功能，回答问题形式）。 */
  @PostMapping("/forgot-password")
  public String forgot(HttpServletRequest request, @RequestParam String username,
      @RequestParam String answer, @RequestParam String password, RedirectAttributes redirect) {
    api.resetByAnswer(Map.of("username", username, "answer", answer, "password", password));
    redirect.addFlashAttribute("flash", "密码已重置，请用新密码登录。");
    return "redirect:/login";
  }

  /** 游客试用识别：只计算候选，不写库。 */
  @PostMapping("/try")
  public String trial(HttpServletRequest request,
      @RequestParam(required = false) MultipartFile file,
      @RequestParam(defaultValue = "") String sample, Model model) {
    Map<String, Object> result = identify.trial(file, sample);
    model.addAttribute("section", "home");
    model.addAttribute("trial", result);
    model.addAttribute("species", catalog.catalog("", "", 8, 0));
    model.addAttribute(
        "stats",
        Map.of(
            "物种档案",
            db.queryForObject("select count(*) from species where deleted=false", Integer.class),
            "观察记录",
            db.queryForObject("select count(*) from observation where deleted=false", Integer.class),
            "公开分享",
            db.queryForObject(
                "select count(*) from post where state_code='PUBLISHED' and deleted=false", Integer.class),
            "调查任务",
            db.queryForObject("select count(*) from field_task where deleted=false", Integer.class)));
    return "home";
  }
}
