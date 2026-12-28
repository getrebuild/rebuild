-- Database upgrade scripts for rebuild 1.x and 2.x
-- Each upgraded starts with `-- #VERSION`

-- #88 (v4.6)
alter table `aibot_chat`
  add column `PARENT_CHAT` char(20) comment '父会话',
  add index IX2_aibot_chat (`PARENT_CHAT`);

-- #87 (v4.6)
-- ************ Entity [AiflowInstance] DDL ************
create table if not exists `aiflow_instance` (
  `INSTANCE_ID`        char(20) not null,
  `FLOW_ID`            char(20) not null comment '流程定义',
  `MAIN_RECORD_ID`     char(20) not null comment '主业务记录',
  `CURRENT_RECORD_ID`  char(20) comment '当前节点记录',
  `STATE`              smallint(6) not null default '1' comment '状态 (1运行 2等待 3完成 4失败 5终止 6等待齐套)',
  `CURRENT_NODE`       varchar(100) comment '当前节点',
  `WAIT_KIND`          smallint(6) comment '等待类型 (1待条件 2待人工复审 3待确认 4待选路 5待齐套)',
  `CONTEXT`            text(65535) comment '上下文 (定义快照与节点产出)',
  `STATE_CONTENT`      varchar(1000) comment '状态说明',
  `DEPTH`              int(11) not null default '0' comment '分叉深度',
  `PARENT_INSTANCE`    char(20) comment '父流程任务',
  `START_USER`         char(20) comment '启动人',
  `STARTED_ON`         datetime null default null comment '开始时间',
  `FINISHED_ON`        datetime null default null comment '结束时间',
  `MODIFIED_ON`        datetime not null default current_timestamp comment '修改时间',
  `MODIFIED_BY`        char(20) not null comment '修改人',
  `CREATED_BY`         char(20) not null comment '创建人',
  `CREATED_ON`         datetime not null default current_timestamp comment '创建时间',
  primary key  (`INSTANCE_ID`),
  index IX0_aiflow_instance (`FLOW_ID`, `STATE`),
  index IX1_aiflow_instance (`MAIN_RECORD_ID`),
  index IX2_aiflow_instance (`CURRENT_RECORD_ID`, `STATE`),
  index IX3_aiflow_instance (`PARENT_INSTANCE`, `STATE`),
  index IX4_aiflow_instance (`STATE`, `WAIT_KIND`)
)Engine=InnoDB;
-- ************ Entity [AiflowStep] DDL ************
create table if not exists `aiflow_step` (
  `STEP_ID`            char(20) not null,
  `INSTANCE_ID`        char(20) not null comment '流程任务',
  `NODE`               varchar(100) not null comment '节点',
  `NODE_TYPE`          varchar(20) not null comment '节点类型 (START/BIZ/ROUTE/END)',
  `RECORD_ID`          char(20) comment '节点记录',
  `STATE`              smallint(6) not null default '1' comment '状态 (1执行 2成功 3失败 4跳过 5等待条件 6等待确认 7等待选路 8等待齐套)',
  `GATE_SNAPSHOT`      text(65535) comment '条件评估快照',
  `ROUTE_DECISION`     text(65535) comment '路由决策 (next/reason/confidence)',
  `OPERATOR`           char(20) comment '操作人',
  `CONFIRM_USER`       char(20) comment '确认人',
  `CONFIRM_ON`         datetime null default null comment '确认时间',
  `STARTED_ON`         datetime null default null comment '开始时间',
  `FINISHED_ON`        datetime null default null comment '结束时间',
  `EXEC_CONTENT`       text(65535) comment '执行内容 (工具调用/复核/错误)',
  `IDEMPOTENCY_KEY`    varchar(200) comment '幂等键',
  `PREV_STEP`          char(20) comment '上一步',
  `MODIFIED_ON`        datetime not null default current_timestamp comment '修改时间',
  `MODIFIED_BY`        char(20) not null comment '修改人',
  `CREATED_BY`         char(20) not null comment '创建人',
  `CREATED_ON`         datetime not null default current_timestamp comment '创建时间',
  primary key  (`STEP_ID`),
  index IX0_aiflow_step (`INSTANCE_ID`, `NODE`),
  index IX1_aiflow_step (`RECORD_ID`, `STATE`),
  index IX2_aiflow_step (`IDEMPOTENCY_KEY`),
  index IX3_aiflow_step (`CONFIRM_USER`, `CONFIRM_ON`)
)Engine=InnoDB;

-- #86 (v4.6)
alter table `aibot_wiki_page`
  add column `SOURCE_PAGES` varchar(1000) comment '来源文档页码 (JSON)';

-- #85 (v4.6)
create table if not exists `aibot_wiki_page` (
  `WIKI_PAGE_ID`       char(20) not null,
  `KNOWLEDGE_ID`       char(20) not null,
  `TITLE`              varchar(200) comment '页面标题',
  `SUMMARY`            varchar(500) comment '页面摘要',
  `CONTENT`            longtext comment '页面内容 (Markdown)',
  `KEYWORDS`           varchar(1000) comment '关键词 (逗号分隔)',
  `PAGE_TYPE`          varchar(20) comment '页面类型 (INDEX/PAGE)',
  `PAGE_INDEX`         int(11) comment '排序',
  `LINKS`              varchar(1000) comment '相关页面标题 (JSON)',
  primary key  (`WIKI_PAGE_ID`),
  index IX0_aibot_wiki_page (`KNOWLEDGE_ID`, `PAGE_TYPE`, `PAGE_INDEX`),
  index IX1_aibot_wiki_page (`KNOWLEDGE_ID`, `TITLE`)
)Engine=InnoDB;

-- #84 (v4.6)
alter table `aibot_chat`
  add column `SUMMARY` longtext comment '会话摘要';

-- #83 (v4.6)
alter table `aibot_chat`
  add column `SOURCE` varchar(40) comment '会话来源';

-- #82 (v4.6)
update `user` set `FULL_NAME` = 'Rex' where `USER_ID` = '001-0000000000000002';

-- #81 (v4.6)
alter table `aibot_config`
  add column `SHARE_TO` varchar(4001) default 'SELF' comment '共享给谁 (ALL/SELF/$MemberID)';

-- #80 (v4.6)
alter table `aibot_chat`
  add column `AGENT_ID` char(20) comment '使用的智能体';

-- #79 (v4.6)
alter table `feeds_comment`
  add column `REPLY_TO` char(20) comment '回复评论';

