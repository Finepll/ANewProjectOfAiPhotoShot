-- =====================================================================
-- 微信支付接入：用户 openid 绑定表
-- 适用于已经导入过 schema.sql 的现有库，可重复执行。
-- =====================================================================
CREATE TABLE IF NOT EXISTS `app_user_wechat` (
  `user_id`    BIGINT UNSIGNED NOT NULL,
  `openid`     VARCHAR(64) NOT NULL COMMENT '小程序 openid，仅用于微信支付下单',
  `unionid`    VARCHAR(64) NULL,
  `created_at` DATETIME NOT NULL,
  `updated_at` DATETIME NOT NULL,
  PRIMARY KEY (`user_id`),
  UNIQUE KEY `uk_wx_openid` (`openid`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='用户微信 openid 绑定（支付专用，不含人脸与图片）';
