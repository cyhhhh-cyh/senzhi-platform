package cn.senzhi;

import javax.sql.DataSource;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 野外作业模块（马越乐）的旧库结构升级。
 *
 * 为什么需要这个类：
 *   schema.sql 使用 CREATE TABLE IF NOT EXISTS，只负责新建表；
 *   线上/演示库已经存在 field_task、field_visit 等老表时，新加的列不会自动出现。
 *   SeedData 是队友维护的文件，本模块不改它，所以在这里以「列/表不存在才补」的方式
 *   幂等补齐本次新增的字段与新表，保证旧库升级后无需手工执行 SQL。
 *
 * 执行顺序：实现 Ordered 并设为最高优先级，ApplicationRunner（SeedData）依赖这些列，
 * 而 InitializingBean.afterPropertiesSet 在容器启动早期执行，早于所有 ApplicationRunner，
 * 且此时 DataSource/JdbcTemplate 已就绪。任何一步失败都会让应用启动失败，
 * 避免「列没加上、业务跑一半才报错」的隐蔽问题。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class FieldSchemaInit implements InitializingBean {
  private final JdbcTemplate db;

  public FieldSchemaInit(JdbcTemplate db) {
    this.db = db;
  }

  @Override
  public void afterPropertiesSet() {
    // 任务（任务书 7(5)）：任务编号、调查目标、材料要求、计划版本、区域版本、执行范围、边界快照
    addColumn("field_task", "task_no", "VARCHAR(40) NOT NULL DEFAULT ''");
    addColumn("field_task", "survey_goal", "VARCHAR(300) NOT NULL DEFAULT ''");
    addColumn("field_task", "material_req", "VARCHAR(300) NOT NULL DEFAULT ''");
    addColumn("field_task", "plan_version", "INT NOT NULL DEFAULT 1");
    addColumn("field_task", "area_version", "INT NOT NULL DEFAULT 1");
    addColumn("field_task", "exec_scope", "VARCHAR(20) NOT NULL DEFAULT 'AREA'");
    addColumn("field_task", "boundary_snapshot", "VARCHAR(1000) NOT NULL DEFAULT ''");
    // 点位现场说明
    addColumn("field_point", "note", "VARCHAR(300) NOT NULL DEFAULT ''");
    // 采集：坐标系、定位时间、原始坐标、补位原因、观察记录、计划版本
    addColumn("field_visit", "crs", "VARCHAR(16) NOT NULL DEFAULT 'WGS84'");
    addColumn("field_visit", "located_at", "VARCHAR(30) NOT NULL DEFAULT ''");
    addColumn("field_visit", "raw_lat", "DOUBLE");
    addColumn("field_visit", "raw_lng", "DOUBLE");
    addColumn("field_visit", "fix_reason", "VARCHAR(300) NOT NULL DEFAULT ''");
    addColumn("field_visit", "obs_date", "DATE");
    addColumn("field_visit", "obs_habitat", "VARCHAR(100) NOT NULL DEFAULT ''");
    addColumn("field_visit", "obs_quantity", "INT");
    addColumn("field_visit", "obs_behavior", "VARCHAR(200) NOT NULL DEFAULT ''");
    addColumn("field_visit", "obs_species", "VARCHAR(100) NOT NULL DEFAULT ''");
    addColumn("field_visit", "obs_pending", "BOOLEAN NOT NULL DEFAULT FALSE");
    addColumn("field_visit", "plan_version", "INT NOT NULL DEFAULT 1");
    // 归档表与 field_visit 保持同一套新列，历史版本证据才不会缺字段
    addColumn("visit_archive", "crs", "VARCHAR(16) NOT NULL DEFAULT 'WGS84'");
    addColumn("visit_archive", "located_at", "VARCHAR(30) NOT NULL DEFAULT ''");
    addColumn("visit_archive", "raw_lat", "DOUBLE");
    addColumn("visit_archive", "raw_lng", "DOUBLE");
    addColumn("visit_archive", "fix_reason", "VARCHAR(300) NOT NULL DEFAULT ''");
    addColumn("visit_archive", "obs_date", "DATE");
    addColumn("visit_archive", "obs_habitat", "VARCHAR(100) NOT NULL DEFAULT ''");
    addColumn("visit_archive", "obs_quantity", "INT");
    addColumn("visit_archive", "obs_behavior", "VARCHAR(200) NOT NULL DEFAULT ''");
    addColumn("visit_archive", "obs_species", "VARCHAR(100) NOT NULL DEFAULT ''");
    addColumn("visit_archive", "obs_pending", "BOOLEAN NOT NULL DEFAULT FALSE");
    addColumn("visit_archive", "plan_version", "INT NOT NULL DEFAULT 1");
    // 作业区与分区：重点动植物、行政区划、版本；分区编号、负责人、版本
    addColumn("work_area", "key_species", "VARCHAR(200) NOT NULL DEFAULT ''");
    addColumn("work_area", "admin_region", "VARCHAR(100) NOT NULL DEFAULT ''");
    addColumn("work_area", "version", "INT NOT NULL DEFAULT 1");
    addColumn("work_sub_area", "code", "VARCHAR(30) NOT NULL DEFAULT ''");
    addColumn("work_sub_area", "manager_id", "VARCHAR(50)");
    addColumn("work_sub_area", "version", "INT NOT NULL DEFAULT 1");
    // 单位管理者授权（任务书 7(1)）：管理员为每个单位指定负责人账号
    addColumn("unit", "manager_id", "VARCHAR(50)");
    // 任务多边形（任务书 7(4)）：在作业区/分区范围内进一步绘制的任务范围边界
    addColumn("field_task", "task_boundary_json", "VARCHAR(1000) NOT NULL DEFAULT ''");
    // 无人机巡查计划（任务书 7(7)）：普查多边形、起降点、计划样线、影像要求、执行时间、
    // 样本采集要求，以及验收前填写的现场总结
    addColumn("field_task", "survey_boundary_json", "VARCHAR(1000) NOT NULL DEFAULT ''");
    addColumn("field_task", "takeoff_lat", "DOUBLE");
    addColumn("field_task", "takeoff_lng", "DOUBLE");
    addColumn("field_task", "flight_lines_json", "VARCHAR(2000) NOT NULL DEFAULT ''");
    addColumn("field_task", "image_req", "VARCHAR(300) NOT NULL DEFAULT ''");
    addColumn("field_task", "exec_time", "VARCHAR(200) NOT NULL DEFAULT ''");
    addColumn("field_task", "sample_req", "VARCHAR(200) NOT NULL DEFAULT ''");
    addColumn("field_task", "summary", "VARCHAR(1000) NOT NULL DEFAULT ''");
    // 架次（任务书 7(7)）：异常情况与执行时所依据的计划版本
    addColumn("drone_flight", "abnormal", "VARCHAR(300) NOT NULL DEFAULT ''");
    addColumn("drone_flight", "plan_version", "INT NOT NULL DEFAULT 1");
    // 任务样本中心（任务书 7(7)/(8)）：观察记录关联任务、架次与模拟计数
    addColumn("observation", "task_id", "VARCHAR(50)");
    addColumn("observation", "flight_id", "VARCHAR(50)");
    addColumn("observation", "count_est", "INT");
    // 旧库补索引：按任务查样本；MySQL 不支持 create index if not exists，用信息模式判断
    addIndex("observation", "idx_obs_task", "task_id");

    // 新表：schema.sql 在启动时已经创建（IF NOT EXISTS），这里再兜底一次，
    // 防止某些部署顺序下 schema.sql 未启用（spring.sql.init.mode）造成缺表。
    db.execute(
        "create table if not exists field_visit_photo ("
            + "id varchar(50) primary key, visit_id varchar(50) not null, ord int not null,"
            + " image_data longblob not null, mime varchar(40) not null default 'image/jpeg',"
            + " created_at timestamp not null default current_timestamp,"
            + " index idx_visit_photo (visit_id))");
    db.execute(
        "create table if not exists visit_photo_archive ("
            + "id bigint not null auto_increment primary key, visit_id varchar(50) not null,"
            + " ord int not null, image_data longblob not null,"
            + " mime varchar(40) not null default 'image/jpeg',"
            + " archived_at timestamp not null default current_timestamp,"
            + " index idx_visit_photo_archive (visit_id))");
    db.execute(
        "create table if not exists field_acceptance ("
            + "id varchar(50) primary key, task_id varchar(50) not null,"
            + " reviewer_id varchar(50) not null, result varchar(20) not null,"
            + " note varchar(400) not null, snapshot_json longtext,"
            + " created_at timestamp not null default current_timestamp,"
            + " index idx_acceptance_task (task_id, created_at))");
    db.execute(
        "create table if not exists project_member ("
            + "project_id varchar(50) not null, account_id varchar(50) not null,"
            + " created_at timestamp not null default current_timestamp,"
            + " primary key (project_id, account_id))");
    db.execute(
        "create table if not exists project_area ("
            + "project_id varchar(50) not null, area_id varchar(50) not null,"
            + " created_at timestamp not null default current_timestamp,"
            + " primary key (project_id, area_id))");
  }

  /** 列不存在才 ALTER；已有列重复执行不会报错。 */
  private void addColumn(String table, String column, String definition) {
    Integer n =
        db.queryForObject(
            "select count(*) from information_schema.columns"
                + " where table_schema=database() and table_name=? and column_name=?",
            Integer.class,
            table,
            column);
    if (n == null || n == 0) {
      db.execute("alter table " + table + " add column " + column + " " + definition);
    }
  }

  /** 索引不存在才建；按 information_schema.statistics 判断。 */
  private void addIndex(String table, String index, String column) {
    Integer n =
        db.queryForObject(
            "select count(*) from information_schema.statistics"
                + " where table_schema=database() and table_name=? and index_name=?",
            Integer.class,
            table,
            index);
    if (n == null || n == 0) {
      db.execute("create index " + index + " on " + table + " (" + column + ")");
    }
  }

  /**
   * 种子任务 campus-drone 的无人机巡查计划回填（任务书 7(7)）。
   *
   * <p>为什么放在 ApplicationReadyEvent 而不是上面的 afterPropertiesSet：
   * SeedData（队友维护、不可修改）在应用启动末尾才插入种子任务，按字母顺序它可能晚于本类；
   * 而 ApplicationReadyEvent 在所有 ApplicationRunner 执行完之后才触发，此时种子数据已就绪。
   * 只补「计划信息为空」的种子任务，用户自己新建的无人机任务由 FieldApi.create 写入，不会被覆盖。
   */
  @org.springframework.context.event.EventListener(
      org.springframework.boot.context.event.ApplicationReadyEvent.class)
  public void backfillSeedDronePlan() {
    try {
      int n =
          db.update(
              "update field_task set"
                  + " survey_boundary_json=?,takeoff_lat=?,takeoff_lng=?,flight_lines_json=?,"
                  + " image_req=?,exec_time=?,sample_req=?"
                  + " where id=? and task_mode='DRONE' and survey_boundary_json=''"
                  + " and exists (select 1 from work_sub_area where id=field_task.sub_area_id"
                  + "   and deleted=false)",
              "{\"type\":\"polygon\",\"vertices\":[{\"lat\":40.00190,\"lng\":116.33880},"
                  + "{\"lat\":40.00190,\"lng\":116.33970},{\"lat\":40.00250,\"lng\":116.33970},"
                  + "{\"lat\":40.00250,\"lng\":116.33880},{\"lat\":40.00190,\"lng\":116.33880}]}",
              40.00195,
              116.33890,
              "[{\"name\":\"L1\",\"vertices\":[{\"lat\":40.00195,\"lng\":116.33895},"
                  + "{\"lat\":40.00245,\"lng\":116.33945}]},"
                  + "{\"name\":\"L2\",\"vertices\":[{\"lat\":40.00240,\"lng\":116.33890},"
                  + "{\"lat\":40.00200,\"lng\":116.33960}]}]",
              "每架次至少 1 张航拍原图，覆盖普查区岸线植被；原图单独留存不得覆盖",
              "2026-12-12 09:00–11:00",
              "每个架次提交 1 条样本记录，重点识别岸线植被优势种",
              "campus-drone");
      if (n > 0) {
        db.update(
            "update drone_flight set plan_version=1"
                + " where task_id='campus-drone' and (plan_version is null or plan_version=0)");
      }
    } catch (Exception e) {
      // 回填失败不应阻止应用启动；页面在缺计划信息时会显示「未设置」并提示补全。
      System.err.println("无人机种子计划回填失败: " + e.getMessage());
    }
  }
}
