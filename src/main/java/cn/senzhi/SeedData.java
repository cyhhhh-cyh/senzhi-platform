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
    migrate();
    seedAccounts();
    seedSpecies();
    seedTaxon();
    seedAreas();
    seedUnits();
    seedProjects();
    seedTasks();
    seedVisit();
    seedObservations();
    seedKnowledge();
    seedPosts();
    seedQuestions();
    seedSamples();
  }

  /**
   * 老库结构升级：schema.sql 只负责新建表（IF NOT EXISTS），
   * 已存在的老库（含演示数据）在这里做幂等补列，重复启动不报错。
   */
  private void migrate() {
    addColumnIfMissing("expert_question", "preferred_expert_id", "VARCHAR(50)");
    addColumnIfMissing("expert_question", "direction", "VARCHAR(60)");
    addColumnIfMissing("expert_question", "attachment_data", "LONGBLOB");
    addColumnIfMissing("expert_question", "attachment_mime", "VARCHAR(30)");
    addColumnIfMissing("expert_question", "observation_id", "VARCHAR(50)");
    addColumnIfMissing("expert_reply", "attachment_data", "LONGBLOB");
    addColumnIfMissing("expert_reply", "attachment_mime", "VARCHAR(30)");
    addColumnIfMissing("field_point", "must_visit",
        "BOOLEAN NOT NULL DEFAULT TRUE");
    addColumnIfMissing("field_point", "min_photos",
        "INT NOT NULL DEFAULT 1");
  }

  private void addColumnIfMissing(String table, String column, String definition) {
    int n =
        db.queryForObject(
            "select count(*) from information_schema.columns"
                + " where table_schema=database() and table_name=? and column_name=?",
            Integer.class,
            table,
            column);
    if (n == 0) {
      db.execute("alter table " + table + " add column " + column + " " + definition);
    }
  }

  /**
   * 演示账号（密码都是 SenZhi2026!，PBKDF2 哈希后入库）。
   * 任务书要求至少两个测试单位并配置齐全各角色：campus（教学单位）与 wetland（湿地单位），
   * 管理员分两类：admin 是超级管理员，sysadmin 是系统管理员（课程内共用 ADMIN 角色、职责在注释与文档区分）。
   */
  private void seedAccounts() {
    String[][] users = {
      {"observer", "林同学", "OBSERVER", "public"},
      {"expert", "周老师", "EXPERT", "campus"},
      {"ranger", "陈队员", "RANGER", "campus"},
      {"manager", "何老师", "MANAGER", "campus"},
      {"admin", "超级管理员", "ADMIN", "campus"},
      {"sysadmin", "系统管理员", "ADMIN", "campus"},
      {"observer2", "湿地同学", "OBSERVER", "wetland"},
      {"expert2", "湿地专家", "EXPERT", "wetland"},
      {"ranger2", "湿地队员", "RANGER", "wetland"},
      {"manager2", "湿地带队人", "MANAGER", "wetland"}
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
            "insert into species"
                + " (id,cn,latin,kind,family,en,clue,habitat,photo,credit,source,photo_source,license)"
                + " values(?,?,?,?,?,?,?,?,?,?,?,?,?) as new"
                + " on duplicate key update cn=new.cn,latin=new.latin,kind=new.kind,family=new.family,"
                + " en=new.en,clue=new.clue,habitat=new.habitat,photo=new.photo,credit=new.credit,"
                + " source=new.source,photo_source=new.photo_source,license=new.license",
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
        "insert into taxon (id,parent_id,name,latin,rank_code,ord,source)"
            + " values(?,?,?,?,?,?,?) as new"
            + " on duplicate key update parent_id=new.parent_id,name=new.name,latin=new.latin,"
            + " rank_code=new.rank_code,ord=new.ord,source=new.source",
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

  /**
   * 单位（任务书 7(1)）：至少两个测试单位，用来验证单位间数据隔离。
   */
  private void seedUnits() {
    if (db.queryForObject("select count(*) from unit", Integer.class) > 0) {
      return;
    }
    String[][] units = {
      {"campus", "教学示范单位", "课程演示用的校园调查单位"},
      {"wetland", "湿地调查单位", "湿地样区的调查单位"},
      {"public", "社会公众", "注册用户默认单位"}
    };
    for (String[] u : units) {
      db.update("insert into unit(org_code,name,intro) values(?,?,?)", u[0], u[1], u[2]);
    }
  }

  /**
   * 调查项目（任务书 7(1)）：单位按项目组织作业任务。
   */
  private void seedProjects() {
    if (db.queryForObject("select count(*) from project", Integer.class) > 0) {
      return;
    }
    String[][] projects = {
      {"proj-autumn", "campus", "秋季生物多样性调查", "manager", "围绕校园林地与观鸟区开展秋季物候与鸟类调查"},
      {"proj-wetland", "wetland", "湿地越冬水鸟监测", "manager2", "对湿地样区越冬水鸟做周期性巡查"}
    };
    for (String[] p : projects) {
      db.update(
          "insert into project(id,org_code,name,manager_id,note) values(?,?,?,?,?)",
          p[0], p[1], p[2], p[3], p[4]);
    }
  }

  /**
   * 作业区与分区（任务书 7(3)(4)）：3 个有边界的作业区，
   * 其中“林地样区”划分 2 个分区（西区林缘 / 东区水岸）。
   * 边界都是构造的教学坐标，矩形存对角点、圆形存圆心半径、多边形存闭合顶点。
   */
  private void seedAreas() {
    if (db.queryForObject("select count(*) from work_area", Integer.class) > 0) {
      return;
    }
    insertArea("area-forest", "林地样区", "campus", "manager", "针阔混交林与林缘草地",
        40.00200, 116.33875,
        "{\"type\":\"rect\",\"lat1\":40.0005,\"lng1\":116.3375,\"lat2\":40.0035,\"lng2\":116.3400}");
    insertArea("area-bird", "观鸟教学区", "campus", "manager", "林间步道与观鸟台",
        40.00170, 116.34020,
        "{\"type\":\"polygon\",\"vertices\":[{\"lat\":40.0006,\"lng\":116.3388},{\"lat\":40.0006,\"lng\":116.3416},{\"lat\":40.0028,\"lng\":116.3416},{\"lat\":40.0028,\"lng\":116.3396},{\"lat\":40.0016,\"lng\":116.3388},{\"lat\":40.0006,\"lng\":116.3388}]}");
    insertArea("area-wetland", "湿地样区", "wetland", "manager2", "浅水湿地与芦苇荡",
        40.00300, 116.34200,
        "{\"type\":\"circle\",\"radius\":500}");
    // 林地样区的两个分区（矩形，都在父作业区内）
    insertSubArea("sub-west", "area-forest", "西区林缘",
        "{\"type\":\"rect\",\"lat1\":40.0010,\"lng1\":116.3378,\"lat2\":40.0018,\"lng2\":116.3390}");
    insertSubArea("sub-east", "area-forest", "东区水岸",
        "{\"type\":\"rect\",\"lat1\":40.0018,\"lng1\":116.3386,\"lat2\":40.0026,\"lng2\":116.3398}");
  }

  private void insertArea(String id, String name, String org, String manager, String habitat,
      double centerLat, double centerLng, String boundary) {
    db.update(
        "insert into work_area(id,name,org_code,manager_id,habitat,center_lat,center_lng,boundary_json,state_code)"
            + " values(?,?,?,?,?,?,?,?,'ACTIVE')",
        id, name, org, manager, habitat, centerLat, centerLng, boundary);
  }

  private void insertSubArea(String id, String areaId, String name, String boundary) {
    db.update(
        "insert into work_sub_area(id,area_id,name,boundary_json,state_code)"
            + " values(?,?,?,?,'ACTIVE')",
        id, areaId, name, boundary);
  }

  /**
   * 示例走查任务（任务书要求至少 4 项区内任务、地面与无人机各不少于 1 项、合计 12 个计划点）。
   * 全部关联作业区（area_id），点位都在作业区边界内；无人机任务另含一条架次记录。
   */
  private void seedTasks() {
    if (db.queryForObject("select count(*) from field_task", Integer.class) > 0) {
      return;
    }
    // 1. 地面走查（林地样区整个作业区，2 个点）
    db.update(
        "insert into field_task(id,title,area_name,org_code,manager_id,worker_id,brief,state_code,task_mode,area_id,project_id,target_species,priority,start_date,end_date)"
            + " values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
        "campus-walk", "校园林地两点走查", "林地样区", "campus", "manager", "ranger",
        "到两个计划点各拍一张照片，记录看到的植物或鸟类。内置点位为构造的教学坐标。",
        "ASSIGNED", "GROUND", "area-forest", "proj-autumn", "ginkgo", "高",
        java.sql.Date.valueOf("2026-12-10"), java.sql.Date.valueOf("2026-12-18"));
    insertPoint("walk-a", "campus-walk", 1, "林缘入口", 40.00140, 116.33840, 80);
    insertPoint("walk-b", "campus-walk", 2, "水岸步道", 40.00210, 116.33930, 80);
    // 2. 地面走查（观鸟教学区，3 个点，进行中且带一条定位例外的采集记录）
    db.update(
        "insert into field_task(id,title,area_name,org_code,manager_id,worker_id,brief,state_code,task_mode,area_id,project_id,target_species,priority,start_date,end_date)"
            + " values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
        "campus-bird", "校园观鸟台三点巡查", "观鸟教学区", "campus", "manager", "ranger",
        "沿观鸟台、林间步道与湿地栈桥各采集一张生境照片，记录可见鸟类。坐标为构造的教学坐标。",
        "ACTIVE", "GROUND", "area-bird", "proj-autumn", null, "中",
        java.sql.Date.valueOf("2026-12-08"), java.sql.Date.valueOf("2026-12-20"));
    insertPoint("bird-a", "campus-bird", 1, "观鸟台东侧", 40.00180, 116.34100, 60);
    insertPoint("bird-b", "campus-bird", 2, "林间步道", 40.00090, 116.33980, 60);
    insertPoint("bird-c", "campus-bird", 3, "湿地栈桥", 40.00240, 116.34020, 60);
    // 3. 无人机巡查（林地样区东区水岸分区，3 个普查点，含一条架次）
    db.update(
        "insert into field_task(id,title,area_name,org_code,manager_id,worker_id,brief,state_code,task_mode,area_id,sub_area_id,project_id,target_species,priority,start_date,end_date)"
            + " values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
        "campus-drone", "水岸无人机普查", "林地样区", "campus", "manager", "ranger",
        "用无人机对东区水岸做一遍普查，拍摄岸线植被与水面。坐标为构造的教学坐标。",
        "ASSIGNED", "DRONE", "area-forest", "sub-east", "proj-autumn", null, "低",
        java.sql.Date.valueOf("2026-12-12"), java.sql.Date.valueOf("2026-12-15"));
    insertPoint("drone-a", "campus-drone", 1, "普查点A", 40.00200, 116.33900, 100);
    insertPoint("drone-b", "campus-drone", 2, "普查点B", 40.00220, 116.33920, 100);
    insertPoint("drone-c", "campus-drone", 3, "普查点C", 40.00240, 116.33950, 100);
    db.update(
        "insert into drone_flight(id,task_id,pilot_id,start_time,end_time,note) values(?,?,?,?,?,?)",
        "seed-flight-1", "campus-drone", "ranger", "2026-12-12 09:10", "2026-12-12 09:35",
        "教学演示架次：沿普查点航线拍摄岸线植被。");
    // 4. 湿地单位地面走查（湿地样区，4 个点，已验收完成）
    db.update(
        "insert into field_task(id,title,area_name,org_code,manager_id,worker_id,brief,state_code,task_mode,area_id,project_id,target_species,priority,start_date,end_date)"
            + " values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
        "wetland-walk", "湿地芦苇荡四点巡查", "湿地样区", "wetland", "manager2", "ranger2",
        "沿芦苇荡四个方向各采集一张生境照片。坐标为构造的教学坐标。",
        "DONE", "GROUND", "area-wetland", "proj-wetland", null, "中",
        java.sql.Date.valueOf("2026-11-20"), java.sql.Date.valueOf("2026-11-30"));
    insertPoint("wet-a", "wetland-walk", 1, "北岸", 40.00320, 116.34180, 80);
    insertPoint("wet-b", "wetland-walk", 2, "东岸", 40.00310, 116.34240, 80);
    insertPoint("wet-c", "wetland-walk", 3, "南岸", 40.00260, 116.34190, 80);
    insertPoint("wet-d", "wetland-walk", 4, "西岸", 40.00340, 116.34220, 80);
  }

  /** 给“观鸟台三点巡查”补一条教学模拟采集（定位例外，等待带队人核验）。 */
  private void seedVisit() throws Exception {
    if (db.queryForObject("select count(*) from field_visit", Integer.class) > 0) {
      return;
    }
    db.update(
        "insert into field_visit(id,point_id,worker_id,lat,lng,accuracy_m,source_type,distance_m,result_code,note,image_data)"
            + " values(?,?,?,?,?,?,?,?,?,?,?)",
        "seed-visit-1", "bird-a", "ranger", 40.00180, 116.34100, null, "DEMO", 0.0,
        "EXCEPTION", "电脑端教学演示：使用标记的教学坐标模拟采集。", readStatic("static/photos/lotus.jpg"));
    db.update(
        "insert into field_event(task_id,actor_id,action_name,body) values(?,?,?,?)",
        "campus-bird", "ranger", "提交点位", "观鸟台东侧 · DEMO · 等待带队人核验");
  }

  /**
   * 观察记录种子：20 条（任务书要求不少于 20 条），覆盖“已保存 / 待复核 / 专家已确认”三种状态；
   * 已确认的记录 conclusion_id 指向物种，供物种详情的“经审核观察记录”展示。
   */
  private void seedObservations() throws Exception {
    if (db.queryForObject("select count(*) from observation", Integer.class) > 0) {
      return;
    }
    List<Map<String, Object>> species =
        db.queryForList("select id,photo from species where deleted=false");
    java.util.HashMap<String, byte[]> photos = new java.util.HashMap<>();
    for (Map<String, Object> s : species) {
      String path = "static" + s.get("photo");
      try (java.io.InputStream in = new ClassPathResource(path).getInputStream()) {
        photos.put((String) s.get("id"), in.readAllBytes());
      }
    }
    // 物种ID, 观察者, 状态（SAVED / PENDING / 物种ID 表示专家已确认）, 说明
    String[][] rows = {
      {"ginkgo", "observer", "SAVED", "图书馆东侧银杏大道，扇形叶片金黄，约 30 株，树下有落果。"},
      {"lotus", "observer", "SAVED", "人工湖西侧浅水区，荷叶已开始枯黄，残存两朵花。"},
      {"kingfisher", "observer", "SAVED", "人工湖东南角芦苇秆上停留约两分钟，蓝绿色背羽。"},
      {"bulbul", "observer", "SAVED", "银杏林冠层活动，头顶白斑明显，叫声清脆多变。"},
      {"magpie", "ranger", "SAVED", "操场边杨树上两只，黑白配色，尾羽长，叫声响。"},
      {"sparrow", "observer", "SAVED", "食堂后墙边觅食群，约 20 只，取食落下的米粒。"},
      {"heron", "observer", "SAVED", "湿地浅水区站立，灰白色，脖子呈 S 形，约 70 厘米高。"},
      {"butterfly", "observer", "SAVED", "花园百日菊上访花，翅白色带黑斑，翅膀开合慢。"},
      {"dragonfly", "ranger", "SAVED", "水边芦苇上方悬停后快速转向，翅透明带橙色斑。"},
      {"pine", "observer", "SAVED", "主楼西侧针叶树，树皮鳞片状，球果约 8 厘米。"},
      {"crape", "observer2", "SAVED", "湿地单位门口两株紫薇，树皮光滑，花期已过。"},
      {"dove", "observer2", "SAVED", "湿地木栈道边一对斑鸠，后颈珠斑明显，缓步觅食。"},
      {"swallow", "observer", "PENDING", "湖区上空低飞掠过水面，飞行快速，想请专家确认家燕还是金腰燕。"},
      {"hoopoe", "observer", "PENDING", "草地觅食，冠羽展开，喙细长下弯，求确认。"},
      {"mallard", "ranger", "PENDING", "湖面成对游动，雄鸟头部绿色，雌鸟棕麻色，求确认。"},
      {"woodpecker", "observer", "PENDING", "听到敲击树干的声音，只拍到背影，求专家确认种类。"},
      {"ginkgo", "observer", "ginkgo", "专家已确认：扇形叶、二叉分枝叶脉，银杏无误。"},
      {"lotus", "observer", "lotus", "专家已确认：盾状叶、花梗直立，莲（荷花）无误。"},
      {"kingfisher", "ranger", "kingfisher", "专家已确认：背部蓝色、下体橙色，普通翠鸟。"},
      {"bulbul", "observer2", "bulbul", "专家已确认：头顶白色枕斑、黄绿色体羽，白头鹎。"}
    };
    int i = 1;
    for (String[] r : rows) {
      String id = "seed-obs-" + (i++);
      boolean pending = "PENDING".equals(r[2]);
      boolean confirmed = !pending && !"SAVED".equals(r[2]);
      // 教学构造坐标：在校园样地范围内分散排布，供“观察记录地理分布”地图使用
      double lat = 40.0006 + (i % 9) * 0.00035;
      double lng = 116.3378 + (i % 7) * 0.00055;
      db.update(
          "insert into observation(id,owner_id,note,sample_id,image_data,state_code,model_name,uncertain,expert_id,conclusion_id,task_type,lat,lng)"
              + " values(?,?,?,?,?,?,?,?,?,?,?,?,?)",
          id,
          r[1],
          r[3],
          r[0],
          photos.get(r[0]),
          r[2],
          "CLIP ViT-B/32 本地模型（教学演示）",
          false,
          pending ? "expert" : null,
          confirmed ? r[0] : null,
          "GENERAL",
          lat,
          lng);
      db.update(
          "insert into candidate(observation_id,rank_no,species_id,similarity) values(?,?,?,?)",
          id, 1, r[0], 0.85 + (i % 10) * 0.01);
      db.update(
          "insert into review_event(observation_id,actor_id,event_type,body) values(?,?,?,?)",
          id, r[1], "SAVED", "已保存照片及本地模型的候选");
    }
  }

  private void insertPoint(String id, String taskId, int ord, String label, double lat, double lng,
      int radius) {
    insertPoint(id, taskId, ord, label, lat, lng, radius, true, 1);
  }

  private void insertPoint(String id, String taskId, int ord, String label, double lat, double lng,
      int radius, boolean mustVisit, int minPhotos) {
    db.update(
        "insert into field_point(id,task_id,ord,label,lat,lng,radius,must_visit,min_photos)"
            + " values(?,?,?,?,?,?,?,?,?)",
        id,
        taskId,
        ord,
        label,
        lat,
        lng,
        radius,
        mustVisit,
        minPhotos);
  }

  /** 知识关系图谱：8 个知识实体 + 20 条三元组关系（物种—关系—实体）。 */
  private void seedKnowledge() {
    if (db.queryForObject("select count(*) from knowledge_entity", Integer.class) > 0) {
      return;
    }
    String[][] entities = {
      {"hab-city", "城市绿地", "HABITAT", "公园、校园、行道树等城市绿化环境"},
      {"hab-wetland", "湿地水域", "HABITAT", "池塘、湖泊、河岸等淡水环境"},
      {"hab-forest", "针阔混交林", "HABITAT", "针叶树与阔叶树混生的林地"},
      {"hab-farm", "农田与旷野", "HABITAT", "农田、草地与开阔地"},
      {"food-insect", "昆虫", "FOOD", "以昆虫为食的物种的主要食物"},
      {"food-seed", "植物种子", "FOOD", "取食植物种子与果实"},
      {"food-fish", "小鱼虾", "FOOD", "水域中的小型鱼类与水生动物"},
      {"food-nectar", "花蜜花粉", "FOOD", "访花取蜜的昆虫食物"}
    };
    for (String[] e : entities) {
      db.update(
          "insert into knowledge_entity(id,name,type,note) values(?,?,?,?)", e[0], e[1], e[2], e[3]);
    }
    // 20 条关系：物种ID, 实体ID, 关系类型, 说明
    String[][] rels = {
      {"ginkgo", "hab-city", "栖息于", "校园与行道树常见"},
      {"ginkgo", "food-seed", "取食", "种子（白果）为动物食物"},
      {"lotus", "hab-wetland", "栖息于", "池塘浅水区"},
      {"lotus", "food-nectar", "供蜜", "花朵供昆虫访花"},
      {"kingfisher", "hab-wetland", "栖息于", "河岸与水塘边"},
      {"kingfisher", "food-fish", "取食", "主食小鱼虾"},
      {"bulbul", "hab-city", "栖息于", "城市绿地常见"},
      {"bulbul", "food-seed", "取食", "喜食浆果与种子"},
      {"sparrow", "hab-city", "栖息于", "居民区与农田附近"},
      {"sparrow", "food-seed", "取食", "主食谷物与草籽"},
      {"squirrel", "hab-forest", "栖息于", "针阔混交林树冠层"},
      {"squirrel", "food-seed", "取食", "坚果与种子"},
      {"pine", "hab-forest", "栖息于", "山地针叶林"},
      {"butterfly", "food-nectar", "取食", "访花吸蜜"},
      {"butterfly", "hab-city", "栖息于", "花园与绿地"},
      {"heron", "hab-wetland", "栖息于", "浅水与芦苇荡"},
      {"heron", "food-fish", "取食", "鱼虾与蛙类"},
      {"magpie", "hab-city", "栖息于", "林缘与城市"},
      {"magpie", "food-insect", "取食", "昆虫与杂食"},
      {"hoopoe", "food-insect", "取食", "草地昆虫"}
    };
    for (String[] rel : rels) {
      db.update(
          "insert into knowledge_relation(species_id,entity_id,rel_type,note) values(?,?,?,?)",
          rel[0],
          rel[1],
          rel[2],
          rel[3]);
    }
  }

  /** 社区帖子：10 条已发布内容（覆盖观察笔记/科普分享/求鉴定三类）。 */
  private void seedPosts() {
    if (db.queryForObject("select count(*) from post", Integer.class) > 0) {
      return;
    }
    String[][] posts = {
      {"observer", "NOTE", "校园银杏观察记录", "今天下午在图书馆东侧的银杏大道走了两圈。十月底的银杏叶已经大半转黄，扇形叶片落了一地。最吸引我的是几只白头鹎在枝头啄食未落的果实，叫声清脆。已用平台识图功能核对，第一候选就是银杏。"},
      {"observer", "NOTE", "水岸边的一次晨观", "清晨六点半来到人工湖边，看到一只普通翠鸟停在芦苇秆上，蓝绿色的背羽在晨光里很显眼。停留了约两分钟就俯冲入水，很快衔着一条小鱼飞走了。可惜没来得及拍清楚。"},
      {"expert", "SCIENCE", "如何区分白鹭与苍鹭", "不少同学分不清白鹭和苍鹭。简单记三点：白鹭通体白色、体型较小、嘴黑色；苍鹭以灰白色为主、体型大、头顶有黑色冠羽。飞行时白鹭缩脖明显，苍鹭脖子常呈 S 形。下次在湿地看到可以对照。"},
      {"expert", "SCIENCE", "银杏为什么被称为活化石", "银杏是现存最古老的裸子植物之一，亲缘物种大多在冰期灭绝，只剩下银杏一个种延续至今，因此被称为“活化石”。校园里的银杏多是栽培个体，秋季金黄是它最容易被认出的特征。"},
      {"observer", "IDENTIFY", "求鉴定：草地上的紫色小花", "实习楼南侧草坪里看到一片紫色小花，舌状花紫色、中心凸起，茎上有细毛。我用识图功能得到“紫松果菊”候选，想请专家确认是不是。"},
      {"observer", "IDENTIFY", "求鉴定：一只灰褐色的斑鸠", "宿舍楼窗台常停一只斑鸠，后颈有黑底白点的“珠颈”斑块。识图提示是珠颈斑鸠，求确认。"},
      {"expert", "SCIENCE", "冬季观鸟装备建议", "冬季观鸟注意三点：一是保暖，帽子手套比想象中重要；二是望远镜 8×42 规格最通用；三是安静，鸟类对声音敏感。新手建议先在学校绿地熟悉白头鹎、麻雀、喜鹊这些留鸟。"},
      {"observer", "NOTE", "银杏大道捡到的一片叶子", "今天在银杏大道捡了一片特别完整的扇形叶，两面都金黄，叶脉放射状分布。夹在书里做了标本，编号 2026-11-07。附上照片。"},
      {"expert", "SCIENCE", "为什么说“不要惊扰鸟类”", "拍摄和观察野生动物应保持安全距离。繁殖期的鸟类被反复惊扰可能弃巢，越冬水鸟频繁起飞会大量消耗体能。这也是平台要求野外观察注明距离和来源的原因——好的记录应该是负责任的记录。"},
      {"observer", "IDENTIFY", "求鉴定：树枝上黑白相间的小鸟", "在操场边的杨树上看到一只黑白相间的鸟，尾巴长，叫声“喳喳”。识图第一候选是喜鹊，但我不确定是喜鹊还是灰喜鹊，求专家帮忙看。"}
    };
    int i = 1;
    for (String[] p : posts) {
      db.update(
          "insert into post(id,author_id,category,title,body,state_code) values(?,?,?,?,?,'PUBLISHED')",
          "seed-post-" + (i++),
          p[0],
          p[1],
          p[2],
          p[3]);
    }
  }

  /** 专家问答：10 条问题（含已答复、已分派、待分配、已关闭各状态）。 */
  private void seedQuestions() {
    if (db.queryForObject("select count(*) from expert_question", Integer.class) > 0) {
      return;
    }
    String[][] qs = {
      {"observer", "expert", "ASSIGNED", "如何判断一只鸟是不是白头鹎？", "校园里常见一种头顶有白色斑块的鸟，叫声很复杂，我拍到侧面照片，想请专家讲一下和白头鹎的区分要点。"},
      {"observer", "expert", "ASSIGNED", "银杏叶子发黄是生病了吗？", "十月中旬银杏叶就大面积变黄，有同学说是缺营养，我觉得是正常物候，想请教专家。"},
      {"observer", "expert", "REPLIED", "如何提交有效的野外观察记录？", "我在做校园物候记录，想请教：一条合格的野外观察记录应该包含哪些信息？照片和定位是不是必须的？"},
      {"observer", "expert", "REPLIED", "湿地看到白鹭群，怎么记录数量？", "上周在湿地看到一群小白鹭，大概二十多只，数不清，这种情况数量怎么填？"},
      {"observer", "expert", "REPLIED", "手机拍鸟总是糊，有什么技巧？", "我用手机拍树上的鸟，十张有八张糊。是不是一定要用长焦相机？手机有什么补救办法？"},
      {"observer", "expert", "REPLIED", "校园里哪些地方适合观察鸟类？", "想在学校里找个固定点位长期观察鸟类，求推荐几个生境类型不同的地方。"},
      {"observer", null, "OPEN", "萤火虫在北方城市还能看到吗？", "读到资料说萤火虫对水质很敏感，想知道北京地区还有没有稳定种群，校园里有可能见到吗？"},
      {"observer", null, "OPEN", "植物标本的叶片怎么压制？", "想做银杏叶标本，夹在书里总是发霉变脆，想请教规范的压制方法。"},
      {"observer", "expert", "REPLIED", "喜鹊和灰喜鹊怎么区分？", "两种鸟都是黑白配色，我总是搞混。求一个快速区分的方法。"},
      {"observer", "expert", "CLOSED", "戴胜的冠羽什么时候会张开？", "在草地见过戴胜，冠羽有时张开有时收拢，想问是兴奋才张开吗？"},
      {"observer", "expert", "ACCEPTED", "湿地里的鸭子是野生的吗？", "湖里常年有一群绿头鸭，冬天也不飞走，想知道是野生种群还是人工放养。"},
      {"observer", "expert", "WAIT_SUPP", "如何拍清楚逆光下的树叶？", "下午拍银杏叶总是发黑，试过手动对焦还是糊，想请专家指点。"}
    };
    int i = 1;
    for (String[] q : qs) {
      db.update(
          "insert into expert_question(id,asker_id,expert_id,title,body,state_code,public_flag)"
              + " values(?,?,?,?,?,?,true)",
          "seed-question-" + (i++),
          q[0],
          q[1],
          q[3],
          q[4],
          q[2]);
    }
    // 给已答复的问题补答复内容
    String[][] replies = {
      {"seed-question-3", "一条合格的观察记录至少要包含：日期与时间、地点（经纬度或可定位描述）、物种或暂定名（不确定就填“待鉴定”）、数量、行为或形态说明、生境，最好附照片。定位和照片不是硬性必须，但有它们记录更有价值，也便于专家复核。"},
      {"seed-question-4", "数量不确定时建议写“约 20+”，并在说明里注明是估算。以后多练固定样线计数，先数 10 只做参照再估整群，会越来越准。"},
      {"seed-question-5", "手机拍鸟先保证三点：把快门速度交给光线好的时段、用屏幕点一下鸟对焦、身体找依托减少晃动。拍清不一定需要长焦，先拍“认得出的特征”，再追求画质。"},
      {"seed-question-6", "推荐三个类型：人工湖及周边湿地（水鸟）、图书馆东侧银杏林与草坪（白头鹎、斑鸠、喜鹊）、食堂后墙边的小树林（麻雀与戴胜）。固定每周同一时段走一圈，就是很好的校园物候样线。"},
      {"seed-question-9", "最简单记两处：喜鹊体型明显更大、翅膀和尾羽带金属蓝绿色光泽、腹部白色；灰喜鹊整体更小、头顶黑色、身体蓝灰色。再看叫声，喜鹊“喳喳”粗响，灰喜鹊细碎。"},
      {"seed-question-10", "冠羽张开主要和警戒、求偶、觅食兴奋有关，不是固定姿势。观察时可以记录它当时的生境和行为，比如刚落地觅食时常见张开。"},
      {"seed-question-11", "（需要补充材料）请换个时间（上午顺光）重新拍一张叶背与叶缘的照片，附上拍摄时间。"},
      {"seed-question-12", "已受理：先按“顺光 + 点按主体对焦 + 放大 2 倍裁切”的方法拍，拿到新照片再给你判断。"}
    };
    for (String[] rp : replies) {
      db.update(
          "insert into expert_reply(question_id,author_id,body) values(?,?,?)", rp[0], "expert", rp[1]);
    }
  }

  /** 物种样本：60 条（图像 40 + 音频 20，含 5 条待鉴定），关联至少 10 个物种。 */
  private void seedSamples() throws Exception {
    if (db.queryForObject("select count(*) from species_sample", Integer.class) > 0) {
      return;
    }
    // 读全部物种的照片字节，用来生成图像样本
    List<Map<String, Object>> species = db.queryForList("select id,photo from species where deleted=false");
    java.util.HashMap<String, byte[]> photos = new java.util.HashMap<>();
    for (Map<String, Object> s : species) {
      String path = "static" + s.get("photo");
      try (java.io.InputStream in = new ClassPathResource(path).getInputStream()) {
        photos.put((String) s.get("id"), in.readAllBytes());
      }
    }
    // 音频样本用内置演示音频
    byte[] wav1 = readStatic("static/audio/bird-1.wav");
    byte[] wav2 = readStatic("static/audio/bird-2.wav");
    byte[] wav3 = readStatic("static/audio/bird-3.wav");
    byte[][] waves = {wav1, wav2, wav3};

    int seq = 0;
    // 40 条图像样本：取前 20 个物种，每物种 2 条（来源轮换 识别/观察/录入）
    int speciesCount = 0;
    for (Map<String, Object> s : species) {
      if (speciesCount >= 20) {
        break;
      }
      String sid = (String) s.get("id");
      byte[] photo = photos.get(sid);
      for (int k = 0; k < 2; k++) {
        seq++;
        db.update(
            "insert into species_sample(id,species_id,media_type,file_data,mime,file_name,source_type,uploader_id)"
                + " values(?,?,?,?,?,?,?,?)",
            "seed-sample-" + seq,
            sid,
            "IMAGE",
            photo,
            "image/jpeg",
            "样本图-" + seq + ".jpg",
            k == 0 ? "识别" : "观察",
            "observer");
      }
      speciesCount++;
    }
    // 20 条音频样本：演示音频轮流，关联鸟种
    String[] birdSpecies = {"bulbul", "kingfisher", "swallow", "sparrow", "hoopoe"};
    for (int k = 0; k < 20; k++) {
      seq++;
      db.update(
          "insert into species_sample(id,species_id,media_type,file_data,mime,file_name,source_type,uploader_id)"
              + " values(?,?,?,?,?,?,?,?)",
          "seed-sample-" + seq,
          birdSpecies[k % birdSpecies.length],
          "AUDIO",
          waves[k % 3],
          "audio/wav",
          "鸣声样本-" + (k + 1) + ".wav",
          "录入",
          "expert");
    }
    // 5 条待鉴定样本（species 为空）
    for (int k = 0; k < 5; k++) {
      seq++;
      db.update(
          "insert into species_sample(id,species_id,media_type,file_data,mime,file_name,source_type,uploader_id)"
              + " values(?,null,?,?,?,?,?,?)",
          "seed-sample-" + seq,
          "IMAGE",
          photos.get("ginkgo"),
          "image/jpeg",
          "待鉴定-" + (k + 1) + ".jpg",
          "观察",
          "observer");
    }
  }

  private byte[] readStatic(String path) throws Exception {
    try (java.io.InputStream in = new ClassPathResource(path).getInputStream()) {
      return in.readAllBytes();
    }
  }
}