-- #78 (v4.5)
-- ************ Entity [AibotKnowledgeChunk] DDL ************
create table if not exists `aibot_knowledge_chunk` (
  `CHUNK_ID`           char(20) not null,
  `KNOWLEDGE_ID`       char(20) not null,
  `CONTENT`            longtext comment '片段内容',
  `CHUNK_INDEX`        int(11) comment '分片序号',
  `KEYWORDS`           varchar(1000) comment '关键词 (逗号分隔)',
  primary key  (`CHUNK_ID`),
  index IX0_aibot_knowledge_chunk (`KNOWLEDGE_ID`, `CHUNK_INDEX`),
  fulltext index FIX1_aibot_knowledge_chunk (`CONTENT`)
)Engine=InnoDB;
-- ************ Entity [AibotConfig] DDL ************
create table if not exists `aibot_config` (
  `CONFIG_ID`          char(20) not null,
  `TYPE`               varchar(100) not null comment '配置类型',
  `NAME`               varchar(200) comment '名称',
  `CONFIG`             longtext comment '配置内容 (JSON)',
  `IS_DISABLED`        char(1) default 'F' comment '是否禁用',
  `MODIFIED_ON`        datetime not null default current_timestamp comment '修改时间',
  `MODIFIED_BY`        char(20) not null comment '修改人',
  `CREATED_BY`         char(20) not null comment '创建人',
  `CREATED_ON`         datetime not null default current_timestamp comment '创建时间',
  primary key  (`CONFIG_ID`)
)Engine=InnoDB;

-- #77 (v4.5)
alter table `commons_config`
  add column `IS_DISABLED` char(1) default 'F' comment '是否禁用';

-- #76 (v4.4.7)
insert into `user` (`USER_ID`, `LOGIN_NAME`, `PASSWORD`, `FULL_NAME`, `DEPT_ID`, `ROLE_ID`, `IS_DISABLED`, `CREATED_ON`, `CREATED_BY`, `MODIFIED_ON`, `MODIFIED_BY`, `QUICK_CODE`)
  values
  ('001-0000000000000002', 'aibot', 'aibot', 'Rex', '002-0000000000000001', '003-0000000000000001', 'T', CURRENT_TIMESTAMP, '001-0000000000000000', CURRENT_TIMESTAMP, '001-0000000000000000', 'AIZS');

-- #75 (v4.4)
alter table `meta_field`
  change column `MAX_LENGTH` `MAX_LENGTH` int(11) default '701';

-- #74 (v4.4)
alter table `filter_config`
  add column `SEQ` int(11) default '0' comment '排序 (小到大)';

-- #73 (v4.4)
alter table `aibot_chat`
  add column `TOKEN` bigint(20) comment '词元用量';

-- #72 (v4.4)
-- ************ Entity [RobotApprovalHub] DDL ************
create table if not exists `robot_approval_hub` (
  `HUB_ID`             char(20) not null,
  `HUB_BATCH`          varchar(100) comment '提交批次',
  `RECORD_ID`          char(20) not null comment '审批记录',
  `APPROVAL_STEP_ID`   char(20) not null comment '审批步骤',
  `USER_SUBMIT`        char(20) comment '提交用户',
  `USER_APPROVE`       char(20) comment '审批用户',
  `USER_CC`            char(20) comment '抄送用户',
  `STATE`              smallint(6) default '1' comment '审批结果',
  `APPROVED_ON`        datetime null default null comment '审批时间',
  `CREATED_BY`         char(20) not null comment '创建人',
  `CREATED_ON`         datetime not null default current_timestamp comment '创建时间',
  primary key  (`HUB_ID`),
  index IX0_robot_approval_hub (`STATE`, `USER_SUBMIT`, `USER_APPROVE`, `USER_CC`),
  index IX1_robot_approval_hub (`APPROVAL_STEP_ID`),
  index IX2_robot_approval_hub (`HUB_BATCH`)
)Engine=InnoDB;

-- #71 (v4.3)
-- ************ Entity [CommonsConfig] DDL ************
create table if not exists `commons_config` (
  `CONFIG_ID`          char(20) not null,
  `BELONG_ENTITY`      varchar(100) not null comment '所属实体',
  `TYPE`               varchar(100) not null comment '类型',
  `NAME`               varchar(100) comment '名称',
  `CONFIG`             text(65535) comment '规则',
  `MODIFIED_BY`        char(20) not null comment '修改人',
  `CREATED_BY`         char(20) not null comment '创建人',
  `CREATED_ON`         datetime not null default current_timestamp comment '创建时间',
  `MODIFIED_ON`        datetime not null default current_timestamp comment '修改时间',
  primary key  (`CONFIG_ID`)
)Engine=InnoDB;

-- #70 (v4.3)
alter table `revision_history`
  add column `FROM_SOURCE` char(20) comment '触发源 ID';

-- #69 (v4.3)
alter table `smsend_log`
  add column `FROM_SOURCE` char(20) comment '触发源 ID';

-- #68 (v4.3)
-- Entity DataSyncerConfig 已于 v4.6 移除（保留版本号占位）

-- #67 (v4.2)
alter table `user`
  add column `JOB_NUMBER` varchar(100) comment '工号';

-- #66 (v4.2)
alter table `robot_approval_step`
  add column `REMARK_ATTACHMENTS` varchar(701) comment '批注附件';

-- #65 (v4.1)
alter table `robot_sop_step`
  change column `OPERATOR` `OPERATOR` char(20) comment '操作人',
  change column `ACHIEVED_TIME` `ACHIEVED_TIME` datetime null default null comment '达成时间';

-- #64 (v4.1)
alter table `smsend_log`
  change column `TO` `TO` varchar(701) not null comment '接收人';

-- #63 (v4.1)
alter table `extform_config`
  add column `ACCESS_KEY` varchar(100) comment '访问密码';

-- #62 (v4.1)
-- ************ Entity [AibotChat] DDL ************
create table if not exists `aibot_chat` (
  `CHAT_ID`            char(20) not null,
  `SUBJECT`            varchar(100) comment '主题',
  `CONTENTS`           longtext comment '会话内容',
  `MODIFIED_ON`        datetime not null default current_timestamp comment '修改时间',
  `MODIFIED_BY`        char(20) not null comment '修改人',
  `CREATED_BY`         char(20) not null comment '创建人',
  `CREATED_ON`         datetime not null default current_timestamp comment '创建时间',
  primary key  (`CHAT_ID`),
  index IX0_aibot_chat (`CREATED_BY`, `MODIFIED_ON`, `CREATED_ON`)
)Engine=InnoDB;
-- ************ Entity [AibotChatAttach] DDL ************
create table if not exists `aibot_chat_attach` (
  `ATTACH_ID`          char(20) not null,
  `CHAT_ID`            char(20) not null,
  `CONTENT`            varchar(701) comment '附件内容',
  `VECTOR_DATA`        longtext comment '向量数据',
  `CREATED_BY`         char(20) not null comment '创建人',
  `CREATED_ON`         datetime not null default current_timestamp comment '创建时间',
  primary key  (`ATTACH_ID`),
  index IX0_aibot_chat_attach (`CHAT_ID`, `CREATED_ON`, `CREATED_BY`)
)Engine=InnoDB;

-- #61 (v4.0)
alter table `meta_entity`
  change column `EXT_CONFIG` `EXT_CONFIG` varchar(4001) comment '扩展配置 (JSON Map)';
alter table `meta_field`
  change column `EXT_CONFIG` `EXT_CONFIG` varchar(4001) comment '扩展配置 (JSON Map)';
alter table `system_config`
  change column `VALUE` `VALUE` varchar(4001) not null;
alter table `auto_fillin_config`
  change column `EXT_CONFIG` `EXT_CONFIG` varchar(4001) comment '扩展配置 (JSON Map)';

