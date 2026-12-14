package cn.senzhi.site;

import cn.senzhi.Accounts;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.server.ResponseStatusException;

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
}
