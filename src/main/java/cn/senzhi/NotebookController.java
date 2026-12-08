package cn.senzhi;

import static cn.senzhi.Accounts.conflict;
import static cn.senzhi.Accounts.current;
import static cn.senzhi.Accounts.missing;
import static cn.senzhi.Accounts.require;
import static cn.senzhi.Accounts.text;

import jakarta.servlet.http.HttpServletRequest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * “观察手记”页面控制器。
 * 蔡元涵负责（JDBC 知识点练习区）。
 *
 * 这里刻意不用 JdbcTemplate/MyBatis，而是用最原始的 JDBC：
 * DriverManager 拿到连接 → PreparedStatement 参数绑定（防 SQL 注入）→
 * try-with-resources 自动释放资源，配合 JSP + JavaBean 做动态列表和编辑页，
 * 演示 request/session/application 三种作用域。
 */
@Controller
public class NotebookController {

  private final DataSource source; // 连接池（Spring 注入）

  public NotebookController(DataSource source) {
    this.source = source;
  }

  /** 我的观察手记列表（JSP 渲染 /WEB-INF/jsp/notebook.jsp）。 */
  @GetMapping("/notebook")
  public String notebook(HttpServletRequest req, Model model) throws SQLException {
    Accounts.Actor actor = current(req);
    if (actor == null) {
      return "redirect:/#records"; // 没登录回首页
    }
    List<Notebook> list = new ArrayList<>();
    String sql =
        "select o.id,o.note,o.state_code,s.cn"
            + " from observation o join candidate k on k.observation_id=o.id and k.rank_no=1"
            + " join species s on s.id=k.species_id"
            + " where o.owner_id=? order by o.created_at desc";
    // JDBC 标准三步：连接 → 执行 → 释放（try-with-resources 自动关闭）
    try (Connection c = source.getConnection();
        PreparedStatement ps = c.prepareStatement(sql)) {
      ps.setString(1, actor.getId());
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          Notebook row = new Notebook();
          row.setId(rs.getString(1));
          row.setNote(rs.getString(2));
          row.setState(rs.getString(3));
          row.setFirstName(rs.getString(4));
          list.add(row);
        }
      }
    }
    // 演示三种作用域：application（全站）、session（会话）、request（Model 属性）
    req.getServletContext().setAttribute("platformTitle", "森知自然观察台");
    req.getSession().setAttribute("notebookOwner", actor.getName());
    model.addAttribute("entries", list);
    return "notebook";
  }

  /** 编辑页（只能编辑自己的、且状态为 SAVED 的笔记）。 */
  @GetMapping("/notebook/{id}/edit")
  public String edit(HttpServletRequest req, @PathVariable String id, Model model)
      throws SQLException {
    Accounts.Actor actor = require(req);
    String sql = "select id,note,state_code from observation where id=? and owner_id=?";
    try (Connection c = source.getConnection();
        PreparedStatement ps = c.prepareStatement(sql)) {
      ps.setString(1, id);
      ps.setString(2, actor.getId());
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          throw missing();
        }
        Notebook entry = new Notebook();
        entry.setId(rs.getString(1));
        entry.setNote(rs.getString(2));
        entry.setState(rs.getString(3));
        model.addAttribute("entry", entry);
      }
    }
    return "edit";
  }

  /** 保存编辑：带状态前置条件（where state_code='SAVED'），改完重定向回列表。 */
  @PostMapping("/notebook/{id}/edit")
  public String save(HttpServletRequest req, @PathVariable String id, @RequestParam String note)
      throws SQLException {
    Accounts.Actor actor = require(req);
    String sql =
        "update observation set note=?,updated_at=current_timestamp"
            + " where id=? and owner_id=? and state_code='SAVED'";
    try (Connection c = source.getConnection();
        PreparedStatement ps = c.prepareStatement(sql)) {
      ps.setString(1, text(note, 1200));
      ps.setString(2, id);
      ps.setString(3, actor.getId());
      if (ps.executeUpdate() != 1) {
        throw conflict("仅可编辑自己尚未送审的观察笔记");
      }
    }
    return "redirect:/notebook"; // POST 后重定向，防止刷新重复提交
  }
}
