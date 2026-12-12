package cn.senzhi.store;

import cn.senzhi.identify.IdentifyTask;
import java.util.List;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** JSP 识别模块的任务查询。列表不读取图片、录音和结果正文。 */
public interface IdentifyTaskMapper {
  String TASK_FIELDS = """
      select t.id,t.owner_id,t.task_type,t.file_name,t.status_code,
        formatdatetime(t.created_at,'yyyy-MM-dd HH:mm') as created,
        o.id as observation_id,o.state_code as review_state
      """;

  String TASK_TABLE = """
      from identify_task t left join observation o on o.id=t.observation_id and o.deleted=false
      """;

  @Select(TASK_FIELDS + """
      ,t.mime,t.sample_id,t.note,t.error_message,t.result_json,t.sound_task_id,
       (t.status_code='RUNNING' and t.updated_at < dateadd('MINUTE',-5,current_timestamp))
         as restartable
      """ + TASK_TABLE + " where t.id=#{id}")
  IdentifyTask find(@Param("id") String id);

  @Select(TASK_FIELDS + TASK_TABLE + """
      where t.owner_id=#{actor} and t.history_hidden=false
      order by t.created_at desc,t.id limit 21 offset #{offset}
      """)
  List<IdentifyTask> history(@Param("actor") String actor, @Param("offset") int offset);

  /** 从个人列表移除记录，供观察详情和专家复核继续读取。 */
  @Update("""
      <script>
        update identify_task set history_hidden=true
        where owner_id=#{actor} and history_hidden=false and id in
        <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
      </script>
      """)
  int hideHistory(@Param("actor") String actor, @Param("ids") List<String> ids);

  @Select(TASK_FIELDS + TASK_TABLE + """
      where o.expert_id=#{expert} and o.state_code='PENDING'
      order by o.updated_at desc,t.id limit 21 offset #{offset}
      """)
  List<IdentifyTask> expertQueue(@Param("expert") String expert, @Param("offset") int offset);
}
