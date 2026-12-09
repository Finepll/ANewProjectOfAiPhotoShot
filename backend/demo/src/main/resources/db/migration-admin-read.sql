-- =====================================================================
-- 管理后台联调结构迁移（可重复执行）
-- 适用：已经导入过旧版 schema.sql 的 MySQL 8+ / 9.x 数据库
-- =====================================================================

SET NAMES utf8mb4;

DROP PROCEDURE IF EXISTS add_column_if_missing;
DELIMITER $$
CREATE PROCEDURE add_column_if_missing(IN p_table VARCHAR(64), IN p_column VARCHAR(64), IN p_definition VARCHAR(500))
BEGIN
  IF (SELECT COUNT(*) FROM information_schema.columns
      WHERE table_schema = DATABASE() AND table_name = p_table AND column_name = p_column) = 0 THEN
    SET @ddl = CONCAT('ALTER TABLE `', p_table, '` ADD COLUMN `', p_column, '` ', p_definition);
    PREPARE stmt FROM @ddl;
    EXECUTE stmt;
    DEALLOCATE PREPARE stmt;
  END IF;
END$$
DELIMITER ;

CALL add_column_if_missing('app_studio_template', 'copyright_source',
  'VARCHAR(64) NOT NULL DEFAULT ''自有设计'' COMMENT ''版权来源，待补充来源禁止上架''');
CALL add_column_if_missing('app_studio_template', 'spec_text',
  'VARCHAR(120) NOT NULL DEFAULT '''' COMMENT ''规格 / 引导说明''');
CALL add_column_if_missing('app_studio_template', 'asset_desc',
  'VARCHAR(200) NOT NULL DEFAULT '''' COMMENT ''底图资源构成''');
CALL add_column_if_missing('app_studio_template', 'support_blur',
  'TINYINT NOT NULL DEFAULT 1 COMMENT ''1=支持背景虚化''');
CALL add_column_if_missing('app_studio_template', 'support_stylize',
  'TINYINT NOT NULL DEFAULT 0 COMMENT ''1=支持风格化''');
CALL add_column_if_missing('app_studio_template', 'cover_tone',
  'TINYINT NOT NULL DEFAULT 0 COMMENT ''封面档位 0~3''');
CALL add_column_if_missing('app_studio_template', 'referenced_count',
  'INT NOT NULL DEFAULT 0 COMMENT ''被历史工程引用次数''');

CALL add_column_if_missing('app_member_plan', 'upgrade_policy',
  'VARCHAR(64) NOT NULL DEFAULT ''不支持折算升级'' COMMENT ''升级折算规则''');
CALL add_column_if_missing('app_order', 'abnormal',
  'TINYINT NOT NULL DEFAULT 0 COMMENT ''1=人工标记异常，待对账核对''');
CALL add_column_if_missing('app_refund', 'used_benefit',
  'TINYINT NOT NULL DEFAULT 0 COMMENT ''1=申请时权益已使用，需二级复核''');
CALL add_column_if_missing('app_cloud_task', 'error_message',
  'VARCHAR(300) NULL COMMENT ''可读失败原因''');

DROP PROCEDURE IF EXISTS add_column_if_missing;

CREATE TABLE IF NOT EXISTS `app_sticker_pack` (
  `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `pack_code`     VARCHAR(32) NOT NULL COMMENT '贴纸包码：STK-01 …',
  `pack_name`     VARCHAR(64) NOT NULL COMMENT '贴纸包名称',
  `sticker_count` INT NOT NULL DEFAULT 0 COMMENT '包内贴纸数量',
  `size_mb`       DECIMAL(8,2) NOT NULL DEFAULT 0 COMMENT '素材包体积',
  `status`        TINYINT NOT NULL DEFAULT 1 COMMENT '1上架 0下架',
  `updated_by`    VARCHAR(64) NOT NULL DEFAULT 'system',
  `created_at`    DATETIME NOT NULL,
  `updated_at`    DATETIME NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_sticker_pack_code` (`pack_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='贴纸素材包（后台维护下发，不含用户数据）';
