package cn.senzhi;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.aspectj.lang.annotation.AfterReturning;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * AOP 操作日志。
 * 蔡元涵负责（系统管理后台 / Spring AOP 知识点）。
 *
 * 用法：在 Controller 方法上标 @Audited("动作名")，
 * 方法正常返回后，这个切面自动把“谁、做了什么、访问的地址”写进 operation_log 表。
 */
@Target(ElementType.METHOD) // 该注解只能标在方法上
@Retention(RetentionPolicy.RUNTIME) // 运行时仍可读取
@interface Audited {
  String value(); // 动作名称，如“专家复核”
}

@Aspect // 声明这是一个切面
@Component // 交给 Spring 容器管理
public class Audit {

  private final JdbcTemplate db;

  public Audit(JdbcTemplate db) {
    this.db = db;
  }

  /** 标注了 @Audited 的方法成功返回后自动执行。 */
  @AfterReturning("@annotation(op)")
  public void recorded(Audited op) {
    // 从当前线程的请求上下文里取出 HTTP 请求和登录用户
    if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
      jakarta.servlet.http.HttpServletRequest req = attrs.getRequest();
      Accounts.Actor actor = Accounts.current(req);
      if (actor != null) {
        db.update(
            "insert into operation_log(who,action_name,request_path) values(?,?,?)",
            actor.getId(),
            op.value(),
            req.getRequestURI());
      }
    }
  }
}
