-- =====================================================================
-- 本地免装 MySQL 的 H2 建表脚本（仅登录注册相关子集，H2 语法）
-- 用途：profile=h2 时启动即建表，用于跑通「验证码 → 登录/自动注册 → 协议存证 → JWT」
-- 与 MySQL 版 db/schema.sql 的表结构保持一致（类型差异：无 UNSIGNED、JSON→CLOB）
-- =====================================================================

DROP TABLE IF EXISTS sys_admin;
CREATE TABLE sys_admin (
  id                   BIGINT AUTO_INCREMENT PRIMARY KEY,
  username             VARCHAR(64)  NOT NULL,
  password_hash        VARCHAR(100) NOT NULL,
  real_name            VARCHAR(64)  NOT NULL DEFAULT '',
  phone_masked         VARCHAR(20)  NOT NULL DEFAULT '',
  email_masked         VARCHAR(96)  NOT NULL DEFAULT '',
  status               TINYINT      NOT NULL DEFAULT 1,
  must_change_password TINYINT      NOT NULL DEFAULT 1,
  fail_count           INT          NOT NULL DEFAULT 0,
  locked_until         DATETIME     NULL,
  last_login_at        DATETIME     NULL,
  last_login_ip        VARCHAR(64)  NULL,
  created_by           BIGINT       NOT NULL DEFAULT 0,
  created_at           DATETIME     NOT NULL,
  updated_at           DATETIME     NOT NULL,
  CONSTRAINT uk_admin_username UNIQUE (username)
);

DROP TABLE IF EXISTS sys_role;
CREATE TABLE sys_role (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  role_code   VARCHAR(32) NOT NULL,
  role_name   VARCHAR(64) NOT NULL,
  description VARCHAR(200) NOT NULL DEFAULT '',
  status      TINYINT NOT NULL DEFAULT 1,
  created_at  DATETIME NOT NULL,
  CONSTRAINT uk_role_code UNIQUE (role_code)
);

DROP TABLE IF EXISTS sys_permission;
CREATE TABLE sys_permission (
  id         BIGINT AUTO_INCREMENT PRIMARY KEY,
  perm_code  VARCHAR(64) NOT NULL,
  perm_name  VARCHAR(64) NOT NULL,
  module     VARCHAR(32) NOT NULL,
  perm_type  TINYINT NOT NULL DEFAULT 1,
  created_at DATETIME NOT NULL,
  CONSTRAINT uk_perm_code UNIQUE (perm_code)
);

DROP TABLE IF EXISTS sys_admin_role;
CREATE TABLE sys_admin_role (
  id         BIGINT AUTO_INCREMENT PRIMARY KEY,
  admin_id   BIGINT NOT NULL,
  role_id    BIGINT NOT NULL,
  created_at DATETIME NOT NULL,
  CONSTRAINT uk_admin_role UNIQUE (admin_id, role_id)
);

DROP TABLE IF EXISTS sys_role_permission;
CREATE TABLE sys_role_permission (
  id            BIGINT AUTO_INCREMENT PRIMARY KEY,
  role_id       BIGINT NOT NULL,
  permission_id BIGINT NOT NULL,
  created_at    DATETIME NOT NULL,
  CONSTRAINT uk_role_perm UNIQUE (role_id, permission_id)
);

DROP TABLE IF EXISTS sys_admin_login_log;
CREATE TABLE sys_admin_login_log (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  admin_id    BIGINT NOT NULL DEFAULT 0,
  username    VARCHAR(64) NOT NULL,
  result      TINYINT NOT NULL,
  fail_reason VARCHAR(200) NOT NULL DEFAULT '',
  client_ip   VARCHAR(64) NULL,
  user_agent  VARCHAR(300) NULL,
  created_at  DATETIME NOT NULL
);

DROP TABLE IF EXISTS sys_operation_log;
CREATE TABLE sys_operation_log (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  admin_id    BIGINT NOT NULL,
  username    VARCHAR(64) NOT NULL,
  module      VARCHAR(32) NOT NULL,
  action      VARCHAR(64) NOT NULL,
  biz_no      VARCHAR(64) NULL,
  before_json CLOB NULL,
  after_json  CLOB NULL,
  client_ip   VARCHAR(64) NULL,
  created_at  DATETIME NOT NULL
);