-- #60 (v3.9)
alter table `user`
  add column `SEQ` int(11) default '0' comment '排序 (小到大)';
alter table `department`
  add column `SEQ` int(11) default '0' comment '排序 (小到大)';

-- #59 (v3.9)
alter table `extform_config`
  add column `NO_RATE_LIMITER` char(1) default 'F' comment '关闭限流';

-- #58 (v3.8)
alter table `classification_data`
  add column `COLOR` varchar(10);

-- #57 (v3.7)
-- ************ Entity [RobotSopConfig] DDL ************
create table if not exists `robot_sop_config` (
  `CONFIG_ID`          char(20) not null,
  `BELONG_ENTITY`      varchar(100) not null comment '应用实体',
  `NAME`               varchar(100) not null comment '进度名称',
  `SOP_DEFINITION`     text(65535) comment '进度定义',
  `IS_DISABLED`        char(1) default 'F' comment '是否禁用',
  `MODIFIED_BY`        char(20) not null comment '修改人',
  `MODIFIED_ON`        datetime not null default current_timestamp comment '修改时间',
  `CREATED_BY`         char(20) not null comment '创建人',
  `CREATED_ON`         datetime not null default current_timestamp comment '创建时间',
  primary key  (`CONFIG_ID`)
)Engine=InnoDB;
-- ************ Entity [RobotSopStep] DDL ************
create table if not exists `robot_sop_step` (
  `STEP_ID`            char(20) not null,
  `RECORD_ID`          char(20) not null comment '业务记录',
  `SOP_ID`             char(20) not null comment '业务进度',
  `NODE`               varchar(100) not null comment '进度节点',
  `OPERATOR`           char(20) not null comment '操作人',
  `ACHIEVED_TIME`      datetime not null default current_timestamp comment '达成时间',
  `ACHIEVED_CONTENT`   text(65535) comment '达成内容',
  `PREV_STEP`          char(20),
  `MODIFIED_ON`        datetime not null default current_timestamp comment '修改时间',
  `MODIFIED_BY`        char(20) not null comment '修改人',
  `CREATED_BY`         char(20) not null comment '创建人',
  `CREATED_ON`         datetime not null default current_timestamp comment '创建时间',
  primary key  (`STEP_ID`),
  index IX0_robot_sop_step (`RECORD_ID`, `SOP_ID`, `NODE`, `PREV_STEP`)
)Engine=InnoDB;

-- #56 (v3.7)
alter table `attachment`
  add column `FILE_NAME` varchar(100) comment '文件名称';

-- #55 (v3.6)
create table if not exists `feeds_status` (
  `STATUS_ID`          char(20) not null,
  `FEEDS_ID`           char(20) not null comment '哪个动态',
  `CONTENT`            text(65535) comment '扩展内容',
  `CREATED_BY`         char(20) not null comment '创建人',
  `CREATED_ON`         datetime not null default current_timestamp comment '创建时间',
  primary key  (`STATUS_ID`),
  index IX0_feeds_status (`FEEDS_ID`, `CREATED_BY`, `CREATED_ON`)
)Engine=InnoDB;

-- #54 (v3.5)
alter table `feeds`
  add column `AUTO_LOCATION` varchar(100) comment '发布位置';

-- #53 (v3.5)
alter table `revision_history`
  add column `AUTO_ID` bigint(20) not null auto_increment comment '保证顺序',
  add unique index AIX90_revision_history (`AUTO_ID`);

-- #52 (v3.4)
-- ************ Entity [ShortUrl] DDL ************
create table if not exists `short_url` (
  `SHORT_ID`           char(20) not null,
  `SHORT_KEY`          varchar(40) not null comment '短链ID',
  `LONG_URL`           varchar(701) not null comment '对应长链/文件',
  `EXPIRE_TIME`        datetime null default null comment '到期时间',
  `CHECK_PASSWD`       datetime null default null comment '密码',
  `CREATED_BY`         char(20) not null comment '创建人',
  `CREATED_ON`         datetime not null default current_timestamp comment '创建时间',
  primary key  (`SHORT_ID`),
  index IX0_short_url (`CREATED_BY`, `CREATED_ON`, `EXPIRE_TIME`),
  index IX1_short_url (`SHORT_KEY`)
)Engine=InnoDB;

-- #51 (v3.3)
alter table `attachment_folder`
  change column `SCOPE` `SCOPE` varchar(701) default 'ALL' comment '哪些人可见 (可选值: ALL/SELF/$MemberID)';

-- #50 (v3.3)
alter table `data_report_config`
  add column `EXTRA_DEFINITION` text(65535) comment '扩展配置(JSON Map)';

-- #49 (v3.2)
alter table `robot_approval_step`
  add column `CC_ACCOUNTS` varchar(701) comment '抄送外部人员',
  add column `ATTR_MORE` varchar(701) comment '扩展属性 (JSON Map)';

-- #48 (v3.2)
-- ************ Entity [TagItem] DDL ************
create table if not exists `tag_item` (
  `ITEM_ID`            char(20) not null,
  `BELONG_ENTITY`      varchar(100) not null comment '哪个实体',
  `BELONG_FIELD`       varchar(100) not null comment '哪个字段',
  `RECORD_ID`          char(20) not null comment '记录 ID',
  `TAG_NAME`           varchar(100) not null comment '标签名称',
  `SEQ`                bigint(20) not null auto_increment comment '前后顺序',
  primary key  (`ITEM_ID`),
  unique index AIX0_tag_item (`SEQ`),
  index IX1_tag_item (`BELONG_ENTITY`),
  unique index UIX2_tag_item (`BELONG_FIELD`, `RECORD_ID`, `TAG_NAME`)
)Engine=InnoDB;

-- #47 (v3.1)
alter table `robot_approval_step`
  add column `CC_USERS` varchar(701) comment '抄送人';

-- #46 (v2.10)
alter table `robot_approval_step`
  add column`IS_BACKED` char(1) default 'F' comment '是否退回',
  add column `NODE_BATCH` varchar(100) comment '审批节点批次';

-- #45 (v2.10)
alter table `pick_list`
  add column `COLOR` varchar(10);

-- #44 (v2.9)
-- ************ Entity [CommonsLock] DDL ************
create table if not exists `commons_lock` (
  `LOCK_ID`            char(20) not null,
  `SOURCE`             char(20) not null,
  `LOCK_USER`          char(20) not null,
  `LOCK_TIME`          datetime not null default current_timestamp,
  primary key  (`LOCK_ID`),
  index IX0_commons_lock (`LOCK_USER`, `LOCK_TIME`),
  unique index UIX1_commons_lock (`SOURCE`)
)Engine=InnoDB;

-- #43 (v2.9)
-- ************ Entity [CommonsLog] DDL ************
create table if not exists `commons_log` (
  `LOG_ID`             char(20) not null,
  `TYPE`               varchar(20) not null,
  `USER`               char(20) not null,
  `SOURCE`             char(20) not null,
  `LOG_CONTENT`        text(65535),
  `LOG_TIME`           datetime not null default current_timestamp,
  `STATUS`             smallint(6) default '1',
  primary key  (`LOG_ID`),
  index IX0_commons_log (`TYPE`, `LOG_TIME`, `SOURCE`)
)Engine=InnoDB;

