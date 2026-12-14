-- ============================================================
-- 森知平台 · 演示数据一键重置（适配远端 main）
--
-- 远端种子数据（SeedData.java）：
--   任务 4 个：campus-walk（2点）/ campus-bird（3点）/ campus-drone（3点，无人机）
--             / wetland-walk（4点）
--   作业区 3 个：area-forest / area-bird / area-wetland
--   分区 2 个：sub-west / sub-east
--   种子采集记录 1 条：seed-visit-1（bird-a，DEMO 来源，EXCEPTION）
--
-- 重置目标：4 个任务回到干净状态 + 清掉演示时产生的所有派生数据
--
-- 用法：
--   cd "C:\Users\29578\Desktop\Java web\senzhi-latest"
--   Get-Content reset_demo.sql -Raw -Encoding UTF8 |
--     & "D:\senzhi-mysql\bin\mysql.exe" -u senzhi -pSenZhi2026 -h 127.0.0.1 -P 3307 --default-character-set=utf8mb4
-- ============================================================

SET NAMES utf8mb4;

-- 1. 清掉任务派生数据（采集、归档、事件、架次）
DELETE FROM visit_archive;
DELETE FROM field_visit WHERE id <> 'seed-visit-1';
DELETE FROM field_event WHERE task_id NOT IN ('campus-walk','campus-bird','campus-drone','wetland-walk');
DELETE FROM drone_flight;

-- 2. 清掉演示时新建的作业区与分区（保留种子 3 个作业区 + 2 个分区）
DELETE FROM work_sub_area WHERE id NOT IN ('sub-west','sub-east');
DELETE FROM work_area WHERE id NOT IN ('area-forest','area-bird','area-wetland');

-- 3. 清掉演示时新建的任务（保留种子 4 个）
DELETE FROM field_point WHERE task_id NOT IN ('campus-walk','campus-bird','campus-drone','wetland-walk');
DELETE FROM field_task WHERE id NOT IN ('campus-walk','campus-bird','campus-drone','wetland-walk');

-- 4. 任务状态恢复为种子值
UPDATE field_task SET state_code = 'ASSIGNED', deleted = FALSE
 WHERE id IN ('campus-walk','campus-drone');
UPDATE field_task SET state_code = 'ACTIVE', deleted = FALSE WHERE id = 'campus-bird';
UPDATE field_task SET state_code = 'DONE',  deleted = FALSE WHERE id = 'wetland-walk';

-- 5. 计划点半径恢复为种子值
UPDATE field_point SET radius = 80  WHERE task_id = 'campus-walk';
UPDATE field_point SET radius = 60  WHERE task_id = 'campus-bird';
UPDATE field_point SET radius = 100 WHERE task_id = 'campus-drone';
UPDATE field_point SET radius = 70  WHERE task_id = 'wetland-walk';

-- 6. 作业区恢复为已建档
UPDATE work_area SET state_code = 'ACTIVE', deleted = FALSE
 WHERE id IN ('area-forest','area-bird','area-wetland');

-- 7. 清掉今天演示产生的操作日志
DELETE FROM operation_log WHERE created_at >= CURDATE();

-- 8. 自检
SELECT id, title, state_code, task_mode, area_id FROM field_task ORDER BY id;
SELECT id, name, org_code FROM work_area ORDER BY id;
SELECT COUNT(*) AS visit_count FROM field_visit;
SELECT COUNT(*) AS flight_count FROM drone_flight;