package cn.senzhi.site;

import cn.senzhi.Accounts;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.ui.Model;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/** 主站 JSP 页面共用的登录信息、角色名称与错误页。 */
@ControllerAdvice(basePackages = "cn.senzhi.site")
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SitePageAdvice {
  public static final Map<String, String> ROLE_NAMES = Map.of(
      "OBSERVER", "观察者", "EXPERT", "鉴定专家", "RANGER", "调查队员",
      "MANAGER", "带队人", "ADMIN", "管理员");

  @ModelAttribute
  public void pageInfo(HttpServletRequest request, Model model) {
    model.addAttribute("actor", Accounts.current(request));
    model.addAttribute("roleName", ROLE_NAMES);
  }

  @ExceptionHandler(ResponseStatusException.class)
  public String error(ResponseStatusException exception, HttpServletRequest request,
      HttpServletResponse response, Model model) {
    int status = exception.getStatusCode().value();
    response.setStatus(status);
    model.addAttribute("actor", Accounts.current(request));
    model.addAttribute("status", status);
    model.addAttribute("errorMessage", exception.getReason());
    return "common/error";
  }

  /**
   * 表单参数缺失/类型不对（比如经纬度填了非数字、必填项没带）：
   * 统一返回 400 错误页并给出中文原因，而不是让用户看到 500 白页。
   */
  @ExceptionHandler(MethodArgumentTypeMismatchException.class)
  public String badType(MethodArgumentTypeMismatchException e, HttpServletRequest request,
      HttpServletResponse response, Model model) {
    response.setStatus(400);
    model.addAttribute("actor", Accounts.current(request));
    model.addAttribute("status", 400);
    model.addAttribute("errorMessage", "参数「" + e.getName() + "」格式不正确，请检查后重试");
    return "common/error";
  }

  /** 表单必填参数缺失：返回 400，而不是 Spring 默认的 500/空白错误页。 */
  @ExceptionHandler(MissingServletRequestParameterException.class)
  public String missingParam(MissingServletRequestParameterException e, HttpServletRequest request,
      HttpServletResponse response, Model model) {
    response.setStatus(400);
    model.addAttribute("actor", Accounts.current(request));
    model.addAttribute("status", 400);
    model.addAttribute("errorMessage", "缺少必填参数「" + e.getParameterName() + "」，请检查表单后重试");
    return "common/error";
  }

  /** 上传文件超限：返回 413 并提示。 */
  @ExceptionHandler(MaxUploadSizeExceededException.class)
  public String tooLarge(HttpServletRequest request, HttpServletResponse response, Model model) {
    response.setStatus(413);
    model.addAttribute("actor", Accounts.current(request));
    model.addAttribute("status", 413);
    model.addAttribute("errorMessage", "上传内容超过大小限制（单张图片 10 MB 以内）");
    return "common/error";
  }

  /**
   * JSON 请求体无法解析（API 端，例如坐标系/数字类型不对）：返回 400。
   * 这个异常只会发生在 @ResponseBody 的 API 上，主站表单用不到；单独处理避免 500。
   */
  @ExceptionHandler(HttpMessageNotReadableException.class)
  public String unreadable(HttpServletRequest request, HttpServletResponse response, Model model) {
    response.setStatus(400);
    model.addAttribute("actor", Accounts.current(request));
    model.addAttribute("status", 400);
    model.addAttribute("errorMessage", "请求内容格式不正确，请检查后重试");
    return "common/error";
  }
}