-- #42 (v2.9)
alter table `user`
  add column `EXTERNAL_ID` varchar(100),
  add unique index UIX2_department (`EXTERNAL_ID`);
alter table `department`
  add column `EXTERNAL_ID` varchar(100),
  add unique index UIX0_department (`EXTERNAL_ID`);

-- #41 (v2.7)
-- ************ Entity [NreferenceItem] DDL ************
create table if not exists `nreference_item` (
  `ITEM_ID`            char(20) not null,
  `BELONG_ENTITY`      varchar(100) not null comment '哪个实体',
  `BELONG_FIELD`       varchar(100) not null comment '哪个字段',
  `RECORD_ID`          char(20) not null comment '记录 ID',
  `REFERENCE_ID`       char(20) not null comment '引用 ID',
  `SEQ`                bigint(20) not null auto_increment comment '前后顺序',
  primary key  (`ITEM_ID`),
  unique index AIX0_nreference_item (`SEQ`),
  index IX1_nreference_item (`BELONG_ENTITY`),
  unique index UIX2_nreference_item (`BELONG_FIELD`, `RECORD_ID`, `REFERENCE_ID`)
)Engine=InnoDB;

-- #40 (v2.7)
alter table `role_privileges`
  change column `DEFINITION` `DEFINITION` VARCHAR(4001) NULL DEFAULT NULL COMMENT '权限定义';

-- #39 (v2.6)
alter table `project_config`
  add column `STATUS` smallint(6) default '1' comment '状态 (1=正常 2=归档)';

-- #38 (v2.6)
alter table `data_report_config`
  add column `TEMPLATE_TYPE` smallint(6) default '1' comment '模板类型 (1=记录, 2=列表)';

-- #37 (v2.5)
-- ************ Entity [ExternalUser] DDL ************
create table if not exists `external_user` (
  `USER_ID`            char(20) not null,
  `APP_USER`           varchar(100) not null,
  `APP_ID`             varchar(100) not null,
  `BIND_USER`          char(20) not null,
  primary key  (`USER_ID`),
  unique index UIX0_external_user (`APP_USER`, `APP_ID`)
)Engine=InnoDB;

-- #36 (v2.4)
-- ************ Entity [FrontjsCode] DDL ************
create table if not exists `frontjs_code` (
  `CODE_ID`            char(20) not null,
  `NAME`               varchar(100) not null comment '名称',
  `APPLY_PATH`         varchar(200) comment '匹配路径',
  `CODE`               text(65535) comment '代码',
  `ES5_CODE`           text(65535) comment 'ES5 代码',
  `MODIFIED_ON`        datetime not null default current_timestamp comment '修改时间',
  `MODIFIED_BY`        char(20) not null comment '修改人',
  `CREATED_BY`         char(20) not null comment '创建人',
  `CREATED_ON`         datetime not null default current_timestamp comment '创建时间',
  primary key  (`CODE_ID`)
)Engine=InnoDB;

-- #35 (v2.3)
alter table `project_task`
  add column `RELATED_RECORD` char(20) comment '相关业务记录',
  add index IX92_project_task (`RELATED_RECORD`, `PROJECT_ID`);

-- #34 (v2.2)
alter table `revision_history`
  add column `IP_ADDR` varchar(100) comment 'IP地址';

-- #33 (v2.2)
-- ************ Entity [ExtformConfig] DDL ************
create table if not exists `extform_config` (
  `CONFIG_ID`          char(20) not null,
  `BELONG_ENTITY`      varchar(100) not null comment '所属实体',
  `NAME`               varchar(100) not null comment '名称',
  `PORTAL_CONFIG`      text(65535) comment '表单配置 (JSON Map)',
  `START_TIME`         datetime null default null comment '开始时间',
  `END_TIME`           datetime null default null comment '结束时间',
  `BIND_USER`          char(20) comment '数据绑定用户',
  `HOOK_URL`           varchar(701) comment '回调地址',
  `HOOK_SECRET`        varchar(701) comment '回调安全码',
  `CREATED_BY`         char(20) not null comment '创建人',
  `CREATED_ON`         datetime not null default current_timestamp comment '创建时间',
  `MODIFIED_ON`        datetime not null default current_timestamp comment '修改时间',
  `MODIFIED_BY`        char(20) not null comment '修改人',
  primary key  (`CONFIG_ID`)
)Engine=InnoDB;

-- #32 (v2.1) TaskTag
alter table `project_task_tag`
  add column `CREATED_BY` char(20) not null comment '创建人',
  add column `CREATED_ON` datetime not null default current_timestamp comment '创建时间';
alter table `project_task_tag_relation`
  add column `CREATED_BY` char(20) not null comment '创建人',
  add column `CREATED_ON` datetime not null default current_timestamp comment '创建时间';

-- #31 (v2.1)
-- ************ Entity [TransformConfig] DDL ************
create table if not exists `transform_config` (
  `CONFIG_ID`          char(20) not null,
  `BELONG_ENTITY`      varchar(100) not null comment '源实体',
  `TARGET_ENTITY`      varchar(100) not null comment '目标实体',
  `NAME`               varchar(100) comment '名称',
  `CONFIG`             text(65535) comment '映射配置',
  `IS_DISABLED`        char(1) default 'F' comment '是否禁用',
  `MODIFIED_ON`        datetime not null default current_timestamp comment '修改时间',
  `MODIFIED_BY`        char(20) not null comment '修改人',
  `CREATED_BY`         char(20) not null comment '创建人',
  `CREATED_ON`         datetime not null default current_timestamp comment '创建时间',
  primary key  (`CONFIG_ID`)
)Engine=InnoDB;

-- #30 Language (v2.0)
-- ************ Entity [Language] DDL ************
create table if not exists `language` (
  `LANG_ID`            char(20) not null,
  `LOCALE`             varchar(10) not null comment 'Locale',
  `NAME`               varchar(100) not null comment '语言名',
  `VALUE`              varchar(701) not null comment '语言值',
  primary key  (`LANG_ID`),
  index IX0_language (`LOCALE`, `NAME`)
)Engine=InnoDB;

-- #29 (v2.0)
-- Add commons fields
alter table `project_config`
  add column `CREATED_BY` char(20) not null comment '创建人' default '001-0000000000000000',
  add column `CREATED_ON` datetime not null default current_timestamp comment '创建时间',
  add column `MODIFIED_BY` char(20) not null comment '修改人' default '001-0000000000000000',
  add column `MODIFIED_ON` datetime not null default current_timestamp comment '修改时间';
-- Meta config
alter table `meta_field`
  add column `QUERYABLE` char(1) default 'T';
alter table `meta_entity`
  add column `EXT_CONFIG` varchar(701) comment '更多扩展配置 (JSON Map)';

-- #28
alter table `project_config`
  add column `PRINCIPAL` char(20) comment '负责人';

