ALTER TABLE `rdm_project_template`
    ADD COLUMN `config` text NULL COMMENT '项目模板扩展配置';

ALTER TABLE `rdm_event_handler`
    ADD COLUMN `template_uuid` varchar(32) NULL COMMENT '来源模板插件节点标识';
ALTER TABLE `rdm_event_handler`
    ADD COLUMN `pending_reason` text NULL COMMENT '待补齐原因，有值时禁止执行整条规则';
