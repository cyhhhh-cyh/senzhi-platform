package cn.senzhi.store;

import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 站内通知查询。每次操作都按收件人限制范围。 */
public interface NoticeMapper {
  @Select("""
      select id,target_id,body,is_read,formatdatetime(created_at,'yyyy-MM-dd HH:mm') as created
      from notice where recipient=#{recipient} order by id desc limit 50
      """)
  List<Map<String, Object>> inbox(@Param("recipient") String recipient);

  @Select("select count(*) from notice where recipient=#{recipient} and is_read=false")
  int unread(@Param("recipient") String recipient);

  @Select("""
      select n.target_id,
        case
          when exists(select 1 from post p where p.id=n.target_id and p.deleted=false) then 'POST'
          when exists(select 1 from expert_question q where q.id=n.target_id and q.deleted=false) then 'QUESTION'
          when exists(select 1 from observation o where o.id=n.target_id and o.deleted=false) then 'OBSERVATION'
          else 'INBOX'
        end as target_type
      from notice n where n.id=#{id} and n.recipient=#{recipient}
      """)
  Map<String, Object> target(@Param("recipient") String recipient, @Param("id") long id);

  @Update("update notice set is_read=true where id=#{id} and recipient=#{recipient}")
  void mark(@Param("recipient") String recipient, @Param("id") long id);

  @Update("update notice set is_read=true where recipient=#{recipient} and is_read=false")
  void markAll(@Param("recipient") String recipient);

  @Delete("delete from notice where id=#{id} and recipient=#{recipient}")
  int delete(@Param("recipient") String recipient, @Param("id") long id);
}
