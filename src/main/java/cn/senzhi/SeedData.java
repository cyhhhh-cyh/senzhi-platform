package cn.senzhi;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.boot.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class SeedData implements ApplicationRunner {
  private final JdbcTemplate db;
  private final ObjectMapper json;

  public SeedData(JdbcTemplate db, ObjectMapper json) {
    this.db = db;
    this.json = json;
  }

  @Override
  @Transactional
  public void run(ApplicationArguments args) throws Exception {
    String[][] users = {
      {"observer", "林同学", "OBSERVER", "public"},
      {"expert", "周老师", "EXPERT", "campus"},
      {"ranger", "陈队员", "RANGER", "campus"},
      {"manager", "何老师", "MANAGER", "campus"},
      {"admin", "演示管理员", "ADMIN", "campus"},
      {"ranger2", "湿地队员", "RANGER", "wetland"}
    };
    for (String[] u : users)
      if (db.queryForObject("select count(*) from account where id=?", Integer.class, u[0]) == 0)
        db.update(
            "insert into account(id,username,display_name,password_hash,role_code,org_code)"
                + " values (?,?,?,?,?,?)",
            u[0],
            u[0],
            u[1],
            Accounts.hash("SenZhi2026!"),
            u[2],
            u[3]);
    try (var input = new ClassPathResource("catalog.json").getInputStream()) {
      List<Map<String, Object>> rows = json.readValue(input, new TypeReference<>() {});
      for (var r : rows)
        db.update(
            "merge into species"
                + " (id,cn,latin,kind,family,en,clue,habitat,photo,credit,source,photo_source,license)"
                + " key(id) values(?,?,?,?,?,?,?,?,?,?,?,?,?)",
            r.get("id"),
            r.get("cn"),
            r.get("latin"),
            r.get("kind"),
            r.get("family"),
            r.get("en"),
            r.get("clue"),
            r.get("habitat"),
            r.get("photo"),
            r.get("credit"),
            r.get("source"),
            r.get("photoSource"),
            r.get("license"));
    }
    seedTaxon();
    if (db.queryForObject("select count(*) from field_task where id='campus-walk'", Integer.class)
        == 0) {
      db.update(
          "insert into"
              + " field_task(id,title,area_name,org_code,manager_id,worker_id,brief,state_code)"
              + " values(?,?,?,?,?,?,?,?)",
          "campus-walk",
          "校园林地两点走查",
          "教学示范区",
          "campus",
          "manager",
          "ranger",
          "到两个计划点各拍一张照片，记录看到的植物或鸟类。内置点位为构造的教学坐标。",
          "ASSIGNED");
      db.update(
          "insert into field_point values(?,?,?,?,?,?,?)",
          "walk-a",
          "campus-walk",
          1,
          "林缘入口",
          40.00140,
          116.33840,
          80);
      db.update(
          "insert into field_point values(?,?,?,?,?,?,?)",
          "walk-b",
          "campus-walk",
          2,
          "水岸步道",
          40.00210,
          116.33930,
          80);
    }
    if (db.queryForObject("select count(*) from field_task where id='campus-bird'", Integer.class)
        == 0) {
      db.update(
          "insert into"
              + " field_task(id,title,area_name,org_code,manager_id,worker_id,brief,state_code)"
              + " values(?,?,?,?,?,?,?,?)",
          "campus-bird",
          "校园观鸟台三点巡查",
          "观鸟教学区",
          "campus",
          "manager",
          "ranger",
          "沿观鸟台、林间步道与湿地栈桥各采集一张生境照片，记录可见鸟类。坐标为构造的教学坐标。",
          "ASSIGNED");
      String[][] pts = {
        {"bird-a", "观鸟台东侧", "40.00180", "116.34100", "60"},
        {"bird-b", "林间步道", "40.00090", "116.33980", "60"},
        {"bird-c", "湿地栈桥", "40.00240", "116.34020", "60"},
      };
      int ord = 0;
      for (String[] p : pts)
        db.update(
            "insert into field_point values(?,?,?,?,?,?,?)",
            p[0],
            "campus-bird",
            ++ord,
            p[1],
            Double.parseDouble(p[2]),
            Double.parseDouble(p[3]),
            Integer.parseInt(p[4]));
    }
  }

  private void seedTaxon() throws Exception {
    try (var input = new ClassPathResource("taxon.json").getInputStream()) {
      List<Map<String, Object>> roots = json.readValue(input, new TypeReference<>() {});
      for (var r : roots) insertNode(r, null, 0);
    }
  }

  private void insertNode(Map<String, Object> node, Object parent, int ord) {
    String id = (String) node.get("id");
    db.update(
        "merge into taxon (id,parent_id,name,latin,rank_code,ord,source)"
            + " key(id) values(?,?,?,?,?,?,?)",
        id,
        parent,
        node.get("name"),
        node.get("latin"),
        node.get("rank"),
        ord,
        node.getOrDefault("source", "教学演示整理"));
    Object species = node.get("species");
    if (species != null)
      db.update("update species set taxon_id=? where id=?", id, species);
    var kids = (List<Map<String, Object>>) node.get("children");
    if (kids == null) return;
    int i = 0;
    for (var k : kids) insertNode(k, id, i++);
  }
}
