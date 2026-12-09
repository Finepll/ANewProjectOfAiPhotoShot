-- =====================================================================
-- OSS 图片上传 URL 留痕（可重复执行）
-- 适用：已导入过 schema.sql 的 MySQL 8+ 数据库
-- 约束：图片二进制不写入数据库；每次 OSS 上传都必须在本表落一条记录。
-- =====================================================================

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `app_oss_object` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `bucket`         VARCHAR(64)  NOT NULL COMMENT 'OSS Bucket',
  `object_key`     VARCHAR(300) NOT NULL COMMENT 'OSS 对象键',
  `file_url`       VARCHAR(600) NOT NULL DEFAULT '' COMMENT '可访问 URL（数据库留痕核心字段）',
  `original_name`  VARCHAR(255) NOT NULL DEFAULT '' COMMENT '上传时的原始文件名',
  `content_type`   VARCHAR(100) NOT NULL DEFAULT '' COMMENT '服务端识别的 MIME 类型',
  `file_size`      BIGINT       NOT NULL DEFAULT 0 COMMENT '文件字节数',
  `file_hash`      CHAR(64)     NOT NULL DEFAULT '' COMMENT '文件 SHA-256',
  `etag`           VARCHAR(128) NOT NULL DEFAULT '' COMMENT 'OSS ETag',
  `category`       VARCHAR(32)  NOT NULL DEFAULT 'OTHER'
                   COMMENT 'BACKGROUND / STICKER / TEMPLATE / MODEL / OTHER',
  `biz_type`       VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '业务类型，如 TEMPLATE / STICKER_PACK',
  `biz_id`         VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '关联业务 id 或业务码',
  `visibility`     VARCHAR(16)  NOT NULL DEFAULT 'PUBLIC' COMMENT 'PUBLIC / PRIVATE',
  `uploader_type`  VARCHAR(16)  NOT NULL DEFAULT 'SYSTEM' COMMENT 'ADMIN / USER / SYSTEM',
  `uploader_id`    BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '上传人 id，SYSTEM 为 0',
  `created_at`     DATETIME     NOT NULL COMMENT '上传与留痕时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_oss_bucket_key` (`bucket`, `object_key`),
  KEY `idx_oss_category_time` (`category`, `created_at`),
  KEY `idx_oss_uploader` (`uploader_type`, `uploader_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='OSS 对象元数据与 URL 留痕（不存图片二进制）';