DROP TABLE IF EXISTS sys_config;
CREATE TABLE sys_config (
  id           BIGINT AUTO_INCREMENT PRIMARY KEY,
  config_key   VARCHAR(64) NOT NULL,
  config_value VARCHAR(300) NOT NULL,
  value_type   VARCHAR(16) NOT NULL DEFAULT 'STRING',
  remark       VARCHAR(200) NOT NULL DEFAULT '',
  updated_by   VARCHAR(64) NOT NULL DEFAULT 'system',
  updated_at   DATETIME NOT NULL,
  CONSTRAINT uk_config_key UNIQUE (config_key)
);

DROP TABLE IF EXISTS app_user;
CREATE TABLE app_user (
  id              BIGINT AUTO_INCREMENT PRIMARY KEY,
  phone_hash      CHAR(64)    NULL,
  phone_masked    VARCHAR(20) NULL,
  email_hash      CHAR(64)    NULL,
  email_masked    VARCHAR(100) NULL,
  nickname        VARCHAR(64) NOT NULL DEFAULT '',
  status          TINYINT     NOT NULL DEFAULT 1,
  ban_reason      VARCHAR(200) NULL,
  banned_at       DATETIME    NULL,
  banned_by       BIGINT      NULL,
  register_source VARCHAR(32) NOT NULL DEFAULT 'MINIPROGRAM',
  register_ip     VARCHAR(64) NULL,
  register_at     DATETIME    NOT NULL,
  last_login_at   DATETIME    NULL,
  login_count     INT         NOT NULL DEFAULT 0,
  created_at      DATETIME    NOT NULL,
  updated_at      DATETIME    NOT NULL,
  CONSTRAINT uk_user_phone_hash UNIQUE (phone_hash),
  CONSTRAINT uk_user_email_hash UNIQUE (email_hash)
);

DROP TABLE IF EXISTS app_user_wechat;
CREATE TABLE app_user_wechat (
  user_id    BIGINT      NOT NULL PRIMARY KEY,
  openid     VARCHAR(64) NOT NULL,
  unionid    VARCHAR(64) NULL,
  created_at DATETIME    NOT NULL,
  updated_at DATETIME    NOT NULL,
  CONSTRAINT uk_wx_openid UNIQUE (openid)
);

DROP TABLE IF EXISTS app_sms_code;
CREATE TABLE app_sms_code (
  id         BIGINT AUTO_INCREMENT PRIMARY KEY,
  phone_hash CHAR(64)   NOT NULL,
  scene      VARCHAR(32) NOT NULL DEFAULT 'LOGIN',
  code_hash  CHAR(64)   NOT NULL,
  expire_at  DATETIME   NOT NULL,
  used       TINYINT    NOT NULL DEFAULT 0,
  used_at    DATETIME   NULL,
  send_ip    VARCHAR(64) NULL,
  created_at DATETIME   NOT NULL
);

DROP TABLE IF EXISTS app_email_code;
CREATE TABLE app_email_code (
  id         BIGINT AUTO_INCREMENT PRIMARY KEY,
  email_hash CHAR(64)   NOT NULL,
  scene      VARCHAR(32) NOT NULL DEFAULT 'LOGIN',
  code_hash  CHAR(64)   NOT NULL,
  expire_at  DATETIME   NOT NULL,
  used       TINYINT    NOT NULL DEFAULT 0,
  used_at    DATETIME   NULL,
  send_ip    VARCHAR(64) NULL,
  created_at DATETIME   NOT NULL
);

DROP TABLE IF EXISTS app_user_consent;
CREATE TABLE app_user_consent (
  id                BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id           BIGINT NOT NULL,
  agreement_code    VARCHAR(32)  NOT NULL,
  agreement_version VARCHAR(16)  NOT NULL,
  status            TINYINT      NOT NULL DEFAULT 1,
  signed_at         DATETIME     NOT NULL,
  device_id         VARCHAR(64)  NULL,
  sign_hash         CHAR(64)     NOT NULL,
  client_ip         VARCHAR(64)  NULL,
  revoked_at        DATETIME     NULL,
  revoke_reason     VARCHAR(200) NULL,
  created_at        DATETIME     NOT NULL,
  updated_at        DATETIME     NOT NULL,
  CONSTRAINT uk_consent_user_code_ver UNIQUE (user_id, agreement_code, agreement_version)
);

