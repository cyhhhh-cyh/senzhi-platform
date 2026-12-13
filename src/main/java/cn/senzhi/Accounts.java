package cn.senzhi;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * 账号服务：登录、注册、密码哈希、会话里的当前用户。
 * 蔡元涵负责（系统架构与平台基座、账号权限）。
 */
@Service
public class Accounts {

  /** 当前登录用户对象，登录成功后放进 HttpSession。 */
  public static class Actor implements java.io.Serializable {
    private final String id; // 用户ID
    private final String username; // 登录账号
    private final String name; // 显示姓名
    private final String role; // 角色代码 OBSERVER/EXPERT/RANGER/MANAGER/ADMIN
    private final String org; // 所属单位代码

    public Actor(String id, String username, String name, String role, String org) {
      this.id = id;
      this.username = username;
      this.name = name;
      this.role = role;
      this.org = org;
    }

    public String getId() {
      return id;
    }

    public String getUsername() {
      return username;
    }

    public String getName() {
      return name;
    }

    public String getRole() {
      return role;
    }

    public String getOrg() {
      return org;
    }
  }

  private final JdbcTemplate db; // Spring 注入的数据库访问工具

  public Accounts(JdbcTemplate db) {
    this.db = db;
  }

  // ==================== 常用异常 ====================
  // Controller 抛出这些异常后，Errors 类会把 reason 转成中文提示返回给前端。