-- #27 Project/Kanban (v1.11)
-- ************ Entity [ProjectConfig] DDL ************
create table if not exists `project_config` (
  `CONFIG_ID`          char(20) not null,
  `PROJECT_NAME`       varchar(100) not null comment '项目名称',
  `PROJECT_CODE`       varchar(10) not null comment '项目代号',
  `ICON_NAME`          varchar(30) comment '图标ICON',
  `COMMENTS`           varchar(701) comment '备注',
  `MEMBERS`            varchar(701) comment '项目成员($MemberID)',
  `SCOPE`              smallint(6) default '1' comment '可见范围(1=公开 2=成员)',
  `EXTRA_DEFINITION`   text(65535) comment '扩展配置(JSON Map)',
  primary key  (`CONFIG_ID`),
  unique index UIX0_project_config (`PROJECT_CODE`)
)Engine=InnoDB;
-- ************ Entity [ProjectPlanConfig] DDL ************
create table if not exists `project_plan_config` (
  `CONFIG_ID`          char(20) not null,
  `PROJECT_ID`         char(20) not null comment '所属项目',
  `PLAN_NAME`          varchar(100) not null comment '面板名称',
  `COMMENTS`           varchar(701) comment '备注',
  `SEQ`                int(11) default '0' comment '排序(小到大)',
  `FLOW_STATUS`        smallint(6) default '1' comment '工作流状态',
  `FLOW_NEXTS`         varchar(701) comment '可转换到哪个面板',
  primary key  (`CONFIG_ID`),
  index IX0_project_plan_config (`PROJECT_ID`, `SEQ`)
)Engine=InnoDB;
-- ************ Entity [ProjectTask] DDL ************
create table if not exists `project_task` (
  `TASK_ID`            char(20) not null,
  `PROJECT_ID`         char(20) not null comment '所属项目',
  `PROJECT_PLAN_ID`    char(20) not null comment '所属面板',
  `TASK_NUMBER`        bigint(20) not null comment '任务编号',
  `TASK_NAME`          varchar(701) not null comment '任务名称',
  `EXECUTOR`           char(20) comment '执行人',
  `PARTNERS`           varchar(701) default 'ALL' comment '参与者(可选值: $UserID)',
  `PRIORITY`           smallint(6) default '1' comment '优先级(0=较低 1=普通 2=紧急 3=非常紧急)',
  `STATUS`             smallint(6) default '0' comment '状态(0=未完成/未开始)',
  `DEADLINE`           datetime null default null comment '截至时间',
  `START_TIME`         datetime null default null comment '开始时间',
  `END_TIME`           datetime null default null comment '完成时间',
  `DESCRIPTION`        text(65535) comment '详情',
  `ATTACHMENTS`        varchar(701) comment '附件',
  `PARENT_TASK_ID`     char(20) comment '父级任务',
  `SEQ`                int(11) default '0' comment '排序(小到大)',
  `MODIFIED_ON`        datetime not null default current_timestamp comment '修改时间',
  `MODIFIED_BY`        char(20) not null comment '修改人',
  `CREATED_BY`         char(20) not null comment '创建人',
  `CREATED_ON`         datetime not null default current_timestamp comment '创建时间',
  primary key  (`TASK_ID`),
  index IX0_project_task (`PROJECT_ID`, `PROJECT_PLAN_ID`, `SEQ`),
  index IX1_project_task (`PROJECT_ID`, `TASK_NUMBER`, `TASK_NAME`, `STATUS`)
)Engine=InnoDB;
-- ************ Entity [ProjectTaskRelation] DDL ************
create table if not exists `project_task_relation` (
  `RELATION_ID`        char(20) not null,
  `TASK_ID`            char(20) not null,
  `RELATION_TASK_ID`   char(20) not null,
  `RELATION_TYPE`      smallint(6) default '0' comment '关系类型(0=相关 1=前置 2=后置)',
  primary key  (`RELATION_ID`),
  index IX0_project_task_relation (`TASK_ID`, `RELATION_TASK_ID`)
)Engine=InnoDB;
-- ************ Entity [ProjectTaskComment] DDL ************
create table if not exists `project_task_comment` (
  `COMMENT_ID`         char(20) not null,
  `TASK_ID`            char(20) not null comment '哪个任务',
  `CONTENT`            text(65535) not null comment '内容',
  `ATTACHMENTS`        varchar(701) comment '附件',
  `MODIFIED_ON`        datetime not null default current_timestamp comment '修改时间',
  `MODIFIED_BY`        char(20) not null comment '修改人',
  `CREATED_BY`         char(20) not null comment '创建人',
  `CREATED_ON`         datetime not null default current_timestamp comment '创建时间',
  primary key  (`COMMENT_ID`),
  index IX0_project_task_comment (`TASK_ID`)
)Engine=InnoDB;
-- ************ Entity [ProjectTaskTag] DDL ************
create table if not exists `project_task_tag` (
  `TAG_ID`             char(20) not null,
  `PROJECT_ID`         char(20) not null comment '所属项目',
  `TAG_NAME`           varchar(100) not null comment '标签名',
  `COLOR`              varchar(20) comment '颜色',
  primary key  (`TAG_ID`),
  index IX0_project_task_tag (`PROJECT_ID`)
)Engine=InnoDB;
-- ************ Entity [ProjectTaskTagRelation] DDL ************
create table if not exists `project_task_tag_relation` (
  `RELATION_ID`        char(20) not null,
  `TASK_ID`            char(20) not null,
  `TAG_ID`             char(20) not null,
  primary key  (`RELATION_ID`),
  index IX0_project_task_tag_relation (`TASK_ID`, `TAG_ID`)
)Engine=InnoDB;

-- #26 (v1.11)
alter table `smsend_log`
  add column `TYPE` smallint(6) default '0' comment '1=短信; 2=邮件';

-- #25
alter table `robot_trigger_config`
  add column `WHEN_TIMER` varchar(100) comment '定期执行';

-- #24 SmsendLog
-- ************ Entity [SmsendLog] DDL ************
create table if not exists `smsend_log` (
  `SEND_ID`            char(20) not null,
  `TO`                 varchar(100) not null comment '收件人',
  `CONTENT`            text(65535) not null comment '发送内容',
  `SEND_TIME`          datetime not null default current_timestamp comment '发送时间',
  `SEND_RESULT`        varchar(701) comment '发送结果(OK:xxx|ERR:xxx)',
  primary key  (`SEND_ID`),
  index IX0_smsend_log (`SEND_TIME`, `SEND_RESULT`)
)Engine=InnoDB;

-- #23 workphone for User
alter table `user`
  add column `WORKPHONE` varchar(100) comment '电话',
  add index IX91_user (`QUICK_CODE`, `FULL_NAME`, `EMAIL`);

-- #22 scheduleTime for Feeds
alter table `feeds`
  add column `SCHEDULE_TIME` datetime null default null comment '日程时间',
  add index IX91_feeds (`TYPE`, `SCHEDULE_TIME`, `CREATED_BY`);

-- #21 QuickCode for ClassificationData
alter table `classification_data`
  add column `QUICK_CODE` varchar(70) default '';

