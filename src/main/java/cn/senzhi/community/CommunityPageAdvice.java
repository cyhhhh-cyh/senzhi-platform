package cn.senzhi.community;

import cn.senzhi.Accounts;
import cn.senzhi.site.SitePageAdvice;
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

/** 社区 JSP 共用的登录信息、状态名称和提示页。 */
@ControllerAdvice(basePackages = "cn.senzhi.community")
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CommunityPageAdvice {
  @ModelAttribute
  public void pageInfo(HttpServletRequest request, Model model) {
    model.addAttribute("actor", Accounts.current(request));
    model.addAttribute("roleName", SitePageAdvice.ROLE_NAMES);
    model.addAttribute("categories", Map.of("NOTE", "观察笔记", "SCIENCE", "科普分享", "IDENTIFY", "求鉴定"));
    model.addAttribute("postStates", Map.of("DRAFT", "草稿", "PENDING", "待审核", "PUBLISHED", "已发布",
        "REJECTED", "已退回", "REMOVED", "已下架"));
    model.addAttribute("questionStates", Map.of("OPEN", "待分配", "ASSIGNED", "待接收",
        "ACCEPTED", "处理中", "WAIT_SUPP", "待补充", "REPLIED", "已答复", "CLOSED", "已关闭"));
  }

  @ExceptionHandler(ResponseStatusException.class)
  public String error(ResponseStatusException exception, HttpServletRequest request,
      HttpServletResponse response, Model model) {
    int status = exception.getStatusCode().value();
    response.setStatus(status);
    model.addAttribute("actor", Accounts.current(request));
    model.addAttribute("roleName", SitePageAdvice.ROLE_NAMES);
    model.addAttribute("status", status);
    model.addAttribute("errorMessage", exception.getReason());
    return "community/error";
  }
}
