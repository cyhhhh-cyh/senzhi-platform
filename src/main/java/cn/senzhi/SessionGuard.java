package cn.senzhi;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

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
    var session = req.getSession(false);
    if (session != null && session.getAttribute("actor") instanceof Accounts.Actor a) {
      Integer active =
          db.queryForObject(
              "select count(*) from account where id=? and deleted=false and disabled=false",
              Integer.class,
              a.id());
      if (active == 0) {
        session.invalidate();
        res.sendError(401, "账号已停用或删除，请重新登录");
        return;
      }
    }
    chain.doFilter(req, res);
  }
}