-- #20 Attachment delete mark
alter table `attachment`
  add column `IS_DELETED` char(1) default 'F' comment '标记删除';

-- #19 Announcement in Feeds
alter table `feeds`
  add column `CONTENT_MORE` text(65535) comment '不同类型的扩展内容, JSON格式KV';

-- #18 Folder scope
alter table `attachment_folder`
  add column `SCOPE` varchar(20) default 'ALL' comment '哪些人可见, 可选值: ALL/SELF/$TeamID',
  add index `IX1_attachment_folder` (`SCOPE`, `CREATED_BY`);

-- #17 Team
-- ************ Entity [Team] DDL ************
create table if not exists `team` (
  `TEAM_ID`            char(20) not null,
  `NAME`               varchar(100) not null comment '团队名称',
  `PRINCIPAL_ID`       char(20) comment '负责人',
  `IS_DISABLED`        char(1) default 'F' comment '是否停用',
  `QUICK_CODE`         varchar(70),
  `MODIFIED_ON`        datetime not null default current_timestamp comment '修改时间',
  `CREATED_BY`         char(20) not null comment '创建人',
  `CREATED_ON`         datetime not null default current_timestamp comment '创建时间',
  `MODIFIED_BY`        char(20) not null comment '修改人',
  primary key  (`TEAM_ID`)
)Engine=InnoDB;
-- ************ Entity [TeamMember] DDL ************
create table if not exists `team_member` (
  `MEMBER_ID`          char(20) not null,
  `TEAM_ID`            char(20) not null,
  `USER_ID`            char(20) not null,
  primary key  (`MEMBER_ID`),
  unique index UIX0_team_member (`TEAM_ID`, `USER_ID`)
)Engine=InnoDB;
insert into `team` (`TEAM_ID`, `NAME`, `CREATED_ON`, `CREATED_BY`, `MODIFIED_ON`, `MODIFIED_BY`, `QUICK_CODE`)
  values
  ('006-9000000000000001', 'RB示例团队', CURRENT_TIMESTAMP, '001-0000000000000000', CURRENT_TIMESTAMP, '001-0000000000000000', 'RBSLTD');
insert into `layout_config` (`CONFIG_ID`, `BELONG_ENTITY`, `CONFIG`, `APPLY_TYPE`, `SHARE_TO`, `CREATED_ON`, `CREATED_BY`, `MODIFIED_ON`, `MODIFIED_BY`)
  values
  ('013-0000000000000004', 'Team', '[{"field":"name","isFull":false},{"field":"isDisabled","isFull":false}]', 'FORM', 'ALL', CURRENT_TIMESTAMP, '001-0000000000000001', CURRENT_TIMESTAMP, '001-0000000000000001');

-- Principal
alter table `department`
  add column `PRINCIPAL_ID` char(20) comment '负责人';

-- #16 Feeds
-- ************ Entity [Feeds] DDL ************
create table if not exists `feeds` (
  `FEEDS_ID`           char(20) not null,
  `TYPE`               smallint(6) not null default '1' comment '类型',
  `CONTENT`            text(65535) not null comment '内容',
  `IMAGES`             varchar(701) comment '图片',
  `ATTACHMENTS`        varchar(701) comment '附件',
  `RELATED_RECORD`     char(20) comment '相关业务记录',
  `SCOPE`              varchar(20) default 'ALL' comment '哪些人可见, 可选值: ALL/SELF/$TeamID',
  `MODIFIED_ON`        datetime not null default current_timestamp comment '修改时间',
  `CREATED_BY`         char(20) not null comment '创建人',
  `MODIFIED_BY`        char(20) not null comment '修改人',
  `CREATED_ON`         datetime not null default current_timestamp comment '创建时间',
  primary key  (`FEEDS_ID`),
  index IX0_feeds (`CREATED_ON`, `SCOPE`, `TYPE`, `CREATED_BY`),
  index IX1_feeds (`RELATED_RECORD`),
  fulltext index FIX2_feeds (`CONTENT`)
)Engine=InnoDB;
-- ************ Entity [FeedsComment] DDL ************
create table if not exists `feeds_comment` (
  `COMMENT_ID`         char(20) not null,
  `FEEDS_ID`           char(20) not null comment '哪个动态',
  `CONTENT`            text(65535) not null comment '内容',
  `IMAGES`             varchar(701) comment '图片',
  `ATTACHMENTS`        varchar(701) comment '附件',
  `MODIFIED_BY`        char(20) not null comment '修改人',
  `CREATED_ON`         datetime not null default current_timestamp comment '创建时间',
  `MODIFIED_ON`        datetime not null default current_timestamp comment '修改时间',
  `CREATED_BY`         char(20) not null comment '创建人',
  primary key  (`COMMENT_ID`),
  index IX0_feeds_comment (`FEEDS_ID`)
)Engine=InnoDB;
-- ************ Entity [FeedsLike] DDL ************
create table if not exists `feeds_like` (
  `LIKE_ID`            char(20) not null,
  `SOURCE`             char(20) not null comment '哪个动态/评论',
  `CREATED_BY`         char(20) not null comment '创建人',
  `CREATED_ON`         datetime not null default current_timestamp comment '创建时间',
  primary key  (`LIKE_ID`),
  index IX0_feeds_like (`SOURCE`, `CREATED_BY`)
)Engine=InnoDB;
-- ************ Entity [FeedsMention] DDL ************
create table if not exists `feeds_mention` (
  `MENTION_ID`         char(20) not null,
  `FEEDS_ID`           char(20) not null comment '哪个动态',
  `COMMENT_ID`         char(20) comment '哪个评论',
  `USER`               char(20) not null comment '哪个用户',
  primary key  (`MENTION_ID`),
  index IX0_feeds_mention (`USER`, `FEEDS_ID`, `COMMENT_ID`)
)Engine=InnoDB;

-- #15 Widget in page (v1.6)
-- UNDO

-- #14 Name for LayoutConfig (v1.6)
alter table `layout_config`
  add column `CONFIG_NAME` varchar(100);

-- #13 MultiSelect supports by PickList (v1.6)
alter table `pick_list`
  add column `MASK_VALUE` bigint(20) default '0' comment 'MultiSelect专用',
  add index  `IX1_pick_list` (`BELONG_ENTITY`, `BELONG_FIELD`);

-- #12 Field can be repeated (v1.5)
alter table `meta_field`
  add column `REPEATABLE` char(1) default 'T';