DROP TABLE IF EXISTS app_user_privacy;
CREATE TABLE app_user_privacy (
  user_id            BIGINT PRIMARY KEY,
  local_mode         TINYINT  NOT NULL DEFAULT 1,
  cloud_allowed      TINYINT  NOT NULL DEFAULT 0,
  face_feature_saved TINYINT  NOT NULL DEFAULT 0,
  auto_clean_days    INT      NOT NULL DEFAULT 7,
  up_count           INT      NOT NULL DEFAULT 0,
  updated_at         DATETIME NOT NULL
);

DROP TABLE IF EXISTS app_cloud_task;
CREATE TABLE app_cloud_task (
  id                  BIGINT AUTO_INCREMENT PRIMARY KEY,
  task_no             VARCHAR(40)  NOT NULL,
  user_id             BIGINT       NOT NULL,
  capability          VARCHAR(32)  NOT NULL,
  model_tier          VARCHAR(32)  NOT NULL DEFAULT 'STANDARD',
  status              TINYINT      NOT NULL DEFAULT 0,
  auth_scope          VARCHAR(200) NOT NULL DEFAULT '',
  authorized_at       DATETIME     NOT NULL,
  prompt              VARCHAR(1000) NULL,
  params_json         CLOB         NULL,
  model_name          VARCHAR(64)  NULL,
  input_bucket        VARCHAR(64)  NULL,
  input_fingerprint   CHAR(64)     NULL,
  input_object_key    VARCHAR(200) NULL,
  input_uploaded_at   DATETIME     NULL,
  input_deleted       TINYINT      NOT NULL DEFAULT 0,
  input_deleted_at    DATETIME     NULL,
  result_bucket       VARCHAR(64)  NULL,
  result_object_key   VARCHAR(200) NULL,
  result_fingerprint  CHAR(64)     NULL,
  result_content_type VARCHAR(100) NULL,
  result_size         BIGINT       NULL,
  result_expires_at   DATETIME     NULL,
  result_deleted      TINYINT      NOT NULL DEFAULT 0,
  result_deleted_at   DATETIME     NULL,
  result_returned_at  DATETIME     NULL,
  result_ack_at       DATETIME     NULL,
  error_code          VARCHAR(64)  NULL,
  error_message       VARCHAR(300) NULL,
  retry_count         INT          NOT NULL DEFAULT 0,
  cost_ms             INT          NULL,
  quota_flow_no       VARCHAR(40)  NULL,
  created_at          DATETIME     NOT NULL,
  updated_at          DATETIME     NOT NULL,
  CONSTRAINT uk_cloud_task_no UNIQUE (task_no)
);

DROP TABLE IF EXISTS app_deletion_audit;
CREATE TABLE app_deletion_audit (
  id               BIGINT AUTO_INCREMENT PRIMARY KEY,
  task_no          VARCHAR(40)  NOT NULL,
  object_kind      VARCHAR(24)  NOT NULL,
  object_key       VARCHAR(200) NOT NULL,
  file_fingerprint CHAR(64)     NOT NULL DEFAULT '',
  deleted_at       DATETIME     NOT NULL,
  delete_mode      VARCHAR(16)  NOT NULL DEFAULT 'AUTO',
  operator         VARCHAR(64)  NOT NULL DEFAULT 'system',
  audit_hash       CHAR(64)     NOT NULL,
  created_at       DATETIME     NOT NULL
);

DROP TABLE IF EXISTS app_quota_account;
CREATE TABLE app_quota_account (
  user_id       BIGINT PRIMARY KEY,
  balance       INT NOT NULL DEFAULT 0,
  total_granted INT NOT NULL DEFAULT 0,
  total_used    INT NOT NULL DEFAULT 0,
  version       INT NOT NULL DEFAULT 0,
  updated_at    DATETIME NOT NULL
);

