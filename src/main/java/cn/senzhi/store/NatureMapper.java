package cn.senzhi.store;

import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * MyBatis 查询接口（不用写 XML，用注解直接写 SQL）。
 * 知识点：MyBatis 动态 SQL（<where><if> 条件查询）与分页（LIMIT/OFFSET）。
 * 复杂聚合统计仍用 JdbcTemplate 写在 Controller/Service 里。
 */
public interface NatureMapper {

  /** 物种目录：类别筛选 + 中文名/学名/科名模糊搜索 + 分页。 */
  @Select(
      "<script>SELECT id,cn,latin,kind,family,en,clue,habitat,photo,credit,source,photo_source,license"
          + " FROM species <where> deleted=false"
          + " <if test=\"kind != ''\"> AND kind=#{kind}</if>"
          + " <if test=\"q != ''\"> AND (LOWER(cn) LIKE CONCAT('%',LOWER(#{q}),'%')"
          + " OR LOWER(latin) LIKE CONCAT('%',LOWER(#{q}),'%')"
          + " OR family LIKE CONCAT('%',#{q},'%'))</if>"
          + " </where> ORDER BY id LIMIT #{limit} OFFSET #{offset}</script>")
  List<Map<String, Object>> catalog(
      @Param("kind") String kind,
      @Param("q") String q,
      @Param("limit") int limit,
      @Param("offset") int offset);

  /** 单个物种（排除已逻辑删除的）。 */
  @Select("select * from species where id=#{id} and deleted=false")
  Map<String, Object> species(String id);

  /** 上传页的演示样图，以及主站图鉴中点选的任一物种照片。 */
  @Select("""
      select id,cn,kind from species
      where deleted=false and photo is not null
        and (id in ('ginkgo','lotus','kingfisher','hoopoe','mallard') or id=#{sample})
      order by id
      """)
  List<Map<String, Object>> identifySamples(@Param("sample") String sample);

  /** 单条观察（排除已删除的；带提交人姓名与专家结论名）。 */
  @Select(
      "select o.id,o.owner_id,o.sample_id,o.note,o.state_code,o.uncertain,"
          + " o.original_data is not null as original_available,o.expert_id,o.conclusion_id,"
          + " o.model_name,o.task_type,o.sound_task_id, a.display_name as owner_name,"
          + " cs.cn as conclusion_name,formatdatetime(o.created_at,'yyyy-MM-dd HH:mm') as created"
          + " from observation o join account a on a.id=o.owner_id"
          + " left join species cs on cs.id=o.conclusion_id"
          + " where o.id=#{id} and o.deleted=false")
  Map<String, Object> observation(String id);

  /** 某条观察的候选列表（按排名）。 */
  @Select(
      "select c.rank_no,c.similarity,s.id,s.cn,s.latin,s.photo,s.clue"
          + " from candidate c join species s on c.species_id=s.id"
          + " where c.observation_id=#{id} order by c.rank_no")
  List<Map<String, Object>> candidates(String id);

  /** 某条观察的事件流水（谁在什么时候做了什么）。 */
  @Select(
      "select e.id,e.event_type,e.body,e.image_data is not null as has_photo,"
          + " a.display_name as actor_name,"
          + " formatdatetime(e.created_at,'yyyy-MM-dd HH:mm') as created"
          + " from review_event e join account a on a.id=e.actor_id"
          + " where observation_id=#{id} order by e.id")
  List<Map<String, Object>> history(String id);

  /** 观察列表：queue=true 查分给专家本人的，否则查本人的；带第一名候选和专家结论。 */
  @Select(
      "<script>select o.id,o.note,o.state_code,o.uncertain,o.conclusion_id,o.sound_task_id,"
          + " (select t.id from identify_task t where t.observation_id=o.id"
          + " order by t.created_at desc,t.id limit 1) as identify_task_id,"
          + " s.cn as first_name,cs.cn as conclusion_name,"
          + " a.display_name as owner_name,"
          + " formatdatetime(o.created_at,'yyyy-MM-dd HH:mm') as created"
          + " from observation o join account a on a.id=o.owner_id"
          + " left join candidate c on c.observation_id=o.id and c.rank_no=1"
          + " left join species s on s.id=c.species_id"
          + " left join species cs on cs.id=o.conclusion_id"
          + " <choose><when test=\"queue\">where o.expert_id=#{actor} and o.deleted=false</when>"
          + "<otherwise>where o.owner_id=#{actor} and o.deleted=false</otherwise></choose>"
          + " order by o.updated_at desc, o.id limit #{limit} offset #{offset}</script>")
  List<Map<String, Object>> observations(
      @Param("actor") String actor,
      @Param("queue") boolean queue,
      @Param("limit") int limit,
      @Param("offset") int offset);
}
