package cn.senzhi;

import static cn.senzhi.Accounts.bad;
import static cn.senzhi.Accounts.missing;
import static cn.senzhi.Accounts.text;

import cn.senzhi.store.NoticeMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 站内通知的读、删和目标跳转。 */
@Service
public class NoticeService {
  private final NoticeMapper notices;

  public NoticeService(NoticeMapper notices) {
    this.notices = notices;
  }

  public List<Map<String, Object>> inbox(String recipient) {
    return notices.inbox(recipient);
  }

  public int unread(String recipient) {
    return notices.unread(recipient);
  }

  public void mark(String recipient, long id) {
    notices.mark(recipient, id);
  }

  public void markAll(String recipient) {
    notices.markAll(recipient);
  }

  @Transactional
  public String open(String recipient, long id) {
    Map<String, Object> row = notices.target(recipient, id);
    if (row == null) {
      throw missing();
    }
    notices.mark(recipient, id);
    String target = (String) row.get("target_id");
    if (!target.matches("[A-Za-z0-9_-]{1,50}")) {
      return "/community/notices";
    }
    return switch ((String) row.get("target_type")) {
      case "POST" -> "/community/posts/" + target;
      case "QUESTION" -> "/community/questions/" + target;
      case "OBSERVATION" -> "/#obs/" + target;
      default -> "/community/notices";
    };
  }

  @Transactional
  @Audited("批量删除通知")
  public Map<String, Object> delete(String recipient, List<?> ids) {
    if (ids == null || ids.isEmpty() || ids.size() > 200) {
      throw bad("请先勾选要删除的通知，每次最多 200 条");
    }
    List<Map<String, Object>> results = new ArrayList<>();
    int count = 0;
    for (Object value : ids) {
      String id = text(value, 20);
      boolean removed = false;
      try {
        removed = notices.delete(recipient, Long.parseLong(id)) == 1;
      } catch (NumberFormatException ignored) {
        // 兼容旧接口传来的字符串编号。
      }
      if (removed) {
        count++;
        results.add(Map.of("id", id, "ok", true));
      } else {
        results.add(Map.of("id", id, "ok", false, "reason", "删除失败"));
      }
    }
    return Map.of("results", results, "okCount", count, "failCount", ids.size() - count);
  }
}