DROP TABLE IF EXISTS app_quota_flow;
CREATE TABLE app_quota_flow (
  id            BIGINT AUTO_INCREMENT PRIMARY KEY,
  biz_no        VARCHAR(40) NOT NULL,
  user_id       BIGINT NOT NULL,
  change_type   TINYINT NOT NULL,
  delta         INT NOT NULL,
  balance_after INT NOT NULL,
  task_no       VARCHAR(40) NULL,
  order_no      VARCHAR(40) NULL,
  operator      VARCHAR(64) NOT NULL DEFAULT 'system',
  remark        VARCHAR(200) NOT NULL DEFAULT '',
  created_at    DATETIME NOT NULL,
  CONSTRAINT uk_quota_flow_biz UNIQUE (biz_no)
);

DROP TABLE IF EXISTS app_daily_stat;
CREATE TABLE app_daily_stat (
  id                BIGINT AUTO_INCREMENT PRIMARY KEY,
  stat_date         DATE NOT NULL,
  new_user_count    INT NOT NULL DEFAULT 0,
  cloud_task_count  INT NOT NULL DEFAULT 0,
  cloud_success_cnt INT NOT NULL DEFAULT 0,
  cloud_fail_cnt    INT NOT NULL DEFAULT 0,
  up_count          INT NOT NULL DEFAULT 0,
  deletion_count    INT NOT NULL DEFAULT 0,
  order_amount      DECIMAL(12,2) NOT NULL DEFAULT 0,
  refund_amount     DECIMAL(12,2) NOT NULL DEFAULT 0,
  updated_at        DATETIME NOT NULL,
  CONSTRAINT uk_stat_date UNIQUE (stat_date)
);

-- =====================================================================
-- 资源下发子集（模板 / 贴纸明细 / 证件照规格 / 模型包）
-- =====================================================================
DROP TABLE IF EXISTS app_studio_template;
CREATE TABLE app_studio_template (
  id                BIGINT AUTO_INCREMENT PRIMARY KEY,
  template_code     VARCHAR(32) NOT NULL,
  template_name     VARCHAR(64) NOT NULL,
  category          VARCHAR(32) NOT NULL,
  scene_desc        VARCHAR(120) NOT NULL DEFAULT '',
  tags              VARCHAR(120) NOT NULL DEFAULT '',
  bundle_version    VARCHAR(16) NOT NULL DEFAULT 'V1',
  bundle_size_mb    DECIMAL(8,2) NOT NULL DEFAULT 0,
  preview_key       VARCHAR(200) NOT NULL DEFAULT '',
  copyright_source  VARCHAR(64) NOT NULL DEFAULT '自有设计',
  spec_text         VARCHAR(120) NOT NULL DEFAULT '',
  asset_desc        VARCHAR(200) NOT NULL DEFAULT '',
  support_blur      TINYINT NOT NULL DEFAULT 1,
  support_stylize   TINYINT NOT NULL DEFAULT 0,
  cover_tone        TINYINT NOT NULL DEFAULT 0,
  referenced_count  INT NOT NULL DEFAULT 0,
  sort_no           INT NOT NULL DEFAULT 0,
  status            TINYINT NOT NULL DEFAULT 1,
  updated_by        VARCHAR(64) NOT NULL DEFAULT 'system',
  created_at        DATETIME NOT NULL,
  updated_at        DATETIME NOT NULL,
  CONSTRAINT uk_studio_template_code UNIQUE (template_code)
);

DROP TABLE IF EXISTS app_sticker_pack;
CREATE TABLE app_sticker_pack (
  id            BIGINT AUTO_INCREMENT PRIMARY KEY,
  pack_code     VARCHAR(32) NOT NULL,
  pack_name     VARCHAR(64) NOT NULL,
  sticker_count INT NOT NULL DEFAULT 0,
  size_mb       DECIMAL(8,2) NOT NULL DEFAULT 0,
  status        TINYINT NOT NULL DEFAULT 1,
  updated_by    VARCHAR(64) NOT NULL DEFAULT 'system',
  created_at    DATETIME NOT NULL,
  updated_at    DATETIME NOT NULL,
  CONSTRAINT uk_sticker_pack_code UNIQUE (pack_code)
);

