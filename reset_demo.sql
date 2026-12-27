-- ============================================================
-- 森知平台 · 演示数据一键重置（适配当前 main；含作业区/项目/采集/验收新表）
--
-- 种子数据（SeedData.java）：
--   任务 4 个：campus-walk（2点）/ campus-bird（3点）/ campus-drone（3点，无人机）
--             / wetland-walk（4点）
--   作业区 3 个：area-forest / area-bird / area-wetland
--   分区 2 个：sub-west / sub-east
--   项目 2 个：proj-autumn（campus）/ proj-wetland（wetland）
--   种子采集记录 1 条：seed-visit-1（bird-a，DEMO 来源，EXCEPTION）
--   种子架次 1 条：seed-flight-1
--
-- 重置目标：4 个任务回到干净状态 + 清掉演示时产生的所有派生数据
--
-- 用法：
--   在项目根目录执行（数据库密码 123456，端口 3306）：
--   Get-Content reset_demo.sql -Raw -Encoding UTF8 |
--     & "C:\Program Files\MySQL\MySQL Server 8.4\bin\mysql.exe" -u senzhi -p123456 -h 127.0.0.1 -P 3306 --default-character-set=utf8mb4 senzhi
--   也可以直接执行：mysql -h 127.0.0.1 -u senzhi -p123456 senzhi < reset_demo.sql
-- ============================================================

SET NAMES utf8mb4;

-- 1. 清掉任务派生数据：采集（含照片/音频子表）、归档（含归档照片）、验收、事件、架次、项目成员/关联
DELETE FROM field_visit_photo;
DELETE FROM visit_photo_archive;
DELETE FROM field_acceptance;
DELETE FROM visit_archive;
DELETE FROM field_visit WHERE id <> 'seed-visit-1';
DELETE FROM field_event WHERE task_id NOT IN ('campus-walk','campus-bird','campus-drone','wetland-walk');
DELETE FROM drone_flight WHERE id <> 'seed-flight-1';
DELETE FROM project_member;
DELETE FROM project_area;
-- 任务样本中心（任务书 7(7)）：清掉挂在任务上的观察记录及其候选/复核记录
DELETE FROM review_event WHERE observation_id IN (SELECT id FROM observation WHERE task_id IS NOT NULL);
DELETE FROM candidate WHERE observation_id IN (SELECT id FROM observation WHERE task_id IS NOT NULL);
DELETE FROM observation WHERE task_id IS NOT NULL;

-- 1.1 种子架次若之前被清掉则补回（SeedData 只在表为空时插入）；补计划版本与异常列默认值
INSERT IGNORE INTO drone_flight(id,task_id,pilot_id,start_time,end_time,note,plan_version,abnormal) VALUES
  ('seed-flight-1','campus-drone','ranger','2026-12-12 09:10','2026-12-12 09:35',
   '教学演示架次：沿普查点航线拍摄岸线植被。',1,'');

-- 2. 清掉演示时新建的作业区与分区（保留种子 3 个作业区 + 2 个分区）
DELETE FROM work_sub_area WHERE id NOT IN ('sub-west','sub-east');
DELETE FROM work_area WHERE id NOT IN ('area-forest','area-bird','area-wetland');

-- 3. 清掉演示时新建的任务（保留种子 4 个）
DELETE FROM field_point WHERE task_id NOT IN ('campus-walk','campus-bird','campus-drone','wetland-walk');
DELETE FROM field_task WHERE id NOT IN ('campus-walk','campus-bird','campus-drone','wetland-walk');

-- 4. 任务状态、版本、删除标记恢复为种子值
UPDATE field_task SET state_code = 'ASSIGNED', deleted = FALSE,
    plan_version = 1, area_version = 1, worker_id = 'ranger'
 WHERE id IN ('campus-walk','campus-drone');
UPDATE field_task SET state_code = 'ACTIVE', deleted = FALSE,
    plan_version = 1, area_version = 1, worker_id = 'ranger'
 WHERE id = 'campus-bird';
UPDATE field_task SET state_code = 'DONE', deleted = FALSE,
    plan_version = 1, area_version = 1, worker_id = 'ranger2'
 WHERE id = 'wetland-walk';

-- 4.1 计划快照与执行范围恢复为种子值（重开计划/编辑作业区会改这两个字段）
--     种子任务均已发布：快照取所选执行范围（分区任务取分区边界），执行范围 AREA/SUB 按是否选分区记
UPDATE field_task SET
    boundary_snapshot = (SELECT boundary_json FROM work_area w WHERE w.id = field_task.area_id),
    exec_scope = 'AREA', task_boundary_json = ''
 WHERE id IN ('campus-walk','campus-bird','wetland-walk');
