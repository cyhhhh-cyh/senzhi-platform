package cn.senzhi;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.security.*;
import java.util.*;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class Accounts {
  public record Actor(String id, String username, String name, String role, String org)
      implements java.io.Serializable {}

  private final JdbcTemplate db;

  public Accounts(JdbcTemplate db) {
    this.db = db;
  }

  public static ResponseStatusException bad(String s) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, s);
  }

  public static ResponseStatusException denied() {
    return new ResponseStatusException(HttpStatus.FORBIDDEN, "当前身份没有这项权限");
  }

  public static ResponseStatusException missing() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到这条记录");
  }

  public static ResponseStatusException conflict(String s) {
    return new ResponseStatusException(HttpStatus.CONFLICT, s);
  }

  public static String text(Object value, int max) {
    String s = value == null ? "" : value.toString().strip();
    if (s.length() > max) throw bad("文字超过 " + max + " 字限制");
    return s;
  }

  public static String required(Object value, int max, String message) {
    String s = text(value, max);
    if (s.isBlank()) throw bad(message);
    return s;
  }

  public static Actor current(HttpServletRequest req) {
    HttpSession session = req.getSession(false);
    return session == null ? null : (Actor) session.getAttribute("actor");
  }

  public static Actor require(HttpServletRequest req, String... roles) {
    Actor actor = current(req);
    if (actor == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录演示账号");
    if (roles.length > 0 && !Arrays.asList(roles).contains(actor.role())) throw denied();
    return actor;
  }

  public Actor login(HttpServletRequest req, String username, String password) {
    var rows = db.queryForList("select * from account where username=? and deleted=false", username);
    if (rows.isEmpty() || !verify(password, (String) rows.get(0).get("password_hash")))
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "账号或密码不正确");
    var r = rows.get(0);
    if (Boolean.TRUE.equals(r.get("disabled")))
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "账号已被停用，请联系管理员");
    Actor a =
        new Actor(
            (String) r.get("id"),
            username,
            (String) r.get("display_name"),
            (String) r.get("role_code"),
            (String) r.get("org_code"));
    var old = req.getSession(false);
    if (old != null) old.invalidate();
    req.getSession(true).setAttribute("actor", a);
    return a;
  }

  public void register(String username, String name, String pass) {
    if (!username.matches("[A-Za-z0-9_]{3,32}")) throw bad("账号可用 3–32 位字母、数字或下划线");
    if (pass.length() < 8 || pass.length() > 100) throw bad("密码长度为 8–100 位");
    try {
      db.update(
          "insert into account(id,username,display_name,password_hash,role_code,org_code)"
              + " values(?,?,?,?,?,?)",
          UUID.randomUUID().toString(),
          username,
          name,
          hash(pass),
          "OBSERVER",
          "public");
    } catch (org.springframework.dao.DuplicateKeyException e) {
      throw conflict("这个账号已被使用");
    }
  }

  static String hash(String password) {
    byte[] salt = new byte[16];
    new SecureRandom().nextBytes(salt);
    return Base64.getEncoder().encodeToString(salt)
        + "."
        + Base64.getEncoder().encodeToString(derive(password, salt));
  }

  private static boolean verify(String raw, String stored) {
    if (raw == null || raw.length() > 100) return false;
    String[] parts = stored.split("\\.");
    return MessageDigest.isEqual(
        derive(raw, Base64.getDecoder().decode(parts[0])), Base64.getDecoder().decode(parts[1]));
  }

  private static byte[] derive(String raw, byte[] salt) {
    PBEKeySpec spec = new PBEKeySpec(raw.toCharArray(), salt, 120000, 256);
    try {
      return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    } finally {
      spec.clearPassword();
    }
  }
}