-- #11 Audit (v1.5)
-- ************ Entity [RecycleBin] DDL ************
create table if not exists `recycle_bin` (
  `RECYCLE_ID`         char(20) not null,
  `BELONG_ENTITY`      varchar(100) not null comment '所属实体',
  `RECORD_ID`          char(20) not null comment 'ID字段值',
  `RECORD_NAME`        varchar(701) not null comment '名称字段值',
  `RECORD_CONTENT`     longtext not null comment '数据',
  `DELETED_BY`         char(20) not null comment '删除人',
  `DELETED_ON`         datetime not null default current_timestamp comment '删除时间',
  `CHANNEL_WITH`       char(20) comment '删除渠道(空为直接删除，否则为关联删除)',
  primary key  (`RECYCLE_ID`),
  index IX0_recycle_bin (`BELONG_ENTITY`, `RECORD_NAME`, `DELETED_BY`, `DELETED_ON`),
  index IX1_recycle_bin (`RECORD_ID`, `CHANNEL_WITH`)
)Engine=InnoDB;
-- ************ Entity [RevisionHistory] DDL ************
create table if not exists `revision_history` (
  `REVISION_ID`        char(20) not null,
  `BELONG_ENTITY`      varchar(100) not null comment '所属实体',
  `RECORD_ID`          char(20) not null comment '记录ID',
  `REVISION_TYPE`      smallint(6) default '1' comment '变更类型',
  `REVISION_CONTENT`   longtext not null comment '变更数据',
  `REVISION_BY`        char(20) not null comment '操作人',
  `REVISION_ON`        datetime not null default current_timestamp comment '操作时间',
  `CHANNEL_WITH`       char(20) comment '变更渠道(空为直接，否则为关联)',
  primary key  (`REVISION_ID`),
  index IX0_revision_history (`BELONG_ENTITY`, `REVISION_TYPE`, `REVISION_BY`, `REVISION_ON`),
  index IX1_revision_history (`RECORD_ID`, `CHANNEL_WITH`)
)Engine=InnoDB;

-- #10 Reports (v1.5)
-- ************ Entity [DataReportConfig] DDL ************
create table if not exists `data_report_config` (
  `CONFIG_ID`          char(20) not null,
  `BELONG_ENTITY`      varchar(100) not null comment '应用实体',
  `NAME`               varchar(100) not null comment '报表名称',
  `TEMPLATE_FILE`      varchar(200) comment '模板文件',
  `TEMPLATE_CONTENT`   text(65535) comment '模板内容',
  `IS_DISABLED`        char(1) default 'F' comment '是否停用',
  `CREATED_ON`         datetime not null default current_timestamp comment '创建时间',
  `MODIFIED_BY`        char(20) not null comment '修改人',
  `MODIFIED_ON`        datetime not null default current_timestamp comment '修改时间',
  `CREATED_BY`         char(20) not null comment '创建人',
  primary key  (`CONFIG_ID`)
)Engine=InnoDB;

-- #9 Add name and isDisabled to RobotTriggerConfig (v1.4)
alter table `robot_trigger_config`
  add column `NAME` varchar(100) comment '触发器名称',
  add column `IS_DISABLED` char(1) default 'F' comment '是否停用';

-- #8 API (v1.4)
-- ************ Entity [RebuildApi] DDL ************
create table if not exists `rebuild_api` (
  `UNIQUE_ID`          char(20) not null,
  `APP_ID`             varchar(20) not null comment 'APPID',
  `APP_SECRET`         varchar(60) not null comment 'APPSECRET',
  `BIND_USER`          char(20) comment '绑定用户(权限)',
  `BIND_IPS`           varchar(701) comment 'IP白名单',
  `MODIFIED_BY`        char(20) not null comment '修改人',
  `CREATED_ON`         datetime not null default current_timestamp comment '创建时间',
  `CREATED_BY`         char(20) not null comment '创建人',
  `MODIFIED_ON`        datetime not null default current_timestamp comment '修改时间',
  primary key  (`UNIQUE_ID`),
  unique index UIX0_rebuild_api (`APP_ID`)
)Engine=InnoDB;
-- ************ Entity [RebuildApiRequest] DDL ************
create table if not exists `rebuild_api_request` (
  `REQUEST_ID`         char(20) not null,
  `APP_ID`             varchar(20) not null comment 'APPID',
  `REMOTE_IP`          varchar(100) not null comment '来源IP',
  `REQUEST_URL`        varchar(701) not null comment '请求URL',
  `REQUEST_BODY`       text(65535) comment '请求数据',
  `RESPONSE_BODY`      text(65535) not null comment '响应数据',
  `REQUEST_TIME`       datetime not null default current_timestamp comment '请求时间',
  `RESPONSE_TIME`      datetime not null default current_timestamp comment '响应时间',
  primary key  (`REQUEST_ID`),
  index IX0_rebuild_api_request (`APP_ID`, `REMOTE_IP`, `REQUEST_TIME`)
)Engine=InnoDB;

-- #7 Type of Notification
alter table `notification`
  add column `TYPE` smallint(6) default '0' comment '消息分类',
  add index `IX2_notification` (`TO_USER`, `TYPE`, `CREATED_ON`);

-- #6 Approval (v1.4)
-- ************ Entity [RobotApprovalConfig] DDL ************
create table if not exists `robot_approval_config` (
  `CONFIG_ID`          char(20) not null,
  `BELONG_ENTITY`      varchar(100) not null comment '应用实体',
  `NAME`               varchar(100) not null comment '流程名称',
  `FLOW_DEFINITION`    text(65535) comment '流程定义',
  `IS_DISABLED`        char(1) default 'F' comment '是否停用',
  `CREATED_BY`         char(20) not null comment '创建人',
  `MODIFIED_BY`        char(20) not null comment '修改人',
  `MODIFIED_ON`        datetime not null default current_timestamp comment '修改时间',
  `CREATED_ON`         datetime not null default current_timestamp comment '创建时间',
  primary key  (`CONFIG_ID`)
)Engine=InnoDB;
-- ************ Entity [RobotApprovalStep] DDL ************
create table if not exists `robot_approval_step` (
  `STEP_ID`            char(20) not null,
  `RECORD_ID`          char(20) not null comment '审批记录',
  `APPROVAL_ID`        char(20) not null comment '审批流程',
  `NODE`               varchar(100) not null comment '审批节点',
  `APPROVER`           char(20) not null comment '审批人',
  `STATE`              smallint(6) default '1' comment '审批结果',
  `REMARK`             varchar(701) comment '批注',
  `APPROVED_TIME`      datetime null default null comment '审批时间',
  `PREV_NODE`          varchar(100) not null comment '上一审批节点',
  `IS_CANCELED`        char(1) default 'F' comment '是否取消',
  `IS_WAITING`         char(1) default 'F' comment '是否生效',
  `CREATED_BY`         char(20) not null comment '创建人',
  `MODIFIED_BY`        char(20) not null comment '修改人',
  `MODIFIED_ON`        datetime not null default current_timestamp comment '修改时间',
  `CREATED_ON`         datetime not null default current_timestamp comment '创建时间',
  primary key  (`STEP_ID`),
  index IX0_robot_approval_step (`RECORD_ID`, `APPROVAL_ID`, `NODE`, `IS_CANCELED`, `IS_WAITING`)
)Engine=InnoDB;

-- #5 Classification better (v1.3)
alter table `classification_data`
  add column `LEVEL` smallint(6) default '0',
  add column `IS_HIDE` char(1) default 'F';

