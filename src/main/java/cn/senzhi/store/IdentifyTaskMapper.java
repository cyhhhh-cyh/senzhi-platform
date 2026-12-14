package cn.senzhi.store;

import cn.senzhi.identify.IdentifyTask;
import java.util.List;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** JSP 识别模块的任务查询。列表不读取图片、录音和结果正文。 */
public interface IdentifyTaskMapper {
  String TASK_FIELDS =
      """
      select t.id,t.owner_id,t.task_type,t.file_name,t.status_code,
        date_format(t.created_at,'%Y-%m-%d %H:%i') as created,
        o.id as observation_id,o.state_code as review_state
      """;

  // 从关联的观察记录取出复核状态，尚未保存观察的任务也会查出来。
  String TASK_TABLE =
      """
      from identify_task t left join observation o on o.id=t.observation_id and o.deleted=false
      """;

  /** 按编号查任务详情，同时判断卡住的任务是否可以重试。 */
  @Select(
      TASK_FIELDS
          + """
      ,t.mime,t.sample_id,t.note,t.error_message,t.result_json,t.sound_task_id,t.lat,t.lng,
       (t.status_code='RUNNING' and t.updated_at < date_sub(current_timestamp, interval 5 minute))
         as restartable
      """
          + TASK_TABLE
          + " where t.id=#{id}")
  IdentifyTask find(@Param("id") String id);

  /** 将个人的新任务和旧知音历史一起分页，已关联到新版任务的录音只显示一次。 */
  @Select(
      """
      select * from (
      """
          + TASK_FIELDS
          + ",t.created_at as created_at,false as legacy_sound\n"
          + TASK_TABLE
          + """
        where t.owner_id=#{actor} and t.history_hidden=false
        union all
        select s.id,s.owner_id,'SOUND',coalesce(s.file_name,'录音'),'SUCCEEDED',
          date_format(s.created_at,'%Y-%m-%d %H:%i'),o.id,o.state_code,s.created_at,true
        from sound_task s
        left join observation o on o.id=(
          select related.id from observation related
          where related.sound_task_id=s.id and related.owner_id=s.owner_id and related.deleted=false
          order by related.created_at desc,related.id limit 1
        )
        where s.owner_id=#{actor} and s.deleted=false
          and not exists (select 1 from identify_task t where t.sound_task_id=s.id)
      ) combined_tasks
      order by created_at desc,id,legacy_sound limit 21 offset #{offset}
      """)
  List<IdentifyTask> history(@Param("actor") String actor, @Param("offset") int offset);

  /** 从个人列表移除记录，供观察详情和专家复核继续读取。 */
  @Update(
      """
      <script>
        update identify_task set history_hidden=true
        where owner_id=#{actor} and history_hidden=false and id in
        <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
      </script>
      """)
  int hideHistory(@Param("actor") String actor, @Param("ids") List<String> ids);

  /** 旧知音记录沿用原先的逻辑删除，录音和已关联的观察继续保留。 */
  @Update(
      """
      <script>
        update sound_task set deleted=true
        where owner_id=#{actor} and deleted=false
          and not exists (select 1 from identify_task t where t.sound_task_id=sound_task.id)
          and id in
        <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
      </script>
      """)
  int hideLegacySoundHistory(@Param("actor") String actor, @Param("ids") List<String> ids);

  /** 查询已分配给当前专家、仍等待复核的任务。 */
  @Select(
      TASK_FIELDS
          + TASK_TABLE
          + """
      where o.expert_id=#{expert} and o.state_code='PENDING'
      order by o.updated_at desc,t.id limit 21 offset #{offset}
      """)
  List<IdentifyTask> expertQueue(@Param("expert") String expert, @Param("offset") int offset);
}
