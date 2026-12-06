package cn.senzhi.store;

import java.util.*;
import org.apache.ibatis.annotations.*;

public interface NatureMapper {
  @Select(
      """
<script>SELECT id,cn,latin,kind,family,en,clue,habitat,photo,credit,source,photo_source,license FROM species
<where>deleted=false<if test="kind != ''">AND kind=#{kind}</if>
<if test="q != ''">AND (LOWER(cn) LIKE CONCAT('%',LOWER(#{q}),'%') OR LOWER(latin) LIKE CONCAT('%',LOWER(#{q}),'%') OR family LIKE CONCAT('%',#{q},'%'))</if>
</where> ORDER BY id LIMIT #{limit} OFFSET #{offset}</script>
""")
  List<Map<String, Object>> catalog(
      @Param("kind") String kind,
      @Param("q") String q,
      @Param("limit") int limit,
      @Param("offset") int offset);

  @Select("select * from species where id=#{id} and deleted=false")
  Map<String, Object> species(String id);

  @Select(
      """
select o.id,o.owner_id,o.sample_id,o.note,o.state_code,o.uncertain,o.original_data is not null as original_available,o.expert_id,o.conclusion_id,o.model_name,o.task_type,
 a.display_name as owner_name,cs.cn as conclusion_name,formatdatetime(o.created_at,'yyyy-MM-dd HH:mm') as created
 from observation o join account a on a.id=o.owner_id left join species cs on cs.id=o.conclusion_id where o.id=#{id} and o.deleted=false
""")
  Map<String, Object> observation(String id);

  @Select(
      """
select c.rank_no,c.similarity,s.id,s.cn,s.latin,s.photo,s.clue from candidate c join species s on c.species_id=s.id
 where c.observation_id=#{id} order by c.rank_no
""")
  List<Map<String, Object>> candidates(String id);

  @Select(
      """
select e.id,e.event_type,e.body,e.image_data is not null as has_photo,a.display_name as actor_name,
 formatdatetime(e.created_at,'yyyy-MM-dd HH:mm') as created from review_event e join account a on a.id=e.actor_id
 where observation_id=#{id} order by e.id
""")
  List<Map<String, Object>> history(String id);

  @Select(
      """
<script>select o.id,o.note,o.state_code,o.uncertain,o.conclusion_id, s.cn as first_name,cs.cn as conclusion_name,
 a.display_name as owner_name,formatdatetime(o.created_at,'yyyy-MM-dd HH:mm') as created
 from observation o join account a on a.id=o.owner_id join candidate c on c.observation_id=o.id and c.rank_no=1
 join species s on s.id=c.species_id left join species cs on cs.id=o.conclusion_id
 <choose><when test="queue">where o.expert_id=#{actor} and o.deleted=false</when><otherwise>where o.owner_id=#{actor} and o.deleted=false</otherwise></choose>
 order by o.updated_at desc, o.id limit #{limit} offset #{offset}</script>
""")
  List<Map<String, Object>> observations(
      @Param("actor") String actor,
      @Param("queue") boolean queue,
      @Param("limit") int limit,
      @Param("offset") int offset);
}
