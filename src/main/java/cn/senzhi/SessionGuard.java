package cn.senzhi;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 会话守卫过滤器。
 * 蔡元涵负责（账号权限）。
 *
 * 管理员停用/删除某账号后，该账号已登录的会话应立即失效：
 * 每次请求都查一次数据库，账号不在有效状态就销毁会话并返回 401。
 */
@Component
public class SessionGuard extends OncePerRequestFilter {

  private final JdbcTemplate db;

  public SessionGuard(JdbcTemplate db) {
    this.db = db;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest req, HttpServletResponse res, FilterChain chain)
      throws ServletException, IOException {

    HttpSession session = req.getSession(false);
    if (session != null && session.getAttribute("actor") instanceof Accounts.Actor actor) {
      Integer active =
          db.queryForObject(
              "select count(*) from account where id=? and deleted=false and disabled=false",
              Integer.class,
              actor.getId());
      if (active == 0) {
        session.invalidate();
        res.sendError(401, "账号已停用或删除，请重新登录");
        return;
      }
    }
    chain.doFilter(req, res);
  }
}