UPDATE field_task SET
    boundary_snapshot = (SELECT boundary_json FROM work_sub_area s WHERE s.id = field_task.sub_area_id),
    exec_scope = 'SUB', task_boundary_json = ''
 WHERE id = 'campus-drone';

-- 4.1.1 无人机巡查计划（任务书 7(7)）恢复为 FieldSchemaInit 回填的种子值；现场总结清空
UPDATE field_task SET
    survey_boundary_json = '{"type":"polygon","vertices":[{"lat":40.00190,"lng":116.33880},{"lat":40.00190,"lng":116.33970},{"lat":40.00250,"lng":116.33970},{"lat":40.00250,"lng":116.33880},{"lat":40.00190,"lng":116.33880}]}',
    takeoff_lat = 40.00195, takeoff_lng = 116.33890,
    flight_lines_json = '[{"name":"L1","vertices":[{"lat":40.00195,"lng":116.33895},{"lat":40.00245,"lng":116.33945}]},{"name":"L2","vertices":[{"lat":40.00240,"lng":116.33890},{"lat":40.00200,"lng":116.33960}]}]',
    image_req = '每架次至少 1 张航拍原图，覆盖普查区岸线植被；原图单独留存不得覆盖',
    exec_time = '2026-12-12 09:00–11:00',
    sample_req = '每个架次提交 1 条样本记录，重点识别岸线植被优势种',
    summary = ''
 WHERE id = 'campus-drone';
UPDATE field_task SET sample_req = '' WHERE id <> 'campus-drone';
UPDATE drone_flight SET plan_version = 1 WHERE id = 'seed-flight-1';

-- 4.2 计划点：半径、照片要求、备注恢复为种子值
UPDATE field_point SET radius = 80, must_visit = TRUE, min_photos = 1, note = '' WHERE task_id = 'campus-walk';
UPDATE field_point SET radius = 60, must_visit = TRUE, min_photos = 1, note = '' WHERE task_id = 'campus-bird';
UPDATE field_point SET radius = 100, must_visit = TRUE, min_photos = 1, note = '' WHERE task_id = 'campus-drone';
UPDATE field_point SET radius = 70, must_visit = TRUE, min_photos = 1, note = '' WHERE task_id = 'wetland-walk';

-- 4.3 种子采集那一条的现场说明/观察记录清空（保留它本身，供演示核验例外）
UPDATE field_visit SET note = '演示用种子采集记录', fix_reason = '', obs_date = NULL,
    obs_habitat = '', obs_quantity = NULL, obs_behavior = '', obs_species = '',
    obs_pending = FALSE
 WHERE id = 'seed-visit-1';

-- 5. 作业区恢复为已建档、启用、版本 1；单位管理者授权清空
UPDATE work_area SET state_code = 'ACTIVE', deleted = FALSE, version = 1
 WHERE id IN ('area-forest','area-bird','area-wetland');
UPDATE work_sub_area SET deleted = FALSE, version = 1, code = '', manager_id = NULL
 WHERE id IN ('sub-west','sub-east');
UPDATE unit SET manager_id = NULL;
UPDATE account SET org_code = 'public' WHERE id = 'observer';
UPDATE account SET org_code = 'campus' WHERE id IN ('expert','ranger','manager','admin','sysadmin');
UPDATE account SET org_code = 'wetland' WHERE id IN ('observer2','expert2','ranger2','manager2');

-- 6. 项目恢复为种子值
UPDATE project SET deleted = FALSE WHERE id IN ('proj-autumn','proj-wetland');
DELETE FROM project WHERE id NOT IN ('proj-autumn','proj-wetland');

-- 7. 清掉今天演示产生的操作日志
DELETE FROM operation_log WHERE created_at >= CURDATE();

-- 8. 自检
SELECT id, title, state_code, task_mode, area_id, plan_version FROM field_task ORDER BY id;
SELECT id, name, org_code, state_code, version FROM work_area ORDER BY id;
SELECT id, code, name, area_id, manager_id FROM work_sub_area ORDER BY id;
SELECT COUNT(*) AS visit_count FROM field_visit;
SELECT COUNT(*) AS photo_count FROM field_visit_photo;
SELECT COUNT(*) AS acceptance_count FROM field_acceptance;
SELECT COUNT(*) AS flight_count FROM drone_flight;
SELECT id, name FROM project ORDER BY id;
