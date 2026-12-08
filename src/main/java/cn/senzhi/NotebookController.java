package cn.senzhi;

import static cn.senzhi.Accounts.*;

import jakarta.servlet.http.HttpServletRequest;
import java.sql.*;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

@Controller
public class NotebookController {
  private final DataSource source;

  public NotebookController(DataSource source) {
    this.source = source;
  }

  @GetMapping("/notebook")
  public String notebook(HttpServletRequest req, Model model) throws SQLException {
    var actor = current(req);
    if (actor == null) return "redirect:/#records";
    var list = new ArrayList<Notebook>();
    try (Connection c = source.getConnection();
        PreparedStatement ps =
            c.prepareStatement(
                """
select o.id,o.note,o.state_code,s.cn from observation o join candidate k on k.observation_id=o.id and k.rank_no=1
join species s on s.id=k.species_id where o.owner_id=? order by o.created_at desc
""")) {
      ps.setString(1, actor.getId());
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          var row = new Notebook();
          row.setId(rs.getString(1));
          row.setNote(rs.getString(2));
          row.setState(rs.getString(3));
          row.setFirstName(rs.getString(4));
          list.add(row);
        }
      }
    }
    req.getServletContext().setAttribute("platformTitle", "森知自然观察台");
    req.getSession().setAttribute("notebookOwner", actor.getName());
    model.addAttribute("entries", list);
    return "notebook";
  }

  @GetMapping("/notebook/{id}/edit")
  public String edit(HttpServletRequest req, @PathVariable String id, Model model)
      throws SQLException {
    var actor = require(req);
    try (Connection c = source.getConnection();
        PreparedStatement ps =
            c.prepareStatement(
                "select id,note,state_code from observation where id=? and owner_id=?")) {
      ps.setString(1, id);
      ps.setString(2, actor.getId());
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) throw missing();
        var entry = new Notebook();
        entry.setId(rs.getString(1));
        entry.setNote(rs.getString(2));
        entry.setState(rs.getString(3));
        model.addAttribute("entry", entry);
      }
    }
    return "edit";
  }

  @PostMapping("/notebook/{id}/edit")
  public String save(HttpServletRequest req, @PathVariable String id, @RequestParam String note)
      throws SQLException {
    var actor = require(req);
    try (Connection c = source.getConnection();
        PreparedStatement ps =
            c.prepareStatement(
                "update observation set note=?,updated_at=current_timestamp where id=? and"
                    + " owner_id=? and state_code='SAVED'")) {
      ps.setString(1, text(note, 1200));
      ps.setString(2, id);
      ps.setString(3, actor.getId());
      if (ps.executeUpdate() != 1) throw conflict("仅可编辑自己尚未送审的观察笔记");
    }
    return "redirect:/notebook";
  }
}
