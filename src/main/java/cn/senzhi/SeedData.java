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
    seedKnowledge();
    seedPosts();
    seedQuestions();
    seedSamples();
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
      {"observer", "expert", "CLOSED", "戴胜的冠羽什么时候会张开？", "在草地见过戴胜，冠羽有时张开有时收拢，想问是兴奋才张开吗？"}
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
      {"seed-question-10", "冠羽张开主要和警戒、求偶、觅食兴奋有关，不是固定姿势。观察时可以记录它当时的生境和行为，比如刚落地觅食时常见张开。"}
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
