-- ============================================================
-- 森知自然观察台 · MySQL 建表脚本（课程风格：SQL 与 Java 分离）
-- 说明：所有表均 IF NOT EXISTS，重复启动不丢数据；
--       首次启动后由 SeedData 写入演示账号与物种档案。
-- ============================================================

CREATE TABLE IF NOT EXISTS account (
  id VARCHAR(50) PRIMARY KEY, username VARCHAR(50) NOT NULL UNIQUE, display_name VARCHAR(80) NOT NULL,
  password_hash VARCHAR(240) NOT NULL, role_code VARCHAR(20) NOT NULL, org_code VARCHAR(50) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  disabled BOOLEAN NOT NULL DEFAULT FALSE, deleted BOOLEAN NOT NULL DEFAULT FALSE,
  security_question VARCHAR(100), security_answer VARCHAR(100)
);

CREATE TABLE IF NOT EXISTS species (
  id VARCHAR(40) PRIMARY KEY, cn VARCHAR(100) NOT NULL, latin VARCHAR(120) NOT NULL, kind VARCHAR(12) NOT NULL,
  family VARCHAR(80) NOT NULL, en VARCHAR(100) NOT NULL, clue VARCHAR(600) NOT NULL, habitat VARCHAR(200) NOT NULL,
  photo VARCHAR(200), credit VARCHAR(400), source VARCHAR(400), photo_source VARCHAR(400), license VARCHAR(40),
  taxon_id VARCHAR(50), deleted BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE IF NOT EXISTS taxon (
  id VARCHAR(50) PRIMARY KEY, parent_id VARCHAR(50), name VARCHAR(100) NOT NULL,
  latin VARCHAR(120) NOT NULL, rank_code VARCHAR(12) NOT NULL, ord INT NOT NULL DEFAULT 0,
  source VARCHAR(200), INDEX idx_taxon_parent (parent_id)
);

CREATE TABLE IF NOT EXISTS expert_apply (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id VARCHAR(50) NOT NULL, direction VARCHAR(60) NOT NULL, intro VARCHAR(600) NOT NULL,
  state_code VARCHAR(20) NOT NULL, review_note VARCHAR(400),
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS observation (
  id VARCHAR(50) PRIMARY KEY, owner_id VARCHAR(50) NOT NULL, note VARCHAR(1200) NOT NULL,
  sample_id VARCHAR(40), image_data LONGBLOB, state_code VARCHAR(20) NOT NULL,
  model_name VARCHAR(80) NOT NULL, uncertain BOOLEAN NOT NULL, expert_id VARCHAR(50),
  conclusion_id VARCHAR(40), created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  original_data LONGBLOB, original_mime VARCHAR(30),
  deleted BOOLEAN NOT NULL DEFAULT FALSE,
  task_type VARCHAR(20) NOT NULL DEFAULT 'GENERAL',
  sound_task_id VARCHAR(50),
  lat DOUBLE, lng DOUBLE,
  task_id VARCHAR(50), flight_id VARCHAR(50), count_est INT,
  INDEX idx_obs_owner (owner_id, created_at), INDEX idx_obs_expert (expert_id, state_code),
  INDEX idx_obs_task (task_id)
);

CREATE TABLE IF NOT EXISTS candidate (
  observation_id VARCHAR(50) NOT NULL, rank_no INT NOT NULL,
  species_id VARCHAR(40) NOT NULL, similarity DOUBLE NOT NULL,
  PRIMARY KEY (observation_id, rank_no), UNIQUE KEY uk_candidate (observation_id, species_id)
);

CREATE TABLE IF NOT EXISTS review_event (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, observation_id VARCHAR(50) NOT NULL,
  actor_id VARCHAR(50) NOT NULL, event_type VARCHAR(24) NOT NULL,
  body VARCHAR(1200) NOT NULL, image_data LONGBLOB, created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_events_obs (observation_id, id)
);

CREATE TABLE IF NOT EXISTS notice (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, recipient VARCHAR(50) NOT NULL,
  target_id VARCHAR(50) NOT NULL, body VARCHAR(250) NOT NULL, is_read BOOLEAN NOT NULL DEFAULT FALSE,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS field_task (
  id VARCHAR(50) PRIMARY KEY, title VARCHAR(120) NOT NULL, area_name VARCHAR(100) NOT NULL,
  org_code VARCHAR(50) NOT NULL, manager_id VARCHAR(50) NOT NULL,
  worker_id VARCHAR(50) NOT NULL, brief VARCHAR(400) NOT NULL,
  state_code VARCHAR(24) NOT NULL, created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  deleted BOOLEAN NOT NULL DEFAULT FALSE,
  task_mode VARCHAR(10) NOT NULL DEFAULT 'GROUND',
  area_id VARCHAR(50),
  sub_area_id VARCHAR(50),
  project_id VARCHAR(50),
  target_species VARCHAR(40),
  priority VARCHAR(10) NOT NULL DEFAULT '中',
  start_date DATE, end_date DATE,
  task_no VARCHAR(40) NOT NULL DEFAULT '',
  survey_goal VARCHAR(300) NOT NULL DEFAULT '',
  material_req VARCHAR(300) NOT NULL DEFAULT '',
  plan_version INT NOT NULL DEFAULT 1,
  area_version INT NOT NULL DEFAULT 1,
  exec_scope VARCHAR(20) NOT NULL DEFAULT 'AREA',
  boundary_snapshot VARCHAR(1000) NOT NULL DEFAULT '',
  task_boundary_json VARCHAR(1000) NOT NULL DEFAULT '',
  survey_boundary_json VARCHAR(1000) NOT NULL DEFAULT '',
  takeoff_lat DOUBLE, takeoff_lng DOUBLE,
  flight_lines_json VARCHAR(2000) NOT NULL DEFAULT '',
  image_req VARCHAR(300) NOT NULL DEFAULT '',
  exec_time VARCHAR(200) NOT NULL DEFAULT '',
  sample_req VARCHAR(200) NOT NULL DEFAULT '',
  summary VARCHAR(1000) NOT NULL DEFAULT '',
  INDEX idx_field_org (org_code, created_at), INDEX idx_field_area (area_id)
);

CREATE TABLE IF NOT EXISTS field_point (
  id VARCHAR(50) PRIMARY KEY, task_id VARCHAR(50) NOT NULL,
  ord INT NOT NULL, label VARCHAR(100) NOT NULL, lat DOUBLE NOT NULL, lng DOUBLE NOT NULL, radius INT NOT NULL,
  must_visit BOOLEAN NOT NULL DEFAULT TRUE, min_photos INT NOT NULL DEFAULT 1,
  note VARCHAR(300) NOT NULL DEFAULT '',
  UNIQUE KEY uk_field_point (task_id, ord)
);

CREATE TABLE IF NOT EXISTS field_visit (
  id VARCHAR(50) PRIMARY KEY, point_id VARCHAR(50) NOT NULL,
  worker_id VARCHAR(50) NOT NULL, lat DOUBLE NOT NULL, lng DOUBLE NOT NULL,
  accuracy_m DOUBLE, source_type VARCHAR(20) NOT NULL, distance_m DOUBLE NOT NULL, result_code VARCHAR(20) NOT NULL,
  note VARCHAR(600) NOT NULL, image_data LONGBLOB NOT NULL, check_note VARCHAR(400), captured_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  crs VARCHAR(16) NOT NULL DEFAULT 'WGS84',
  located_at VARCHAR(30) NOT NULL DEFAULT '',
  raw_lat DOUBLE, raw_lng DOUBLE,
  fix_reason VARCHAR(300) NOT NULL DEFAULT '',
  obs_date DATE, obs_habitat VARCHAR(100) NOT NULL DEFAULT '',
  obs_quantity INT, obs_behavior VARCHAR(200) NOT NULL DEFAULT '',
  obs_species VARCHAR(100) NOT NULL DEFAULT '', obs_pending BOOLEAN NOT NULL DEFAULT FALSE,
  plan_version INT NOT NULL DEFAULT 1,
  UNIQUE KEY uk_field_visit_point (point_id)
);

-- 现场照片（马越乐）：一次采集可传多张；field_visit.image_data 仍保留首张以兼容旧数据
CREATE TABLE IF NOT EXISTS field_visit_photo (
  id VARCHAR(50) PRIMARY KEY, visit_id VARCHAR(50) NOT NULL, ord INT NOT NULL,
  image_data LONGBLOB NOT NULL, mime VARCHAR(40) NOT NULL DEFAULT 'image/jpeg',
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_visit_photo (visit_id)
);

-- 验收记录与成果快照（马越乐）：通过/退回都留痕，通过时保存整任务计划与执行快照
CREATE TABLE IF NOT EXISTS field_acceptance (
  id VARCHAR(50) PRIMARY KEY, task_id VARCHAR(50) NOT NULL, reviewer_id VARCHAR(50) NOT NULL,
  result VARCHAR(20) NOT NULL, note VARCHAR(400) NOT NULL, snapshot_json LONGTEXT,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_acceptance_task (task_id, created_at)
);

CREATE TABLE IF NOT EXISTS field_event (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, task_id VARCHAR(50) NOT NULL,
  actor_id VARCHAR(50) NOT NULL, action_name VARCHAR(40) NOT NULL, body VARCHAR(600) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS operation_log (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, who VARCHAR(50) NOT NULL,
  action_name VARCHAR(70) NOT NULL, request_path VARCHAR(300) NOT NULL, created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- 单位（任务书 7(1)）：至少两个测试单位，管理员维护
CREATE TABLE IF NOT EXISTS unit (
  org_code VARCHAR(50) PRIMARY KEY, name VARCHAR(100) NOT NULL, intro VARCHAR(300),
  manager_id VARCHAR(50),
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, deleted BOOLEAN NOT NULL DEFAULT FALSE
);

-- 调查项目（任务书 7(1)）：单位按项目组织作业任务，一个项目可关联多个作业区
CREATE TABLE IF NOT EXISTS project (
  id VARCHAR(50) PRIMARY KEY, org_code VARCHAR(50) NOT NULL, name VARCHAR(100) NOT NULL,
  manager_id VARCHAR(50) NOT NULL, note VARCHAR(400),
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, deleted BOOLEAN NOT NULL DEFAULT FALSE,
  INDEX idx_project_org (org_code, deleted)
);

-- 走查验收归档：逻辑删除点位访问记录前先归档到这张表（保留历史证据）
CREATE TABLE IF NOT EXISTS visit_archive (
  id VARCHAR(50) PRIMARY KEY, point_id VARCHAR(50) NOT NULL, worker_id VARCHAR(50) NOT NULL,
  lat DOUBLE NOT NULL, lng DOUBLE NOT NULL, accuracy_m DOUBLE, source_type VARCHAR(20) NOT NULL,
  distance_m DOUBLE NOT NULL, result_code VARCHAR(20) NOT NULL, note VARCHAR(600) NOT NULL,
  image_data LONGBLOB NOT NULL, check_note VARCHAR(400), captured_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  crs VARCHAR(16) NOT NULL DEFAULT 'WGS84',
  located_at VARCHAR(30) NOT NULL DEFAULT '',
  raw_lat DOUBLE, raw_lng DOUBLE,
  fix_reason VARCHAR(300) NOT NULL DEFAULT '',
  obs_date DATE, obs_habitat VARCHAR(100) NOT NULL DEFAULT '',
  obs_quantity INT, obs_behavior VARCHAR(200) NOT NULL DEFAULT '',
  obs_species VARCHAR(100) NOT NULL DEFAULT '', obs_pending BOOLEAN NOT NULL DEFAULT FALSE,
  plan_version INT NOT NULL DEFAULT 1,
  archived_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 归档版本的现场照片（马越乐）：重采时把旧版本的全部照片一并归档，证据不丢失
CREATE TABLE IF NOT EXISTS visit_photo_archive (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  visit_id VARCHAR(50) NOT NULL, ord INT NOT NULL,
  image_data LONGBLOB NOT NULL, mime VARCHAR(40) NOT NULL DEFAULT 'image/jpeg',
  archived_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_visit_photo_archive (visit_id)
);

-- 收藏（张悦文）：用户+物种组合主键，天然防重复收藏
CREATE TABLE IF NOT EXISTS favorite (
  user_id VARCHAR(50) NOT NULL, species_id VARCHAR(40) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, PRIMARY KEY (user_id, species_id)
);

-- 作业区（马越乐）：边界 JSON 存矩形/圆/多边形，中心点只用于定位视图
CREATE TABLE IF NOT EXISTS work_area (
  id VARCHAR(50) PRIMARY KEY, name VARCHAR(100) NOT NULL, org_code VARCHAR(50) NOT NULL,
  manager_id VARCHAR(50) NOT NULL, habitat VARCHAR(200),
  center_lat DOUBLE NOT NULL, center_lng DOUBLE NOT NULL, boundary_json VARCHAR(1000) NOT NULL,
  state_code VARCHAR(20) NOT NULL, created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  deleted BOOLEAN NOT NULL DEFAULT FALSE,
  key_species VARCHAR(200) NOT NULL DEFAULT '',
  admin_region VARCHAR(100) NOT NULL DEFAULT '',
  version INT NOT NULL DEFAULT 1,
  INDEX idx_area_org (org_code, deleted)
);

-- 作业区分区（任务书 7(4)）：作业区内按生境或工作安排划分，边界必须完全在父作业区内
CREATE TABLE IF NOT EXISTS work_sub_area (
  id VARCHAR(50) PRIMARY KEY, area_id VARCHAR(50) NOT NULL, name VARCHAR(100) NOT NULL,
  habitat VARCHAR(200), boundary_json VARCHAR(1000) NOT NULL,
  state_code VARCHAR(20) NOT NULL, created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  deleted BOOLEAN NOT NULL DEFAULT FALSE,
  code VARCHAR(30) NOT NULL DEFAULT '',
  manager_id VARCHAR(50),
  version INT NOT NULL DEFAULT 1,
  INDEX idx_sub_area_parent (area_id, deleted)
);

-- 调查项目成员与关联作业区（任务书 7(1)）：将作业人员加入项目、同一项目关联多个作业区
CREATE TABLE IF NOT EXISTS project_member (
  project_id VARCHAR(50) NOT NULL, account_id VARCHAR(50) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (project_id, account_id)
);

CREATE TABLE IF NOT EXISTS project_area (
  project_id VARCHAR(50) NOT NULL, area_id VARCHAR(50) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (project_id, area_id)
);

-- 智能问答（岳家齐）：问答历史，mode 记录匹配方式（KEYWORD/OUT_OF_SCOPE）
CREATE TABLE IF NOT EXISTS chat_message (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id VARCHAR(50) NOT NULL,
  question VARCHAR(500) NOT NULL,
  answer VARCHAR(2000) NOT NULL,
  mode VARCHAR(20) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 知音声音辨识（刘子健）：音频以 LONGBLOB 存库，候选结果存 JSON 字符串
CREATE TABLE IF NOT EXISTS sound_task (
  id VARCHAR(50) PRIMARY KEY, owner_id VARCHAR(50) NOT NULL,
  audio_data LONGBLOB NOT NULL, mime VARCHAR(30) NOT NULL, file_name VARCHAR(200),
  candidates VARCHAR(1000) NOT NULL, model_name VARCHAR(80) NOT NULL, uncertain BOOLEAN NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, deleted BOOLEAN NOT NULL DEFAULT FALSE
);

-- JSP 识图与知音（刘子健）：任务保存处理状态，观察记录继续使用 observation 表
CREATE TABLE IF NOT EXISTS identify_task (
  id VARCHAR(50) PRIMARY KEY, owner_id VARCHAR(50) NOT NULL,
  task_type VARCHAR(20) NOT NULL, file_name VARCHAR(200) NOT NULL, mime VARCHAR(30) NOT NULL,
  media_data LONGBLOB, sample_id VARCHAR(50), note VARCHAR(1200) NOT NULL,
  status_code VARCHAR(20) NOT NULL, error_message VARCHAR(250), attempt_id VARCHAR(50),
  result_json TEXT, sound_task_id VARCHAR(50),
  observation_id VARCHAR(50),
  lat DOUBLE, lng DOUBLE,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  history_hidden BOOLEAN NOT NULL DEFAULT FALSE,
  INDEX idx_identify_owner (owner_id, created_at), INDEX idx_identify_observation (observation_id)
);

-- 专家问答（毛熙正）：OPEN 待分配 → ASSIGNED 待接收 → ACCEPTED 处理中 → WAIT_SUPP 待补充 → REPLIED 已答复 → CLOSED 已关闭
CREATE TABLE IF NOT EXISTS expert_question (
  id VARCHAR(50) PRIMARY KEY, asker_id VARCHAR(50) NOT NULL,
  expert_id VARCHAR(50), title VARCHAR(200) NOT NULL, body VARCHAR(2000) NOT NULL,
  state_code VARCHAR(20) NOT NULL, public_flag BOOLEAN NOT NULL DEFAULT FALSE,
  attachment_data LONGBLOB, attachment_mime VARCHAR(30),
  observation_id VARCHAR(50),
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, deleted BOOLEAN NOT NULL DEFAULT FALSE
);

-- 物种条目修改建议（专家提交，管理员审核后更新公开资料）
CREATE TABLE IF NOT EXISTS species_suggestion (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  species_id VARCHAR(40) NOT NULL, suggester_id VARCHAR(50) NOT NULL,
  field_name VARCHAR(20) NOT NULL, new_text VARCHAR(600) NOT NULL,
  state_code VARCHAR(20) NOT NULL, review_note VARCHAR(400),
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS expert_reply (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  question_id VARCHAR(50) NOT NULL,
  author_id VARCHAR(50) NOT NULL, body VARCHAR(2000) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 社区交流（毛熙正）：DRAFT 草稿 → PENDING 待审核 → PUBLISHED 已发布 → REJECTED 退回 / REMOVED 已下架
CREATE TABLE IF NOT EXISTS post (
  id VARCHAR(50) PRIMARY KEY, author_id VARCHAR(50) NOT NULL,
  category VARCHAR(20) NOT NULL, title VARCHAR(200) NOT NULL, body VARCHAR(4000) NOT NULL,
  image_data LONGBLOB, state_code VARCHAR(20) NOT NULL, review_note VARCHAR(400),
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, deleted BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE IF NOT EXISTS post_comment (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  post_id VARCHAR(50) NOT NULL, author_id VARCHAR(50) NOT NULL,
  body VARCHAR(1000) NOT NULL, created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  hidden BOOLEAN NOT NULL DEFAULT FALSE
);

-- 点赞：帖子+用户组合主键，每个用户对同一帖子只能一条有效点赞
CREATE TABLE IF NOT EXISTS post_like (
  post_id VARCHAR(50) NOT NULL, user_id VARCHAR(50) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, PRIMARY KEY (post_id, user_id)
);

CREATE TABLE IF NOT EXISTS post_report (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  post_id VARCHAR(50) NOT NULL, reporter_id VARCHAR(50) NOT NULL,
  reason VARCHAR(400) NOT NULL, state_code VARCHAR(20) NOT NULL, handle_note VARCHAR(400),
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 知识关系图谱（张悦文）：实体表 + 关系表存三元组
CREATE TABLE IF NOT EXISTS knowledge_entity (
  id VARCHAR(50) PRIMARY KEY, name VARCHAR(100) NOT NULL, type VARCHAR(20) NOT NULL, note VARCHAR(300)
);

CREATE TABLE IF NOT EXISTS knowledge_relation (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  species_id VARCHAR(40) NOT NULL,
  entity_id VARCHAR(50) NOT NULL,
  rel_type VARCHAR(20) NOT NULL, note VARCHAR(300)
);

-- 物种样本（张悦文）：一份媒体一条样本；物种可空表示"待鉴定"
CREATE TABLE IF NOT EXISTS species_sample (
  id VARCHAR(50) PRIMARY KEY, species_id VARCHAR(40),
  media_type VARCHAR(10) NOT NULL, file_data LONGBLOB, mime VARCHAR(30), file_name VARCHAR(200),
  source_type VARCHAR(20) NOT NULL, uploader_id VARCHAR(50),
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, deleted BOOLEAN NOT NULL DEFAULT FALSE,
  INDEX idx_sample_species (species_id, media_type)
);

-- 无人机巡查（马越乐，加分项）：架次记录影像与起止时间
CREATE TABLE IF NOT EXISTS drone_flight (
  id VARCHAR(50) PRIMARY KEY, task_id VARCHAR(50) NOT NULL,
  pilot_id VARCHAR(50) NOT NULL, start_time VARCHAR(30), end_time VARCHAR(30),
  note VARCHAR(400), image_data LONGBLOB, created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  abnormal VARCHAR(300) NOT NULL DEFAULT '',
  plan_version INT NOT NULL DEFAULT 1
);
