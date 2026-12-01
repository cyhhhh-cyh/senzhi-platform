package cn.senzhi;

import java.lang.annotation.*;
import org.aspectj.lang.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.*;

@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@interface Audited {
  String value();
}

@Aspect
@Component
public class Audit {
  private final JdbcTemplate db;

  public Audit(JdbcTemplate db) {
    this.db = db;
  }

  @AfterReturning("@annotation(op)")
  public void recorded(Audited op) {
    if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a) {
      var req = a.getRequest();
      var actor = Accounts.current(req);
      if (actor != null)
        db.update(
            "insert into operation_log(who,action_name,request_path) values(?,?,?)",
            actor.id(),
            op.value(),
            req.getRequestURI());
    }
  }
}