  public static ResponseStatusException bad(String message) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
  }

  public static ResponseStatusException denied() {
    return new ResponseStatusException(HttpStatus.FORBIDDEN, "当前身份没有这项权限");
  }

  public static ResponseStatusException missing() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到这条记录");
  }

  public static ResponseStatusException conflict(String message) {
    return new ResponseStatusException(HttpStatus.CONFLICT, message);
  }

  // ==================== 参数校验 ====================

  /** MySQL 布尔表达式返回 0/1，JSP 的 EL 与 JSON 前端需要真布尔值，这里统一转换。 */
  public static boolean truthy(Object value) {
    if (value == null) {
      return false;
    }
    if (value instanceof Boolean) {
      return (Boolean) value;
    }
    if (value instanceof Number) {
      return ((Number) value).intValue() != 0;
    }
    return !value.toString().isBlank() && !"0".equals(value.toString());
  }

  /** 把参数转成字符串，去掉首尾空白，并限制最大长度。 */
  public static String text(Object value, int max) {
    String s = value == null ? "" : value.toString().strip();
    if (s.length() > max) {
      throw bad("文字超过 " + max + " 字限制");
    }
    return s;
  }

  /** 必填参数：为空就报错。 */
  public static String required(Object value, int max, String message) {
    String s = text(value, max);
    if (s.isBlank()) {
      throw bad(message);
    }
    return s;
  }

  // ==================== 会话 ====================

  /** 从 Session 里取当前登录用户，没登录返回 null。 */
  public static Actor current(HttpServletRequest req) {
    HttpSession session = req.getSession(false);
    if (session == null) {
      return null;
    }
    return (Actor) session.getAttribute("actor");
  }

  /**
   * 要求已登录；roles 不为空时还必须是其中一种角色。
   * 所有写接口开头都调用它，实现服务端权限校验。
   */
  public static Actor require(HttpServletRequest req, String... roles) {
    Actor actor = current(req);
    if (actor == null) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录演示账号");
    }
    if (roles.length > 0 && !Arrays.asList(roles).contains(actor.getRole())) {
      throw denied();
    }
    return actor;
  }

  // ==================== 登录 / 注册 ====================

  /** 登录：查账号、校验密码哈希，成功后把用户放进 Session。 */
  public Actor login(HttpServletRequest req, String username, String password) {
    List<Map<String, Object>> rows =
        db.queryForList("select * from account where username=? and deleted=false", username);
    if (rows.isEmpty() || !verify(password, (String) rows.get(0).get("password_hash"))) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "账号或密码不正确");
    }
    Map<String, Object> row = rows.get(0);
    if (Boolean.TRUE.equals(row.get("disabled"))) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "账号已被停用，请联系管理员");
    }
    Actor actor =
        new Actor(
            (String) row.get("id"),
            username,
            (String) row.get("display_name"),
            (String) row.get("role_code"),
            (String) row.get("org_code"));
    HttpSession old = req.getSession(false);
    if (old != null) {
      old.invalidate(); // 切换身份前销毁旧会话，防止会话固定
    }
    req.getSession(true).setAttribute("actor", actor);
    return actor;
  }

  /** 注册：只允许创建观察者（OBSERVER）账号，注册成功由 Controller 再调 login 自动登录。 */
  public void register(String username, String name, String pass) {
    register(username, name, pass, "", "");
  }

  /** 注册（带密保问题）：任务书要求支持“回答问题”形式找回密码，注册时先设好。 */
  public void register(String username, String name, String pass, String question, String answer) {
    if (!username.matches("[A-Za-z0-9_]{3,32}")) {
      throw bad("账号可用 3–32 位字母、数字或下划线");
    }
    if (pass.length() < 8 || pass.length() > 100) {
      throw bad("密码长度为 8–100 位");
    }
    String q = text(question, 100);
    String a = text(answer, 100);
    if (!q.isBlank() && a.isBlank() || q.isBlank() && !a.isBlank()) {
      throw bad("密保问题与答案要一起填写");
    }
    try {
      db.update(
          "insert into account(id,username,display_name,password_hash,role_code,org_code,security_question,security_answer)"
              + " values(?,?,?,?,?,?,?,?)",
          UUID.randomUUID().toString(),
          username,
          name,
          hash(pass),
          "OBSERVER",
          "public",
          q.isBlank() ? null : q,
          a.isBlank() ? null : a);
    } catch (DuplicateKeyException e) {
      throw conflict("这个账号已被使用");
    }
  }

  /** 修改显示姓名。 */
  public void updateName(String userId, String name) {
    db.update("update account set display_name=? where id=?", required(name, 64, "请填写显示姓名"), userId);
  }

  /** 修改密码：校验原密码后换新密码（任务书要求：登录后可修改自己信息）。 */
  public void changePassword(String userId, String oldPass, String newPass) {
    String stored =
        db.queryForObject("select password_hash from account where id=?", String.class, userId);
    if (stored == null || !verify(oldPass, stored)) {
      throw conflict("原密码不正确");
    }
    if (newPass.length() < 8 || newPass.length() > 100) {
      throw bad("密码长度为 8–100 位");
    }
    db.update("update account set password_hash=? where id=?", hash(newPass), userId);
  }

  /** 管理员重置他人密码（重置密码功能）。 */
  public void resetPassword(String userId, String newPass) {
    if (newPass.length() < 8 || newPass.length() > 100) {
      throw bad("密码长度为 8–100 位");
    }
    db.update("update account set password_hash=? where id=?", hash(newPass), userId);
  }

  /** 自助找回密码：回答问题形式（任务书要求）。答对密保问题后设置新密码。 */
  public void resetByAnswer(String username, String answer, String newPass) {
    List<Map<String, Object>> rows =
        db.queryForList(
            "select * from account where username=? and deleted=false", text(username, 50));
    if (rows.isEmpty()) {
      throw bad("账号不存在");
    }
    Map<String, Object> row = rows.get(0);
    String saved = (String) row.get("security_answer");
    if (saved == null || saved.isBlank()) {
      throw bad("这个账号没有设置密保问题，请联系管理员重置");
    }
    if (!saved.equals(text(answer, 100))) {
      throw bad("密保答案不正确");
    }
    if (newPass.length() < 8 || newPass.length() > 100) {
      throw bad("密码长度为 8–100 位");
    }
    db.update("update account set password_hash=? where id=?", hash(newPass), row.get("id"));
  }

  // ==================== 密码哈希 ====================
  // 任务书要求：密码不得明文存储。这里用 PBKDF2WithHmacSHA256 加盐哈希，
  // 库里存的是 "盐.摘要" 两段 Base64 字符串，永远还原不出明文。

  /** 生成新密码的摘要：随机盐 + 迭代派生。 */
  static String hash(String password) {
    byte[] salt = new byte[16];
    new SecureRandom().nextBytes(salt);
    return Base64.getEncoder().encodeToString(salt)
        + "."
        + Base64.getEncoder().encodeToString(derive(password, salt));
  }

  /** 校验用户输入的密码与库里摘要是否一致。 */
  private static boolean verify(String raw, String stored) {
    if (raw == null || raw.length() > 100) {
      return false;
    }
    String[] parts = stored.split("\\.");
    byte[] salt = Base64.getDecoder().decode(parts[0]);
    byte[] expected = Base64.getDecoder().decode(parts[1]);
    // isEqual 是常量时间比较，防止通过比较耗时猜密码
    return MessageDigest.isEqual(derive(raw, salt), expected);
  }

  /** PBKDF2 派生：120000 次迭代，输出 256 位密钥。 */
  private static byte[] derive(String raw, byte[] salt) {
    PBEKeySpec spec = new PBEKeySpec(raw.toCharArray(), salt, 120000, 256);
    try {
      return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    } finally {
      spec.clearPassword(); // 用完立刻清除口令副本
    }
  }
}