DROP TABLE IF EXISTS app_sticker_item;
CREATE TABLE app_sticker_item (
  id           BIGINT AUTO_INCREMENT PRIMARY KEY,
  sticker_code VARCHAR(32) NOT NULL,
  sticker_name VARCHAR(64) NOT NULL,
  object_key   VARCHAR(300) NOT NULL DEFAULT '',
  image_url    VARCHAR(600) NOT NULL DEFAULT '',
  sort_no      INT NOT NULL DEFAULT 0,
  status       TINYINT NOT NULL DEFAULT 1,
  updated_by   VARCHAR(64) NOT NULL DEFAULT 'system',
  created_at   DATETIME NOT NULL,
  updated_at   DATETIME NOT NULL,
  CONSTRAINT uk_sticker_item_code UNIQUE (sticker_code)
);

DROP TABLE IF EXISTS app_id_spec;
CREATE TABLE app_id_spec (
  id         BIGINT AUTO_INCREMENT PRIMARY KEY,
  spec_code  VARCHAR(24) NOT NULL,
  spec_name  VARCHAR(32) NOT NULL,
  size_mm    VARCHAR(24) NOT NULL DEFAULT '',
  size_px    VARCHAR(24) NOT NULL DEFAULT '',
  head_ratio DECIMAL(4,2) NOT NULL DEFAULT 0.60,
  usage_tags VARCHAR(120) NOT NULL DEFAULT '',
  formal     TINYINT NOT NULL DEFAULT 0,
  sort_no    INT NOT NULL DEFAULT 0,
  status     TINYINT NOT NULL DEFAULT 1,
  version    INT NOT NULL DEFAULT 1,
  created_at DATETIME NOT NULL,
  updated_at DATETIME NOT NULL,
  CONSTRAINT uk_id_spec_code UNIQUE (spec_code)
);

DROP TABLE IF EXISTS app_model_package;
CREATE TABLE app_model_package (
  id             BIGINT AUTO_INCREMENT PRIMARY KEY,
  package_code   VARCHAR(48) NOT NULL,
  package_name   VARCHAR(64) NOT NULL,
  capability     VARCHAR(32) NOT NULL,
  version        VARCHAR(16) NOT NULL,
  size_mb        DECIMAL(8,2) NOT NULL DEFAULT 0,
  download_url   VARCHAR(300) NOT NULL DEFAULT '',
  checksum       CHAR(64) NOT NULL DEFAULT '',
  bundle_in_app  TINYINT NOT NULL DEFAULT 0,
  gray_percent   INT NOT NULL DEFAULT 100,
  status         TINYINT NOT NULL DEFAULT 1,
  created_at     DATETIME NOT NULL,
  updated_at     DATETIME NOT NULL,
  CONSTRAINT uk_model_pkg_code_ver UNIQUE (package_code, version)
);

DROP TABLE IF EXISTS app_oss_object;
CREATE TABLE app_oss_object (
  id            BIGINT AUTO_INCREMENT PRIMARY KEY,
  bucket        VARCHAR(64)  NOT NULL,
  object_key    VARCHAR(300) NOT NULL,
  file_url      VARCHAR(600) NOT NULL DEFAULT '',
  original_name VARCHAR(255) NOT NULL DEFAULT '',
  content_type  VARCHAR(100) NOT NULL DEFAULT '',
  file_size     BIGINT       NOT NULL DEFAULT 0,
  file_hash     CHAR(64)     NOT NULL DEFAULT '',
  etag          VARCHAR(128) NOT NULL DEFAULT '',
  category      VARCHAR(32)  NOT NULL DEFAULT 'OTHER',
  biz_type      VARCHAR(32)  NOT NULL DEFAULT '',
  biz_id        VARCHAR(64)  NOT NULL DEFAULT '',
  visibility    VARCHAR(16)  NOT NULL DEFAULT 'PUBLIC',
  uploader_type VARCHAR(16)  NOT NULL DEFAULT 'SYSTEM',
  uploader_id   BIGINT       NOT NULL DEFAULT 0,
  created_at    DATETIME     NOT NULL,
  CONSTRAINT uk_oss_bucket_key UNIQUE (bucket, object_key)
);