-- #4 for AutoFillin/Trigger feature (v1.3)
-- ************ Entity [AutoFillinConfig] DDL ************
create table if not exists `auto_fillin_config` (
  `CONFIG_ID`          char(20) not null,
  `BELONG_ENTITY`      varchar(100) not null,
  `BELONG_FIELD`       varchar(100) not null,
  `SOURCE_FIELD`       varchar(100) not null comment '引用实体的字段',
  `TARGET_FIELD`       varchar(100) not null comment '当前实体的字段',
  `EXT_CONFIG`         varchar(701) comment '更多扩展配置, JSON格式KV',
  `CREATED_BY`         char(20) not null comment '创建人',
  `MODIFIED_ON`        datetime not null default current_timestamp comment '修改时间',
  `CREATED_ON`         datetime not null default current_timestamp comment '创建时间',
  `MODIFIED_BY`        char(20) not null comment '修改人',
  primary key  (`CONFIG_ID`)
)Engine=InnoDB;
-- ************ Entity [RobotTriggerConfig] DDL ************
create table if not exists `robot_trigger_config` (
  `CONFIG_ID`          char(20) not null,
  `BELONG_ENTITY`      varchar(100) not null,
  `WHEN`               int(11) default '0' comment '动作(累加值)',
  `WHEN_FILTER`        text(65535) comment '附加过滤器',
  `ACTION_TYPE`        varchar(50) not null comment '预定义的触发操作类型',
  `ACTION_CONTENT`     text(65535) comment '预定义的触发操作类型, JSON KV 对',
  `PRIORITY`           int(11) default '1' comment '执行优先级, 越大越高(越先执行)',
  `NAME`               varchar(100) comment '触发器名称',
  `IS_DISABLED`        char(1) default 'F' comment '是否停用',
  `MODIFIED_ON`        datetime not null default current_timestamp comment '修改时间',
  `CREATED_ON`         datetime not null default current_timestamp comment '创建时间',
  `CREATED_BY`         char(20) not null comment '创建人',
  `MODIFIED_BY`        char(20) not null comment '修改人',
  primary key  (`CONFIG_ID`)
)Engine=InnoDB;

-- #3 Example User and Role (v1.2)
insert into `user` (`USER_ID`, `LOGIN_NAME`, `PASSWORD`, `FULL_NAME`, `DEPT_ID`, `ROLE_ID`, `IS_DISABLED`, `CREATED_ON`, `CREATED_BY`, `MODIFIED_ON`, `MODIFIED_BY`, `QUICK_CODE`)
  values ('001-9000000000000001', 'rebuild', 'cf44886e54f424ce136dc38e4d9ef5b4b556d06060705262d6fcce02b4322539', 'RB示例用户', '002-9000000000000001', '003-9000000000000001', 'F', CURRENT_TIMESTAMP, '001-0000000000000000', CURRENT_TIMESTAMP, '001-0000000000000000', 'RBSLYH');
insert into `department` (`DEPT_ID`, `NAME`, `CREATED_ON`, `CREATED_BY`, `MODIFIED_ON`, `MODIFIED_BY`, `QUICK_CODE`)
  values ('002-9000000000000001', 'RB示例部门', CURRENT_TIMESTAMP, '001-0000000000000000', CURRENT_TIMESTAMP, '001-0000000000000000', 'RBSLBM');
insert into `role` (`ROLE_ID`, `NAME`, `CREATED_ON`, `CREATED_BY`, `MODIFIED_ON`, `MODIFIED_BY`, `QUICK_CODE`)
  values ('003-9000000000000001', 'RB示例角色', CURRENT_TIMESTAMP, '001-0000000000000000', CURRENT_TIMESTAMP, '001-0000000000000000', 'RBSLJS');

-- #2 for Classification field (v1.1)
-- ************ Entity [Classification] DDL ************
create table if not exists `classification` (
  `DATA_ID`            char(20) not null,
  `NAME`               varchar(100) not null,
  `DESCRIPTION`        varchar(701),
  `IS_DISABLED`        char(1) default 'F',
  `OPEN_LEVEL`         smallint(6) default '0',
  `MODIFIED_ON`        datetime not null default current_timestamp comment '修改时间',
  `CREATED_BY`         char(20) not null comment '创建人',
  `MODIFIED_BY`        char(20) not null comment '修改人',
  `CREATED_ON`         datetime not null default current_timestamp comment '创建时间',
  primary key  (`DATA_ID`)
)Engine=InnoDB;
-- ************ Entity [ClassificationData] DDL ************
create table if not exists `classification_data` (
  `ITEM_ID`            char(20) not null,
  `DATA_ID`            char(20) not null,
  `NAME`               varchar(100) not null,
  `FULL_NAME`          varchar(701) not null comment '包括父级名称, 用点号分割',
  `PARENT`             char(20),
  `CODE`               varchar(50),
  `LEVEL`              smallint(6) default '0',
  `IS_HIDE`            char(1) default 'F',
  `CREATED_ON`         datetime not null default current_timestamp comment '创建时间',
  `CREATED_BY`         char(20) not null comment '创建人',
  `MODIFIED_BY`        char(20) not null comment '修改人',
  `MODIFIED_ON`        datetime not null default current_timestamp comment '修改时间',
  primary key  (`ITEM_ID`),
  index IX0_classification_data (`DATA_ID`, `PARENT`),
  index IX1_classification_data (`DATA_ID`, `FULL_NAME`)
)Engine=InnoDB;
insert into `classification` (`DATA_ID`, `NAME`, `DESCRIPTION`, `OPEN_LEVEL`, `IS_DISABLED`, `CREATED_ON`, `CREATED_BY`, `MODIFIED_ON`, `MODIFIED_BY`)
  values
  ('018-0000000000000001', '地区', NULL, 2, 'F', CURRENT_TIMESTAMP, '001-0000000000000001', CURRENT_TIMESTAMP, '001-0000000000000001'),
  ('018-0000000000000002', '行业', NULL, 1, 'F', CURRENT_TIMESTAMP, '001-0000000000000001', CURRENT_TIMESTAMP, '001-0000000000000001');

-- #1 Add LoginLog table (v1.1)
-- ************ Entity [LoginLog] DDL ************
create table if not exists `login_log` (
  `LOG_ID`             char(20) not null,
  `USER`               char(20) not null comment '登录用户',
  `IP_ADDR`            varchar(100) comment 'IP地址',
  `USER_AGENT`         varchar(200) comment '客户端',
  `LOGIN_TIME`         datetime not null default current_timestamp comment '登录时间',
  `LOGOUT_TIME`        datetime null default null comment '退出时间',
  primary key  (`LOG_ID`),
  index IX0_login_log (`USER`, `LOGIN_TIME`)
)Engine=InnoDB;
insert into `layout_config` (`CONFIG_ID`, `BELONG_ENTITY`, `CONFIG`, `APPLY_TYPE`, `SHARE_TO`, `CREATED_ON`, `CREATED_BY`, `MODIFIED_ON`, `MODIFIED_BY`)
  values ('013-0000000000000005', 'LoginLog', '[{"field":"user"},{"field":"loginTime"},{"field":"userAgent"},{"field":"ipAddr"},{"field":"logoutTime"}]', 'DATALIST', 'ALL', CURRENT_TIMESTAMP, '001-0000000000000001', CURRENT_TIMESTAMP, '001-0000000000000001');
