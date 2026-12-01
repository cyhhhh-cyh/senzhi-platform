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
            "insert into account values (?,?,?,?,?,?)",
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
  }
}
