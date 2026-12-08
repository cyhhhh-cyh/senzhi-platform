package cn.senzhi;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 启动初始化数据。
 * 首次启动时自动执行：建演示账号、灌 30 种物种档案、灌生物分类树、建两个示例走查任务。
 * 都带“不存在才插入”的判断，所以重复启动不会重复造数据。
 */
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
    seedAccounts();
    seedSpecies();
    seedTaxon();
    seedTasks();
  }

  /** 演示账号（密码都是 SenZhi2026!，PBKDF2 哈希后入库）。 */
  private void seedAccounts() {
    String[][] users = {
      {"observer", "林同学", "OBSERVER", "public"},
      {"expert", "周老师", "EXPERT", "campus"},
      {"ranger", "陈队员", "RANGER", "campus"},
      {"manager", "何老师", "MANAGER", "campus"},
      {"admin", "演示管理员", "ADMIN", "campus"},
      {"ranger2", "湿地队员", "RANGER", "wetland"}
    };
    for (String[] u : users) {
      int count = db.queryForObject("select count(*) from account where id=?", Integer.class, u[0]);
      if (count == 0) {
        db.update(
            "insert into account(id,username,display_name,password_hash,role_code,org_code)"
                + " values (?,?,?,?,?,?)",
            u[0],
            u[0],
            u[1],
            Accounts.hash("SenZhi2026!"),
            u[2],
            u[3]);
      }
    }
  }

  /** 物种档案：读 catalog.json，MERGE 方式插入（存在则更新，不存在则新建）。 */
  private void seedSpecies() throws Exception {
    try (InputStream input = new ClassPathResource("catalog.json").getInputStream()) {
      List<Map<String, Object>> rows =
          json.readValue(input, new TypeReference<List<Map<String, Object>>>() {});
      for (Map<String, Object> r : rows) {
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
    }
  }

  /** 生物分类树：读 taxon.json 递归插入节点，并把物种挂到种级叶节点。 */
  private void seedTaxon() throws Exception {
    try (InputStream input = new ClassPathResource("taxon.json").getInputStream()) {
      List<Map<String, Object>> roots =
          json.readValue(input, new TypeReference<List<Map<String, Object>>>() {});
      for (Map<String, Object> r : roots) {
        insertNode(r, null, 0);
      }
    }
  }

  /** 递归插入一个分类节点及其子节点。 */
  @SuppressWarnings("unchecked")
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
    // 种级节点带 species 字段：把物种的 taxon_id 指到这个节点
    Object species = node.get("species");
    if (species != null) {
      db.update("update species set taxon_id=? where id=?", id, species);
    }
    List<Map<String, Object>> kids = (List<Map<String, Object>>) node.get("children");
    if (kids == null) {
      return;
    }
    int i = 0;
    for (Map<String, Object> k : kids) {
      insertNode(k, id, i++);
    }
  }

  /** 两个示例走查任务（教学坐标）。 */
  private void seedTasks() {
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
      insertPoint("walk-a", "campus-walk", 1, "林缘入口", 40.00140, 116.33840, 80);
      insertPoint("walk-b", "campus-walk", 2, "水岸步道", 40.00210, 116.33930, 80);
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
      insertPoint("bird-a", "campus-bird", 1, "观鸟台东侧", 40.00180, 116.34100, 60);
      insertPoint("bird-b", "campus-bird", 2, "林间步道", 40.00090, 116.33980, 60);
      insertPoint("bird-c", "campus-bird", 3, "湿地栈桥", 40.00240, 116.34020, 60);
    }
  }

  private void insertPoint(String id, String taskId, int ord, String label, double lat, double lng,
      int radius) {
    db.update(
        "insert into field_point values(?,?,?,?,?,?,?)",
        id,
        taskId,
        ord,
        label,
        lat,
        lng,
        radius);
  }
}