-- =====================================================================
-- 会员与支付（H2 子集：支撑 mock 下单 → 服务端结算 → 查单/会员状态）
-- =====================================================================
DROP TABLE IF EXISTS app_member_plan;
CREATE TABLE app_member_plan (
  id              BIGINT AUTO_INCREMENT PRIMARY KEY,
  plan_code       VARCHAR(32) NOT NULL,
  plan_name       VARCHAR(64) NOT NULL,
  plan_type       TINYINT NOT NULL DEFAULT 1,
  price           DECIMAL(10,2) NOT NULL,
  origin_price    DECIMAL(10,2) NOT NULL DEFAULT 0,
  duration_days   INT NOT NULL DEFAULT 0,
  quota_gain      INT NOT NULL DEFAULT 0,
  model_tier      VARCHAR(32) NOT NULL DEFAULT 'STANDARD',
  export_max_edge INT NOT NULL DEFAULT 2400,
  benefits_json   CLOB NULL,
  upgrade_policy  VARCHAR(64) NOT NULL DEFAULT '不支持折算升级',
  tag             VARCHAR(16) NOT NULL DEFAULT '',
  recommend       TINYINT NOT NULL DEFAULT 0,
  status          TINYINT NOT NULL DEFAULT 1,
  version         INT NOT NULL DEFAULT 1,
  effective_at    DATETIME NULL,
  updated_by      VARCHAR(64) NOT NULL DEFAULT 'system',
  created_at      DATETIME NOT NULL,
  updated_at      DATETIME NOT NULL,
  CONSTRAINT uk_plan_code UNIQUE (plan_code)
);

DROP TABLE IF EXISTS app_user_member;
CREATE TABLE app_user_member (
  id            BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id       BIGINT NOT NULL,
  plan_code     VARCHAR(32) NOT NULL,
  plan_snapshot CLOB NOT NULL,
  status        TINYINT NOT NULL DEFAULT 1,
  effective_at  DATETIME NOT NULL,
  expire_at     DATETIME NULL,
  order_no      VARCHAR(40) NOT NULL,
  created_at    DATETIME NOT NULL,
  updated_at    DATETIME NOT NULL
);

DROP TABLE IF EXISTS app_order;
CREATE TABLE app_order (
  id               BIGINT AUTO_INCREMENT PRIMARY KEY,
  order_no         VARCHAR(40) NOT NULL,
  user_id          BIGINT NOT NULL,
  plan_code        VARCHAR(32) NOT NULL,
  plan_snapshot    CLOB NOT NULL,
  amount           DECIMAL(10,2) NOT NULL,
  discount_amount  DECIMAL(10,2) NOT NULL DEFAULT 0,
  status           TINYINT NOT NULL DEFAULT 0,
  channel          VARCHAR(16) NOT NULL DEFAULT 'WECHAT',
  channel_trade_no VARCHAR(64) NULL,
  prepay_id        VARCHAR(64) NULL,
  idempotent_key   VARCHAR(64) NULL,
  paid_at          DATETIME NULL,
  closed_at        DATETIME NULL,
  expire_at        DATETIME NULL,
  refund_status    TINYINT NOT NULL DEFAULT 0,
  abnormal         TINYINT NOT NULL DEFAULT 0,
  quota_gain       INT NOT NULL DEFAULT 0,
  created_at       DATETIME NOT NULL,
  updated_at       DATETIME NOT NULL,
  CONSTRAINT uk_order_no UNIQUE (order_no),
  CONSTRAINT uk_order_idem UNIQUE (idempotent_key)
);

DROP TABLE IF EXISTS app_refund;
CREATE TABLE app_refund (
  id                BIGINT AUTO_INCREMENT PRIMARY KEY,
  refund_no         VARCHAR(40) NOT NULL,
  order_no          VARCHAR(40) NOT NULL,
  user_id           BIGINT NOT NULL,
  amount            DECIMAL(10,2) NOT NULL,
  reason_code       VARCHAR(32) NOT NULL,
  reason_text       VARCHAR(300) NOT NULL DEFAULT '',
  status            TINYINT NOT NULL DEFAULT 1,
  reject_reason     VARCHAR(300) NULL,
  used_benefit      TINYINT NOT NULL DEFAULT 0,
  quota_recycled    INT NOT NULL DEFAULT 0,
  channel_refund_no VARCHAR(64) NULL,
  audit_admin_id    BIGINT NULL,
  audit_at          DATETIME NULL,
  created_at        DATETIME NOT NULL,
  updated_at        DATETIME NOT NULL,
  CONSTRAINT uk_refund_no UNIQUE (refund_no)
);
