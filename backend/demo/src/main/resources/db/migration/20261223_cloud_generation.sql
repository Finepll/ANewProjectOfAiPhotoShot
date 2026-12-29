-- =====================================================================
-- 2026-12-23 云端图像生成（Qwen-Image-Edit）增量迁移（MySQL 8.0）
--
-- 作用：为 app_cloud_task 增加提示词、模型、结果对象与 30 天过期字段；
--       原图仍复用 input_* 字段，任务结束后立即删除并写 app_deletion_audit。
-- 说明：本脚本可重复执行，已存在的列会被跳过。
-- =====================================================================

SET @schema_name = DATABASE();

SET @sql = IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = @schema_name AND TABLE_NAME = 'app_cloud_task' AND COLUMN_NAME = 'prompt') = 0,
  'ALTER TABLE `app_cloud_task` ADD COLUMN `prompt` VARCHAR(1000) NULL COMMENT ''最终发送给云端图像模型的中文编辑指令'' AFTER `authorized_at`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = @schema_name AND TABLE_NAME = 'app_cloud_task' AND COLUMN_NAME = 'params_json') = 0,
  'ALTER TABLE `app_cloud_task` ADD COLUMN `params_json` TEXT NULL COMMENT ''规划步骤参数 JSON（scene/style/outfit 等）'' AFTER `prompt`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = @schema_name AND TABLE_NAME = 'app_cloud_task' AND COLUMN_NAME = 'model_name') = 0,
  'ALTER TABLE `app_cloud_task` ADD COLUMN `model_name` VARCHAR(64) NULL COMMENT ''实际调用的图像模型名'' AFTER `params_json`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = @schema_name AND TABLE_NAME = 'app_cloud_task' AND COLUMN_NAME = 'input_bucket') = 0,
  'ALTER TABLE `app_cloud_task` ADD COLUMN `input_bucket` VARCHAR(64) NULL COMMENT ''私有桶名称'' AFTER `input_fingerprint`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = @schema_name AND TABLE_NAME = 'app_cloud_task' AND COLUMN_NAME = 'result_bucket') = 0,
  'ALTER TABLE `app_cloud_task` ADD COLUMN `result_bucket` VARCHAR(64) NULL COMMENT ''结果所在私有桶'' AFTER `result_ack_at`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = @schema_name AND TABLE_NAME = 'app_cloud_task' AND COLUMN_NAME = 'result_object_key') = 0,
  'ALTER TABLE `app_cloud_task` ADD COLUMN `result_object_key` VARCHAR(200) NULL COMMENT ''结果对象键；30 天清理后置空'' AFTER `result_bucket`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = @schema_name AND TABLE_NAME = 'app_cloud_task' AND COLUMN_NAME = 'result_fingerprint') = 0,
  'ALTER TABLE `app_cloud_task` ADD COLUMN `result_fingerprint` CHAR(64) NULL COMMENT ''结果文件 SHA-256，删除审计用'' AFTER `result_object_key`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = @schema_name AND TABLE_NAME = 'app_cloud_task' AND COLUMN_NAME = 'result_content_type') = 0,
  'ALTER TABLE `app_cloud_task` ADD COLUMN `result_content_type` VARCHAR(100) NULL COMMENT ''结果图片 MIME 类型'' AFTER `result_fingerprint`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = @schema_name AND TABLE_NAME = 'app_cloud_task' AND COLUMN_NAME = 'result_size') = 0,
  'ALTER TABLE `app_cloud_task` ADD COLUMN `result_size` BIGINT NULL COMMENT ''结果文件字节数'' AFTER `result_content_type`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = @schema_name AND TABLE_NAME = 'app_cloud_task' AND COLUMN_NAME = 'result_expires_at') = 0,
  'ALTER TABLE `app_cloud_task` ADD COLUMN `result_expires_at` DATETIME NULL COMMENT ''结果到期删除时间（默认 30 天）'' AFTER `result_size`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = @schema_name AND TABLE_NAME = 'app_cloud_task' AND COLUMN_NAME = 'result_deleted') = 0,
  'ALTER TABLE `app_cloud_task` ADD COLUMN `result_deleted` TINYINT NOT NULL DEFAULT 0 COMMENT ''1=结果已过期删除'' AFTER `result_expires_at`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = @schema_name AND TABLE_NAME = 'app_cloud_task' AND COLUMN_NAME = 'result_deleted_at') = 0,
  'ALTER TABLE `app_cloud_task` ADD COLUMN `result_deleted_at` DATETIME NULL COMMENT ''结果删除时间'' AFTER `result_deleted`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF((SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = @schema_name AND TABLE_NAME = 'app_cloud_task' AND INDEX_NAME = 'idx_cloud_result_expire') = 0,
  'ALTER TABLE `app_cloud_task` ADD KEY `idx_cloud_result_expire` (`result_expires_at`)',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

ALTER TABLE `app_cloud_task`
  MODIFY COLUMN `auth_scope` VARCHAR(200) NOT NULL DEFAULT '' COMMENT '逐次授权文案快照（本次将上行 1 张图片…）',
  MODIFY COLUMN `authorized_at` DATETIME NOT NULL COMMENT '逐次显式授权时间（未授权不得上行）';
