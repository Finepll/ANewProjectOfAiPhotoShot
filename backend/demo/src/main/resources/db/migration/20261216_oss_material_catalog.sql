-- =====================================================================
-- 2026-12-16 素材上传闭环增量迁移（MySQL 8.0）
--
-- 作用：
--   1. 新增 app_sticker_item，记录单张贴纸的名称、顺序、URL 与上下架状态；
--   2. 把 app_oss_object 中已上传的背景对象回填到 app_studio_template.preview_key；
--   3. 把 app_oss_object 中已上传的 7 张贴纸回填为单张贴纸明细。
--
-- 说明：本脚本可重复执行（CREATE IF NOT EXISTS / INSERT IGNORE / 仅回填占位键），
--       不会覆盖管理员后续维护的封面键或贴纸信息。
-- =====================================================================

CREATE TABLE IF NOT EXISTS `app_sticker_item` (
  `id`           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `sticker_code` VARCHAR(32) NOT NULL COMMENT '单张贴纸编号：SK-00 …',
  `sticker_name` VARCHAR(64) NOT NULL COMMENT '前台展示名称',
  `object_key`   VARCHAR(300) NOT NULL DEFAULT '' COMMENT 'OSS 对象键',
  `image_url`    VARCHAR(600) NOT NULL DEFAULT '' COMMENT 'OSS 留痕 URL，服务端按 object_key 解析写入',
  `sort_no`      INT NOT NULL DEFAULT 0 COMMENT '展示顺序，越小越靠前',
  `status`       TINYINT NOT NULL DEFAULT 1 COMMENT '1上架 0下架',
  `updated_by`   VARCHAR(64) NOT NULL DEFAULT 'system',
  `created_at`   DATETIME NOT NULL,
  `updated_at`   DATETIME NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_sticker_item_code` (`sticker_code`),
  KEY `idx_sticker_item_status_sort` (`status`, `sort_no`),
  KEY `idx_sticker_item_object_key` (`object_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='图像贴纸单张明细（名称、顺序、OSS URL 与上下架状态）';

-- 模板封面：只回填空值或旧版 studio/ 占位键，每个模板取最新一条背景留痕对象。
UPDATE `app_studio_template` t
JOIN (
  SELECT o.biz_id, o.object_key
  FROM `app_oss_object` o
  JOIN (
    SELECT biz_id, MAX(id) AS id
    FROM `app_oss_object`
    WHERE category = 'BACKGROUND'
      AND biz_type = 'STUDIO_TEMPLATE'
      AND biz_id <> ''
    GROUP BY biz_id
  ) latest ON latest.id = o.id
) src ON src.biz_id = t.template_code
SET t.preview_key = src.object_key,
    t.updated_at = NOW()
WHERE t.preview_key = ''
   OR t.preview_key LIKE 'studio/%';

-- 当前 7 张图像贴纸：从 OSS 留痕回填，已有记录时不覆盖。
INSERT IGNORE INTO `app_sticker_item`
  (`sticker_code`, `sticker_name`, `object_key`, `image_url`, `sort_no`, `status`,
   `updated_by`, `created_at`, `updated_at`)
SELECT 'SK-00', '图像贴纸 01', object_key, file_url, 1, 1, 'system', NOW(), NOW()
FROM `app_oss_object`
WHERE biz_type = 'STICKER_PACK' AND biz_id = 'STK-01' AND object_key LIKE '%sticker00.%'
ORDER BY id DESC LIMIT 1;

INSERT IGNORE INTO `app_sticker_item`
  (`sticker_code`, `sticker_name`, `object_key`, `image_url`, `sort_no`, `status`,
   `updated_by`, `created_at`, `updated_at`)
SELECT 'SK-01', '图像贴纸 02', object_key, file_url, 2, 1, 'system', NOW(), NOW()
FROM `app_oss_object`
WHERE biz_type = 'STICKER_PACK' AND biz_id = 'STK-01' AND object_key LIKE '%sticker01.%'
ORDER BY id DESC LIMIT 1;

INSERT IGNORE INTO `app_sticker_item`
  (`sticker_code`, `sticker_name`, `object_key`, `image_url`, `sort_no`, `status`,
   `updated_by`, `created_at`, `updated_at`)
SELECT 'SK-02', '图像贴纸 03', object_key, file_url, 3, 1, 'system', NOW(), NOW()
FROM `app_oss_object`
WHERE biz_type = 'STICKER_PACK' AND biz_id = 'STK-01' AND object_key LIKE '%sticker02.%'
ORDER BY id DESC LIMIT 1;

INSERT IGNORE INTO `app_sticker_item`
  (`sticker_code`, `sticker_name`, `object_key`, `image_url`, `sort_no`, `status`,
   `updated_by`, `created_at`, `updated_at`)
SELECT 'SK-03', '图像贴纸 04', object_key, file_url, 4, 1, 'system', NOW(), NOW()
FROM `app_oss_object`
WHERE biz_type = 'STICKER_PACK' AND biz_id = 'STK-01' AND object_key LIKE '%sticker03.%'
ORDER BY id DESC LIMIT 1;

INSERT IGNORE INTO `app_sticker_item`
  (`sticker_code`, `sticker_name`, `object_key`, `image_url`, `sort_no`, `status`,
   `updated_by`, `created_at`, `updated_at`)
SELECT 'SK-04', '图像贴纸 05', object_key, file_url, 5, 1, 'system', NOW(), NOW()
FROM `app_oss_object`
WHERE biz_type = 'STICKER_PACK' AND biz_id = 'STK-01' AND object_key LIKE '%sticker04.%'
ORDER BY id DESC LIMIT 1;

INSERT IGNORE INTO `app_sticker_item`
  (`sticker_code`, `sticker_name`, `object_key`, `image_url`, `sort_no`, `status`,
   `updated_by`, `created_at`, `updated_at`)
SELECT 'SK-05', '图像贴纸 06', object_key, file_url, 6, 1, 'system', NOW(), NOW()
FROM `app_oss_object`
WHERE biz_type = 'STICKER_PACK' AND biz_id = 'STK-01' AND object_key LIKE '%sticker05.%'
ORDER BY id DESC LIMIT 1;

INSERT IGNORE INTO `app_sticker_item`
  (`sticker_code`, `sticker_name`, `object_key`, `image_url`, `sort_no`, `status`,
   `updated_by`, `created_at`, `updated_at`)
SELECT 'SK-06', '图像贴纸 07', object_key, file_url, 7, 1, 'system', NOW(), NOW()
FROM `app_oss_object`
WHERE biz_type = 'STICKER_PACK' AND biz_id = 'STK-01' AND object_key LIKE '%sticker06.%'
ORDER BY id DESC LIMIT 1;
