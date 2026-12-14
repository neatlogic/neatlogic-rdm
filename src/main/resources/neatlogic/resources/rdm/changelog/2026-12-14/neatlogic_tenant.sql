CREATE TABLE IF NOT EXISTS rdm_project_template_sync_task (
  id bigint NOT NULL,
  template_id bigint NOT NULL,
  template_name varchar(100) NOT NULL,
  template_snapshot longtext NOT NULL COMMENT '确认时模板，禁止直接返回客户端',
  status varchar(16) NOT NULL,
  total_count int NOT NULL,
  success_count int NOT NULL DEFAULT 0,
  failed_count int NOT NULL DEFAULT 0,
  operator_uuid varchar(64) NOT NULL,
  retry_task_id bigint NULL,
  worker_uuid varchar(32) NULL COMMENT '执行租约标识，接管时替换',
  heartbeat timestamp(3) NULL DEFAULT NULL,
  create_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  start_time timestamp(3) NULL DEFAULT NULL,
  end_time timestamp(3) NULL DEFAULT NULL,
  PRIMARY KEY (id),
  KEY idx_template (template_id,id),
  KEY idx_pending (status,heartbeat)
) COMMENT='项目模板同步任务';

CREATE TABLE IF NOT EXISTS rdm_project_template_sync_project (
  task_id bigint NOT NULL,
  project_id bigint NOT NULL,
  project_name varchar(255) NOT NULL,
  selection longtext NOT NULL COMMENT '所选操作、历史插件绑定及预分配的业务标识',
  status varchar(16) NOT NULL,
  current_step varchar(32) NULL,
  error text NULL,
  start_time timestamp(3) NULL DEFAULT NULL,
  end_time timestamp(3) NULL DEFAULT NULL,
  PRIMARY KEY (task_id,project_id),
  KEY idx_step (task_id,status,project_id)
) COMMENT='项目模板同步进度';

CREATE TABLE IF NOT EXISTS rdm_project_template_sync_detail (
  id bigint NOT NULL,
  task_id bigint NOT NULL,
  project_id bigint NOT NULL,
  app_type varchar(100) NULL,
  config_type varchar(32) NOT NULL,
  config_key varchar(512) NOT NULL,
  config_name varchar(512) NULL,
  action varchar(32) NOT NULL,
  before_config longtext NULL,
  after_config longtext NULL,
  status varchar(16) NOT NULL,
  error text NULL,
  create_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_project (task_id,project_id,id)
) COMMENT='项目模板同步变更审计';
