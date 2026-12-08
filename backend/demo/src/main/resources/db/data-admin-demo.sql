-- =====================================================================
-- AI 照相馆 · 管理后台联调数据（可重复执行）
-- 用途：让管理后台各页面展示 MySQL 中的真实行，而不是前端 mock。
-- 说明：
--   1. 业务号统一使用 DEMO 段（APDEMO / RFDEMO / CTDEMO / QL-DEMO），
--      不会与小程序运行时产生的真实业务号冲突；
--   2. 用户主键使用 1001~1012 段，订单 3001~3018 段，退款 4001~4005 段，
--      云任务 5001~5020 段，便于整体清理或重新灌入；
--   3. 时间全部相对 NOW() / CURDATE()，任何时候执行都能得到最近 14 天的曲线；
--   4. 不写入任何图片、人脸特征、原图对象键（合规红线 R1/R2）。
-- =====================================================================

SET NAMES utf8mb4;

-- ---------------------------------------------------------------------
-- 1. C 端用户（手机号/邮箱只存哈希与掩码）
-- ---------------------------------------------------------------------
INSERT INTO `app_user`
  (`id`,`phone_hash`,`phone_masked`,`email_hash`,`email_masked`,`nickname`,`status`,`ban_reason`,`banned_at`,`banned_by`,
   `register_source`,`register_ip`,`register_at`,`last_login_at`,`login_count`,`created_at`,`updated_at`)
VALUES
  (1001,SHA2('demo-user-1001',256),'138****6621',NULL,NULL,'小满同学',1,NULL,NULL,NULL,'MINIPROGRAM','127.0.0.1',DATE_SUB(NOW(),INTERVAL 9 DAY),NOW(),18,DATE_SUB(NOW(),INTERVAL 9 DAY),NOW()),
  (1002,SHA2('demo-user-1002',256),'139****1043',NULL,NULL,'阿屿',1,NULL,NULL,NULL,'MINIPROGRAM','127.0.0.1',DATE_SUB(NOW(),INTERVAL 8 DAY),DATE_SUB(NOW(),INTERVAL 1 DAY),6,DATE_SUB(NOW(),INTERVAL 8 DAY),NOW()),
  (1003,SHA2('demo-user-1003',256),'155****8890',NULL,NULL,'Luna',1,NULL,NULL,NULL,'MINIPROGRAM','127.0.0.1',DATE_SUB(NOW(),INTERVAL 7 DAY),DATE_SUB(NOW(),INTERVAL 1 DAY),34,DATE_SUB(NOW(),INTERVAL 7 DAY),NOW()),
  (1004,SHA2('demo-user-1004',256),'186****3321',NULL,NULL,'摄影小白',1,NULL,NULL,NULL,'MINIPROGRAM','127.0.0.1',DATE_SUB(NOW(),INTERVAL 6 DAY),DATE_SUB(NOW(),INTERVAL 1 DAY),11,DATE_SUB(NOW(),INTERVAL 6 DAY),NOW()),
  (1005,SHA2('demo-user-1005',256),'137****4477',NULL,NULL,'小张',1,NULL,NULL,NULL,'MINIPROGRAM','127.0.0.1',DATE_SUB(NOW(),INTERVAL 5 DAY),DATE_SUB(NOW(),INTERVAL 4 DAY),2,DATE_SUB(NOW(),INTERVAL 5 DAY),NOW()),
  (1006,SHA2('demo-user-1006',256),'188****9021',NULL,NULL,'橘子汽水',1,NULL,NULL,NULL,'MINIPROGRAM','127.0.0.1',DATE_SUB(NOW(),INTERVAL 12 DAY),NOW(),52,DATE_SUB(NOW(),INTERVAL 12 DAY),NOW()),
  (1007,SHA2('demo-user-1007',256),'133****5580',NULL,NULL,'夜行灯',1,NULL,NULL,NULL,'MINIPROGRAM','127.0.0.1',DATE_SUB(NOW(),INTERVAL 10 DAY),DATE_SUB(NOW(),INTERVAL 1 DAY),9,DATE_SUB(NOW(),INTERVAL 10 DAY),NOW()),
  (1008,SHA2('demo-user-1008',256),'177****2210',NULL,NULL,'毕业季',0,'违规合成他人肖像',DATE_SUB(NOW(),INTERVAL 4 DAY),1,'MINIPROGRAM','127.0.0.1',DATE_SUB(NOW(),INTERVAL 4 DAY),DATE_SUB(NOW(),INTERVAL 4 DAY),1,DATE_SUB(NOW(),INTERVAL 4 DAY),NOW()),
  (1009,SHA2('demo-user-1009',256),'150****7788',NULL,NULL,'一只猫',1,NULL,NULL,NULL,'MINIPROGRAM','127.0.0.1',DATE_SUB(NOW(),INTERVAL 13 DAY),NOW(),23,DATE_SUB(NOW(),INTERVAL 13 DAY),NOW()),
  (1010,SHA2('demo-user-1010',256),'159****0092',NULL,NULL,'可乐不加冰',1,NULL,NULL,NULL,'MINIPROGRAM','127.0.0.1',DATE_SUB(NOW(),INTERVAL 3 DAY),DATE_SUB(NOW(),INTERVAL 2 DAY),4,DATE_SUB(NOW(),INTERVAL 3 DAY),NOW()),
  (1011,SHA2('demo-user-1011',256),'136****7788',NULL,NULL,'新用户',1,NULL,NULL,NULL,'MINIPROGRAM','127.0.0.1',NOW(),NOW(),1,NOW(),NOW()),
  (1012,SHA2('demo-user-1012',256),'135****1122',NULL,NULL,'影友1122',1,NULL,NULL,NULL,'MINIPROGRAM','127.0.0.1',DATE_SUB(NOW(),INTERVAL 1 DAY),NOW(),2,DATE_SUB(NOW(),INTERVAL 1 DAY),NOW())
ON DUPLICATE KEY UPDATE `phone_masked`=VALUES(`phone_masked`),`nickname`=VALUES(`nickname`),
  `status`=VALUES(`status`),`register_at`=VALUES(`register_at`),`last_login_at`=VALUES(`last_login_at`),
  `login_count`=VALUES(`login_count`),`updated_at`=NOW();

-- 隐私设置（只存开关与计数）
INSERT INTO `app_user_privacy`
  (`user_id`,`local_mode`,`cloud_allowed`,`face_feature_saved`,`auto_clean_days`,`up_count`,`updated_at`)
VALUES
  (1001,1,1,0,7,18,NOW()),(1002,1,0,0,7,6,NOW()),(1003,1,1,0,7,34,NOW()),(1004,1,1,0,7,11,NOW()),
  (1005,1,0,0,7,2,NOW()),(1006,1,1,0,7,52,NOW()),(1007,1,0,0,7,9,NOW()),(1008,1,0,0,7,1,NOW()),
  (1009,1,1,0,7,23,NOW()),(1010,1,0,0,7,4,NOW()),(1011,1,0,0,7,0,NOW()),(1012,1,0,0,7,0,NOW())
ON DUPLICATE KEY UPDATE `local_mode`=VALUES(`local_mode`),`cloud_allowed`=VALUES(`cloud_allowed`),
  `up_count`=VALUES(`up_count`),`updated_at`=NOW();

-- ---------------------------------------------------------------------
-- 2. 额度账户
-- ---------------------------------------------------------------------
INSERT INTO `app_quota_account` (`user_id`,`balance`,`total_granted`,`total_used`,`version`,`updated_at`)
VALUES
  (1001,12,50,38,1,NOW()),(1002,3,5,2,1,NOW()),(1003,0,240,240,1,NOW()),(1004,5,60,55,1,NOW()),
  (1005,1,5,4,1,NOW()),(1006,22,240,218,1,NOW()),(1007,4,20,16,1,NOW()),(1008,0,5,5,1,NOW()),
  (1009,8,60,52,1,NOW()),(1010,2,10,8,1,NOW()),(1011,5,5,0,1,NOW()),(1012,5,5,0,1,NOW())
ON DUPLICATE KEY UPDATE `balance`=VALUES(`balance`),`total_granted`=VALUES(`total_granted`),
  `total_used`=VALUES(`total_used`),`version`=`version`+1,`updated_at`=NOW();

-- ---------------------------------------------------------------------
-- 3. 会员状态（仅订阅制规格；单次包不写会员记录）
-- ---------------------------------------------------------------------
INSERT INTO `app_user_member`
  (`id`,`user_id`,`plan_code`,`plan_snapshot`,`status`,`effective_at`,`expire_at`,`order_no`,`created_at`,`updated_at`)
VALUES
  (2001,1001,'PL-M',JSON_OBJECT('name','月卡','price',19.00,'durationDays',30),1,DATE_SUB(NOW(),INTERVAL 1 DAY),DATE_ADD(NOW(),INTERVAL 29 DAY),'APDEMO0001',DATE_SUB(NOW(),INTERVAL 1 DAY),NOW()),
  (2002,1003,'PL-Y',JSON_OBJECT('name','年卡','price',149.00,'durationDays',365),1,DATE_SUB(NOW(),INTERVAL 7 DAY),DATE_ADD(NOW(),INTERVAL 358 DAY),'APDEMO0003',DATE_SUB(NOW(),INTERVAL 7 DAY),NOW()),
  (2003,1004,'PL-Q',JSON_OBJECT('name','季卡','price',49.00,'durationDays',90),1,DATE_SUB(NOW(),INTERVAL 6 DAY),DATE_ADD(NOW(),INTERVAL 84 DAY),'APDEMO0004',DATE_SUB(NOW(),INTERVAL 6 DAY),NOW()),
  (2004,1006,'PL-Y',JSON_OBJECT('name','年卡','price',149.00,'durationDays',365),1,DATE_SUB(NOW(),INTERVAL 12 DAY),DATE_ADD(NOW(),INTERVAL 353 DAY),'APDEMO0006',DATE_SUB(NOW(),INTERVAL 12 DAY),NOW()),
  (2005,1007,'PL-M',JSON_OBJECT('name','月卡','price',19.00,'durationDays',30),1,DATE_SUB(NOW(),INTERVAL 10 DAY),DATE_ADD(NOW(),INTERVAL 20 DAY),'APDEMO0007',DATE_SUB(NOW(),INTERVAL 10 DAY),NOW()),
  (2006,1009,'PL-Q',JSON_OBJECT('name','季卡','price',49.00,'durationDays',90),1,DATE_SUB(NOW(),INTERVAL 13 DAY),DATE_ADD(NOW(),INTERVAL 77 DAY),'APDEMO0009',DATE_SUB(NOW(),INTERVAL 13 DAY),NOW())
ON DUPLICATE KEY UPDATE `plan_snapshot`=VALUES(`plan_snapshot`),`status`=VALUES(`status`),
  `effective_at`=VALUES(`effective_at`),`expire_at`=VALUES(`expire_at`),`updated_at`=NOW();

-- ---------------------------------------------------------------------
-- 4. 支付订单（覆盖待支付 / 已支付 / 已关闭 / 退款中 / 已退款）
-- ---------------------------------------------------------------------
INSERT INTO `app_order`
  (`id`,`order_no`,`user_id`,`plan_code`,`plan_snapshot`,`amount`,`discount_amount`,`status`,`channel`,
   `channel_trade_no`,`prepay_id`,`idempotent_key`,`paid_at`,`closed_at`,`expire_at`,`refund_status`,`abnormal`,`quota_gain`,`created_at`,`updated_at`)
VALUES
  (3001,'APDEMO0001',1001,'PL-M',JSON_OBJECT('name','月卡','price',19.00,'quotaGain',20),19.00,5.00,2,'WECHAT','4200002310202610107',NULL,'idem-APDEMO0001',DATE_SUB(NOW(),INTERVAL 1 DAY),NULL,NULL,0,0,20,DATE_SUB(NOW(),INTERVAL 1 DAY),NOW()),
  (3002,'APDEMO0002',1002,'PL-P10',JSON_OBJECT('name','单次包 · 10 张','price',9.90,'quotaGain',10),9.90,0.00,0,'WECHAT',NULL,NULL,'idem-APDEMO0002',NULL,NULL,DATE_ADD(NOW(),INTERVAL 30 MINUTE),0,0,10,NOW(),NOW()),
  (3003,'APDEMO0003',1003,'PL-Y',JSON_OBJECT('name','年卡','price',149.00,'quotaGain',240),149.00,20.00,5,'WECHAT','4200002309202609237',NULL,'idem-APDEMO0003',DATE_SUB(NOW(),INTERVAL 7 DAY),NULL,NULL,2,0,240,DATE_SUB(NOW(),INTERVAL 7 DAY),NOW()),
  (3004,'APDEMO0004',1004,'PL-Q',JSON_OBJECT('name','季卡','price',49.00,'quotaGain',60),49.00,0.00,2,'WECHAT','4200002288202610920',NULL,'idem-APDEMO0004',DATE_SUB(NOW(),INTERVAL 6 DAY),NULL,NULL,0,0,60,DATE_SUB(NOW(),INTERVAL 6 DAY),NOW()),
  (3005,'APDEMO0005',1006,'PL-M',JSON_OBJECT('name','月卡','price',19.00,'quotaGain',20),19.00,0.00,2,'WECHAT','4200002277202609181',NULL,'idem-APDEMO0005',NOW(),NULL,NULL,0,1,20,NOW(),NOW()),
  (3006,'APDEMO0006',1006,'PL-Y',JSON_OBJECT('name','年卡','price',149.00,'quotaGain',240),149.00,0.00,2,'WECHAT','4200002266202608193',NULL,'idem-APDEMO0006',DATE_SUB(NOW(),INTERVAL 12 DAY),NULL,NULL,0,0,240,DATE_SUB(NOW(),INTERVAL 12 DAY),NOW()),
  (3007,'APDEMO0007',1007,'PL-M',JSON_OBJECT('name','月卡','price',19.00,'quotaGain',20),19.00,0.00,2,'WECHAT','4200002244202607204',NULL,'idem-APDEMO0007',DATE_SUB(NOW(),INTERVAL 10 DAY),NULL,NULL,0,0,20,DATE_SUB(NOW(),INTERVAL 10 DAY),NOW()),
  (3008,'APDEMO0008',1009,'PL-Q',JSON_OBJECT('name','季卡','price',49.00,'quotaGain',60),49.00,0.00,0,'WECHAT',NULL,NULL,'idem-APDEMO0008',NULL,NULL,DATE_ADD(NOW(),INTERVAL 30 MINUTE),0,0,60,NOW(),NOW()),
  (3009,'APDEMO0009',1009,'PL-Q',JSON_OBJECT('name','季卡','price',49.00,'quotaGain',60),49.00,0.00,2,'WECHAT','4200002222202606115',NULL,'idem-APDEMO0009',DATE_SUB(NOW(),INTERVAL 13 DAY),NULL,NULL,0,0,60,DATE_SUB(NOW(),INTERVAL 13 DAY),NOW()),
  (3010,'APDEMO0010',1010,'PL-P10',JSON_OBJECT('name','单次包 · 10 张','price',9.90,'quotaGain',10),9.90,0.00,2,'WECHAT','4200002211202605101',NULL,'idem-APDEMO0010',DATE_SUB(NOW(),INTERVAL 3 DAY),NULL,NULL,0,0,10,DATE_SUB(NOW(),INTERVAL 3 DAY),NOW()),
  (3011,'APDEMO0011',1008,'PL-M',JSON_OBJECT('name','月卡','price',19.00,'quotaGain',20),19.00,0.00,3,'WECHAT',NULL,NULL,'idem-APDEMO0011',NULL,DATE_SUB(NOW(),INTERVAL 4 DAY),NULL,0,1,20,DATE_SUB(NOW(),INTERVAL 4 DAY),NOW()),
  (3012,'APDEMO0012',1011,'PL-P10',JSON_OBJECT('name','单次包 · 10 张','price',9.90,'quotaGain',10),9.90,0.00,2,'WECHAT','4200002200202612101',NULL,'idem-APDEMO0012',NOW(),NULL,NULL,0,0,10,NOW(),NOW()),
  (3013,'APDEMO0013',1012,'PL-M',JSON_OBJECT('name','月卡','price',19.00,'quotaGain',20),19.00,0.00,2,'WECHAT','4200002199202611101',NULL,'idem-APDEMO0013',DATE_SUB(NOW(),INTERVAL 1 DAY),NULL,NULL,0,0,20,DATE_SUB(NOW(),INTERVAL 1 DAY),NOW()),
  (3014,'APDEMO0014',1001,'PL-P10',JSON_OBJECT('name','单次包 · 10 张','price',9.90,'quotaGain',10),9.90,0.00,2,'WECHAT','4200002188202610101',NULL,'idem-APDEMO0014',DATE_SUB(NOW(),INTERVAL 2 DAY),NULL,NULL,1,1,10,DATE_SUB(NOW(),INTERVAL 2 DAY),NOW()),
  (3015,'APDEMO0015',1003,'PL-Q',JSON_OBJECT('name','季卡','price',49.00,'quotaGain',60),49.00,0.00,2,'WECHAT','4200002177202609101',NULL,'idem-APDEMO0015',DATE_SUB(NOW(),INTERVAL 11 DAY),NULL,NULL,0,0,60,DATE_SUB(NOW(),INTERVAL 11 DAY),NOW()),
  (3016,'APDEMO0016',1004,'PL-P10',JSON_OBJECT('name','单次包 · 10 张','price',9.90,'quotaGain',10),9.90,0.00,5,'WECHAT','4200002166202608101',NULL,'idem-APDEMO0016',DATE_SUB(NOW(),INTERVAL 9 DAY),NULL,NULL,2,0,10,DATE_SUB(NOW(),INTERVAL 9 DAY),NOW()),
  (3017,'APDEMO0017',1006,'PL-P10',JSON_OBJECT('name','单次包 · 10 张','price',9.90,'quotaGain',10),9.90,0.00,2,'WECHAT','4200002155202607101',NULL,'idem-APDEMO0017',DATE_SUB(NOW(),INTERVAL 5 DAY),NULL,NULL,0,0,10,DATE_SUB(NOW(),INTERVAL 5 DAY),NOW()),
  (3018,'APDEMO0018',1007,'PL-P10',JSON_OBJECT('name','单次包 · 10 张','price',9.90,'quotaGain',10),9.90,0.00,2,'WECHAT','4200002144202606101',NULL,'idem-APDEMO0018',DATE_SUB(NOW(),INTERVAL 8 DAY),NULL,NULL,0,0,10,DATE_SUB(NOW(),INTERVAL 8 DAY),NOW())
ON DUPLICATE KEY UPDATE `status`=VALUES(`status`),`channel_trade_no`=VALUES(`channel_trade_no`),
  `paid_at`=VALUES(`paid_at`),`closed_at`=VALUES(`closed_at`),`refund_status`=VALUES(`refund_status`),
  `abnormal`=VALUES(`abnormal`),`created_at`=VALUES(`created_at`),`updated_at`=NOW();

-- ---------------------------------------------------------------------
-- 5. 退款与售后
-- ---------------------------------------------------------------------
INSERT INTO `app_refund`
  (`id`,`refund_no`,`order_no`,`user_id`,`amount`,`reason_code`,`reason_text`,`status`,`reject_reason`,
   `used_benefit`,`quota_recycled`,`channel_refund_no`,`audit_admin_id`,`audit_at`,`created_at`,`updated_at`)
VALUES
  (4001,'RFDEMO0001','APDEMO0003',1003,149.00,'重复购买','重复购买年卡',1,NULL,0,0,NULL,NULL,NULL,DATE_SUB(NOW(),INTERVAL 1 DAY),NOW()),
  (4002,'RFDEMO0002','APDEMO0014',1001,9.90,'效果不符','生成效果与预览不符',2,NULL,1,0,NULL,1,DATE_SUB(NOW(),INTERVAL 1 DAY),DATE_SUB(NOW(),INTERVAL 2 DAY),NOW()),
  (4003,'RFDEMO0003','APDEMO0009',1009,49.00,'重复扣款','渠道重复扣款',4,NULL,0,0,'4200002222202606115-R',1,DATE_SUB(NOW(),INTERVAL 2 DAY),DATE_SUB(NOW(),INTERVAL 3 DAY),NOW()),
  (4004,'RFDEMO0004','APDEMO0011',1008,19.00,'账号违规','账号违规被封禁，申请退款',3,'账号因违规被封禁，不符合退款条件',1,0,NULL,1,DATE_SUB(NOW(),INTERVAL 3 DAY),DATE_SUB(NOW(),INTERVAL 4 DAY),NOW()),
  (4005,'RFDEMO0005','APDEMO0016',1004,9.90,'误购','误购单次包',4,NULL,0,0,'4200002166202608101-R',1,DATE_SUB(NOW(),INTERVAL 4 DAY),DATE_SUB(NOW(),INTERVAL 5 DAY),NOW())
ON DUPLICATE KEY UPDATE `status`=VALUES(`status`),`reject_reason`=VALUES(`reject_reason`),
  `used_benefit`=VALUES(`used_benefit`),`quota_recycled`=VALUES(`quota_recycled`),
  `audit_admin_id`=VALUES(`audit_admin_id`),`audit_at`=VALUES(`audit_at`),`created_at`=VALUES(`created_at`),`updated_at`=NOW();

-- ---------------------------------------------------------------------
-- 6. 云增强任务
-- ---------------------------------------------------------------------
INSERT INTO `app_cloud_task`
  (`id`,`task_no`,`user_id`,`capability`,`model_tier`,`status`,`auth_scope`,`authorized_at`,
   `input_fingerprint`,`input_object_key`,`input_uploaded_at`,`input_deleted`,`input_deleted_at`,
   `result_returned_at`,`result_ack_at`,`error_code`,`error_message`,`retry_count`,`cost_ms`,`quota_flow_no`,`created_at`,`updated_at`)
VALUES
  (5001,'CTDEMO0001',1001,'SUPER_RESOLUTION','STANDARD',2,'本次将上行 1 张图片用于超分增强，结果回传后立即删除',NOW(),SHA2('CTDEMO0001',256),NULL,NULL,1,DATE_ADD(NOW(),INTERVAL 8 SECOND),NOW(),NOW(),NULL,NULL,0,7200,'QL-DEMO-1001',NOW(),NOW()),
  (5002,'CTDEMO0002',1002,'PLANNER','STANDARD',1,'本次将上行 1 张图片用于智能编排，结果回传后立即删除',NOW(),SHA2('CTDEMO0002',256),'cloud/tmp/CTDEMO0002.jpg',NOW(),0,NULL,NULL,NULL,NULL,NULL,0,NULL,'QL-DEMO-1002',NOW(),NOW()),
  (5003,'CTDEMO0003',1004,'GEN_BACKGROUND','STANDARD',2,'本次将上行 1 张图片用于背景替换，结果回传后立即删除',NOW(),SHA2('CTDEMO0003',256),NULL,NULL,1,DATE_ADD(NOW(),INTERVAL 7 SECOND),NOW(),NOW(),NULL,NULL,0,6800,'QL-DEMO-1003',NOW(),NOW()),
  (5004,'CTDEMO0004',1007,'MODEL_STYLE','STANDARD',3,'本次将上行 1 张图片用于风格化，结果回传后立即删除',DATE_SUB(NOW(),INTERVAL 2 HOUR),SHA2('CTDEMO0004',256),'cloud/tmp/CTDEMO0004.jpg',DATE_SUB(NOW(),INTERVAL 2 HOUR),0,NULL,NULL,NULL,'MODEL_TIMEOUT','风格化模型推理超时（30s 上限）',2,15400,'QL-DEMO-1004',DATE_SUB(NOW(),INTERVAL 2 HOUR),NOW()),
  (5005,'CTDEMO0005',1009,'SUPER_RESOLUTION','HIGH',2,'本次将上行 1 张图片用于超分增强，结果回传后立即删除',NOW(),SHA2('CTDEMO0005',256),NULL,NULL,1,DATE_ADD(NOW(),INTERVAL 6 SECOND),NOW(),NOW(),NULL,NULL,0,7000,'QL-DEMO-1005',NOW(),NOW()),
  (5006,'CTDEMO0006',1006,'PLANNER','HIGH',0,'本次将上行 1 张图片用于智能编排，结果回传后立即删除',NOW(),SHA2('CTDEMO0006',256),'cloud/tmp/CTDEMO0006.jpg',NOW(),0,NULL,NULL,NULL,NULL,NULL,0,NULL,'QL-DEMO-1006',NOW(),NOW()),
  (5007,'CTDEMO0007',1003,'GEN_BACKGROUND','STANDARD',2,'本次将上行 1 张图片用于背景替换，结果回传后立即删除',DATE_SUB(NOW(),INTERVAL 1 DAY),SHA2('CTDEMO0007',256),NULL,NULL,1,DATE_SUB(NOW(),INTERVAL 1 DAY),DATE_SUB(NOW(),INTERVAL 1 DAY),DATE_SUB(NOW(),INTERVAL 1 DAY),NULL,NULL,0,8100,'QL-DEMO-1007',DATE_SUB(NOW(),INTERVAL 1 DAY),NOW()),
  (5008,'CTDEMO0008',1004,'SUPER_RESOLUTION','STANDARD',2,'本次将上行 1 张图片用于超分增强，结果回传后立即删除',DATE_SUB(NOW(),INTERVAL 1 DAY),SHA2('CTDEMO0008',256),NULL,NULL,1,DATE_SUB(NOW(),INTERVAL 1 DAY),DATE_SUB(NOW(),INTERVAL 1 DAY),DATE_SUB(NOW(),INTERVAL 1 DAY),NULL,NULL,0,6900,'QL-DEMO-1008',DATE_SUB(NOW(),INTERVAL 1 DAY),NOW()),
  (5009,'CTDEMO0009',1006,'MODEL_STYLE','HIGH',2,'本次将上行 1 张图片用于风格化，结果回传后立即删除',DATE_SUB(NOW(),INTERVAL 1 DAY),SHA2('CTDEMO0009',256),NULL,NULL,1,DATE_SUB(NOW(),INTERVAL 1 DAY),DATE_SUB(NOW(),INTERVAL 1 DAY),DATE_SUB(NOW(),INTERVAL 1 DAY),NULL,NULL,0,9100,'QL-DEMO-1009',DATE_SUB(NOW(),INTERVAL 1 DAY),NOW()),
  (5010,'CTDEMO0010',1009,'GEN_BACKGROUND','STANDARD',2,'本次将上行 1 张图片用于背景替换，结果回传后立即删除',DATE_SUB(NOW(),INTERVAL 2 DAY),SHA2('CTDEMO0010',256),NULL,NULL,1,DATE_SUB(NOW(),INTERVAL 2 DAY),DATE_SUB(NOW(),INTERVAL 2 DAY),DATE_SUB(NOW(),INTERVAL 2 DAY),NULL,NULL,0,7600,'QL-DEMO-1010',DATE_SUB(NOW(),INTERVAL 2 DAY),NOW()),
  (5011,'CTDEMO0011',1001,'SUPER_RESOLUTION','STANDARD',2,'本次将上行 1 张图片用于超分增强，结果回传后立即删除',DATE_SUB(NOW(),INTERVAL 2 DAY),SHA2('CTDEMO0011',256),NULL,NULL,1,DATE_SUB(NOW(),INTERVAL 2 DAY),DATE_SUB(NOW(),INTERVAL 2 DAY),DATE_SUB(NOW(),INTERVAL 2 DAY),NULL,NULL,0,6500,'QL-DEMO-1011',DATE_SUB(NOW(),INTERVAL 2 DAY),NOW()),
  (5012,'CTDEMO0012',1002,'GEN_BACKGROUND','STANDARD',3,'本次将上行 1 张图片用于背景替换，结果回传后立即删除',DATE_SUB(NOW(),INTERVAL 3 DAY),SHA2('CTDEMO0012',256),'cloud/tmp/CTDEMO0012.jpg',DATE_SUB(NOW(),INTERVAL 3 DAY),0,NULL,NULL,NULL,'UPLOAD_MD5_MISMATCH','上行文件 MD5 校验不匹配，判定为传输损坏',3,14100,'QL-DEMO-1012',DATE_SUB(NOW(),INTERVAL 3 DAY),NOW()),
  (5013,'CTDEMO0013',1003,'MODEL_STYLE','STANDARD',2,'本次将上行 1 张图片用于风格化，结果回传后立即删除',DATE_SUB(NOW(),INTERVAL 4 DAY),SHA2('CTDEMO0013',256),NULL,NULL,1,DATE_SUB(NOW(),INTERVAL 4 DAY),DATE_SUB(NOW(),INTERVAL 4 DAY),DATE_SUB(NOW(),INTERVAL 4 DAY),NULL,NULL,0,11200,'QL-DEMO-1013',DATE_SUB(NOW(),INTERVAL 4 DAY),NOW()),
  (5014,'CTDEMO0014',1004,'PLANNER','STANDARD',2,'本次将上行 1 张图片用于智能编排，结果回传后立即删除',DATE_SUB(NOW(),INTERVAL 5 DAY),SHA2('CTDEMO0014',256),NULL,NULL,1,DATE_SUB(NOW(),INTERVAL 5 DAY),DATE_SUB(NOW(),INTERVAL 5 DAY),DATE_SUB(NOW(),INTERVAL 5 DAY),NULL,NULL,0,9800,'QL-DEMO-1014',DATE_SUB(NOW(),INTERVAL 5 DAY),NOW()),
  (5015,'CTDEMO0015',1006,'SUPER_RESOLUTION','HIGH',2,'本次将上行 1 张图片用于超分增强，结果回传后立即删除',DATE_SUB(NOW(),INTERVAL 6 DAY),SHA2('CTDEMO0015',256),NULL,NULL,1,DATE_SUB(NOW(),INTERVAL 6 DAY),DATE_SUB(NOW(),INTERVAL 6 DAY),DATE_SUB(NOW(),INTERVAL 6 DAY),NULL,NULL,0,7300,'QL-DEMO-1015',DATE_SUB(NOW(),INTERVAL 6 DAY),NOW()),
  (5016,'CTDEMO0016',1007,'GEN_BACKGROUND','STANDARD',2,'本次将上行 1 张图片用于背景替换，结果回传后立即删除',DATE_SUB(NOW(),INTERVAL 7 DAY),SHA2('CTDEMO0016',256),NULL,NULL,1,DATE_SUB(NOW(),INTERVAL 7 DAY),DATE_SUB(NOW(),INTERVAL 7 DAY),DATE_SUB(NOW(),INTERVAL 7 DAY),NULL,NULL,0,8700,'QL-DEMO-1016',DATE_SUB(NOW(),INTERVAL 7 DAY),NOW()),
  (5017,'CTDEMO0017',1009,'MODEL_STYLE','STANDARD',2,'本次将上行 1 张图片用于风格化，结果回传后立即删除',DATE_SUB(NOW(),INTERVAL 8 DAY),SHA2('CTDEMO0017',256),NULL,NULL,1,DATE_SUB(NOW(),INTERVAL 8 DAY),DATE_SUB(NOW(),INTERVAL 8 DAY),DATE_SUB(NOW(),INTERVAL 8 DAY),NULL,NULL,0,12400,'QL-DEMO-1017',DATE_SUB(NOW(),INTERVAL 8 DAY),NOW()),
  (5018,'CTDEMO0018',1003,'SUPER_RESOLUTION','STANDARD',4,'本次将上行 1 张图片用于超分增强，结果回传后立即删除',DATE_SUB(NOW(),INTERVAL 9 DAY),SHA2('CTDEMO0018',256),NULL,NULL,1,DATE_SUB(NOW(),INTERVAL 9 DAY),NULL,NULL,'CANCELLED','用户取消任务',0,NULL,'QL-DEMO-1018',DATE_SUB(NOW(),INTERVAL 9 DAY),NOW()),
  (5019,'CTDEMO0019',1006,'GEN_BACKGROUND','HIGH',2,'本次将上行 1 张图片用于背景替换，结果回传后立即删除',DATE_SUB(NOW(),INTERVAL 11 DAY),SHA2('CTDEMO0019',256),NULL,NULL,1,DATE_SUB(NOW(),INTERVAL 11 DAY),DATE_SUB(NOW(),INTERVAL 11 DAY),DATE_SUB(NOW(),INTERVAL 11 DAY),NULL,NULL,0,7900,'QL-DEMO-1019',DATE_SUB(NOW(),INTERVAL 11 DAY),NOW()),
  (5020,'CTDEMO0020',1004,'SUPER_RESOLUTION','STANDARD',2,'本次将上行 1 张图片用于超分增强，结果回传后立即删除',DATE_SUB(NOW(),INTERVAL 12 DAY),SHA2('CTDEMO0020',256),NULL,NULL,1,DATE_SUB(NOW(),INTERVAL 12 DAY),DATE_SUB(NOW(),INTERVAL 12 DAY),DATE_SUB(NOW(),INTERVAL 12 DAY),NULL,NULL,0,6400,'QL-DEMO-1020',DATE_SUB(NOW(),INTERVAL 12 DAY),NOW())
ON DUPLICATE KEY UPDATE `status`=VALUES(`status`),`input_deleted`=VALUES(`input_deleted`),
  `input_object_key`=VALUES(`input_object_key`),`error_code`=VALUES(`error_code`),
  `error_message`=VALUES(`error_message`),`retry_count`=VALUES(`retry_count`),
  `cost_ms`=VALUES(`cost_ms`),`created_at`=VALUES(`created_at`),`input_uploaded_at`=VALUES(`input_uploaded_at`),`result_returned_at`=VALUES(`result_returned_at`),`result_ack_at`=VALUES(`result_ack_at`),`input_deleted_at`=VALUES(`input_deleted_at`),`updated_at`=NOW();

-- ---------------------------------------------------------------------
-- 7. 删除审计（只插入，不修改）
-- ---------------------------------------------------------------------
INSERT INTO `app_deletion_audit`
  (`id`,`task_no`,`object_kind`,`object_key`,`file_fingerprint`,`deleted_at`,`delete_mode`,`operator`,`audit_hash`,`created_at`)
VALUES
  (6001,'CTDEMO0001','INPUT','cloud/tmp/CTDEMO0001.jpg',SHA2('CTDEMO0001',256),NOW(),'AUTO','system',SHA2('del-CTDEMO0001',256),NOW()),
  (6002,'CTDEMO0003','INPUT','cloud/tmp/CTDEMO0003.jpg',SHA2('CTDEMO0003',256),NOW(),'AUTO','system',SHA2('del-CTDEMO0003',256),NOW()),
  (6003,'CTDEMO0005','INPUT','cloud/tmp/CTDEMO0005.jpg',SHA2('CTDEMO0005',256),NOW(),'AUTO','system',SHA2('del-CTDEMO0005',256),NOW()),
  (6004,'CTDEMO0007','INPUT','cloud/tmp/CTDEMO0007.jpg',SHA2('CTDEMO0007',256),DATE_SUB(NOW(),INTERVAL 1 DAY),'AUTO','system',SHA2('del-CTDEMO0007',256),DATE_SUB(NOW(),INTERVAL 1 DAY)),
  (6005,'CTDEMO0008','INPUT','cloud/tmp/CTDEMO0008.jpg',SHA2('CTDEMO0008',256),DATE_SUB(NOW(),INTERVAL 1 DAY),'AUTO','system',SHA2('del-CTDEMO0008',256),DATE_SUB(NOW(),INTERVAL 1 DAY)),
  (6006,'CTDEMO0009','INPUT','cloud/tmp/CTDEMO0009.jpg',SHA2('CTDEMO0009',256),DATE_SUB(NOW(),INTERVAL 1 DAY),'AUTO','system',SHA2('del-CTDEMO0009',256),DATE_SUB(NOW(),INTERVAL 1 DAY)),
  (6007,'CTDEMO0010','INPUT','cloud/tmp/CTDEMO0010.jpg',SHA2('CTDEMO0010',256),DATE_SUB(NOW(),INTERVAL 2 DAY),'AUTO','system',SHA2('del-CTDEMO0010',256),DATE_SUB(NOW(),INTERVAL 2 DAY)),
  (6008,'CTDEMO0011','INPUT','cloud/tmp/CTDEMO0011.jpg',SHA2('CTDEMO0011',256),DATE_SUB(NOW(),INTERVAL 2 DAY),'AUTO','system',SHA2('del-CTDEMO0011',256),DATE_SUB(NOW(),INTERVAL 2 DAY))
ON DUPLICATE KEY UPDATE `deleted_at`=VALUES(`deleted_at`),`audit_hash`=VALUES(`audit_hash`);

-- ---------------------------------------------------------------------
-- 8. 额度流水（注册赠送 / 会员发放 / 任务扣减 / 退款回退 / 后台调整）
-- ---------------------------------------------------------------------
INSERT INTO `app_quota_flow`
  (`id`,`biz_no`,`user_id`,`change_type`,`delta`,`balance_after`,`task_no`,`order_no`,`operator`,`remark`,`created_at`)
VALUES
  (7001,'QL-DEMO-1001',1001,7,20,20,NULL,'APDEMO0001','F-SRV-05','月卡权益入账',DATE_SUB(NOW(),INTERVAL 1 DAY)),
  (7002,'QL-DEMO-1002',1002,1,5,5,NULL,NULL,'system','注册赠送 5 次云增强',DATE_SUB(NOW(),INTERVAL 8 DAY)),
  (7003,'QL-DEMO-1003',1004,7,60,60,NULL,'APDEMO0004','F-SRV-05','季卡权益入账',DATE_SUB(NOW(),INTERVAL 6 DAY)),
  (7004,'QL-DEMO-1004',1007,2,-1,4,'CTDEMO0004',NULL,'system','风格化任务扣减',DATE_SUB(NOW(),INTERVAL 2 HOUR)),
  (7005,'QL-DEMO-1005',1009,7,60,60,NULL,'APDEMO0009','F-SRV-05','季卡权益入账',DATE_SUB(NOW(),INTERVAL 13 DAY)),
  (7006,'QL-DEMO-1006',1006,7,240,240,NULL,'APDEMO0006','F-SRV-05','年卡权益入账',DATE_SUB(NOW(),INTERVAL 12 DAY)),
  (7007,'QL-DEMO-1007',1003,7,240,240,NULL,'APDEMO0003','F-SRV-05','年卡权益入账',DATE_SUB(NOW(),INTERVAL 7 DAY)),
  (7008,'QL-DEMO-1008',1001,2,-1,12,'CTDEMO0001',NULL,'system','超分增强任务扣减',NOW()),
  (7009,'QL-DEMO-1009',1004,2,-1,5,'CTDEMO0003',NULL,'system','背景替换任务扣减',NOW()),
  (7010,'QL-DEMO-1010',1009,2,-1,8,'CTDEMO0005',NULL,'system','超分增强任务扣减',NOW()),
  (7011,'QL-DEMO-1011',1006,2,-1,22,'CTDEMO0006',NULL,'system','智能编排任务冻结',NOW()),
  (7012,'QL-DEMO-1012',1003,2,-1,0,'CTDEMO0007',NULL,'system','背景替换任务扣减',DATE_SUB(NOW(),INTERVAL 1 DAY)),
  (7013,'QL-DEMO-1013',1004,2,-1,6,'CTDEMO0008',NULL,'system','超分增强任务扣减',DATE_SUB(NOW(),INTERVAL 1 DAY)),
  (7014,'QL-DEMO-1014',1006,2,-1,23,'CTDEMO0009',NULL,'system','风格化任务扣减',DATE_SUB(NOW(),INTERVAL 1 DAY)),
  (7015,'QL-DEMO-1015',1009,2,-1,9,'CTDEMO0010',NULL,'system','背景替换任务扣减',DATE_SUB(NOW(),INTERVAL 2 DAY)),
  (7016,'QL-DEMO-1016',1001,2,-1,13,'CTDEMO0011',NULL,'system','超分增强任务扣减',DATE_SUB(NOW(),INTERVAL 2 DAY)),
  (7017,'QL-DEMO-1017',1009,6,49,49,'','APDEMO0009','F-SRV-05','退款回退：重复扣款',DATE_SUB(NOW(),INTERVAL 2 DAY)),
  (7018,'QL-DEMO-1018',1004,6,10,10,'','APDEMO0016','F-SRV-05','退款回退：误购单次包',DATE_SUB(NOW(),INTERVAL 4 DAY)),
  (7019,'QL-DEMO-1019',1001,4,2,14,NULL,NULL,'admin','客服补偿：任务失败 +2',DATE_SUB(NOW(),INTERVAL 3 DAY)),
  (7020,'QL-DEMO-1020',1002,2,-1,3,'CTDEMO0012',NULL,'system','背景替换任务扣减（失败待回滚）',DATE_SUB(NOW(),INTERVAL 3 DAY)),
  (7021,'QL-DEMO-1021',1005,1,5,5,NULL,NULL,'system','注册赠送 5 次云增强',DATE_SUB(NOW(),INTERVAL 5 DAY)),
  (7022,'QL-DEMO-1022',1005,2,-1,1,NULL,NULL,'system','证件照生成扣减',DATE_SUB(NOW(),INTERVAL 5 DAY)),
  (7023,'QL-DEMO-1023',1010,1,5,5,NULL,NULL,'system','注册赠送 5 次云增强',DATE_SUB(NOW(),INTERVAL 3 DAY)),
  (7024,'QL-DEMO-1024',1010,5,5,10,NULL,NULL,'system','节日活动赠送 5 次',DATE_SUB(NOW(),INTERVAL 3 DAY)),
  (7025,'QL-DEMO-1025',1011,1,5,5,NULL,NULL,'system','注册赠送 5 次云增强',NOW()),
  (7026,'QL-DEMO-1026',1012,1,5,5,NULL,NULL,'system','注册赠送 5 次云增强',DATE_SUB(NOW(),INTERVAL 1 DAY)),
  (7027,'QL-DEMO-1027',1008,1,5,5,NULL,NULL,'system','注册赠送 5 次云增强',DATE_SUB(NOW(),INTERVAL 4 DAY)),
  (7028,'QL-DEMO-1028',1008,2,-5,0,NULL,NULL,'system','违规任务回收额度',DATE_SUB(NOW(),INTERVAL 4 DAY))
ON DUPLICATE KEY UPDATE `delta`=VALUES(`delta`),`balance_after`=VALUES(`balance_after`),
  `remark`=VALUES(`remark`),`created_at`=VALUES(`created_at`);

-- ---------------------------------------------------------------------
-- 9. 协议与肖像权签署记录（供用户详情抽屉）
-- ---------------------------------------------------------------------
INSERT INTO `app_user_consent`
  (`id`,`user_id`,`agreement_code`,`agreement_version`,`status`,`signed_at`,`device_id`,`sign_hash`,
   `client_ip`,`revoked_at`,`revoke_reason`,`created_at`,`updated_at`)
VALUES
  (8001,1001,'PORTRAIT','V3.4',1,DATE_SUB(NOW(),INTERVAL 9 DAY),'DEV-DEMO-1001',SHA2('consent-1001-P',256),'127.0.0.1',NULL,NULL,DATE_SUB(NOW(),INTERVAL 9 DAY),NOW()),
  (8002,1001,'PRIVACY','V3.4',1,DATE_SUB(NOW(),INTERVAL 9 DAY),'DEV-DEMO-1001',SHA2('consent-1001-V',256),'127.0.0.1',NULL,NULL,DATE_SUB(NOW(),INTERVAL 9 DAY),NOW()),
  (8003,1003,'PORTRAIT','V3.4',1,DATE_SUB(NOW(),INTERVAL 7 DAY),'DEV-DEMO-1003',SHA2('consent-1003-P',256),'127.0.0.1',NULL,NULL,DATE_SUB(NOW(),INTERVAL 7 DAY),NOW()),
  (8004,1004,'PORTRAIT','V3.4',1,DATE_SUB(NOW(),INTERVAL 6 DAY),'DEV-DEMO-1004',SHA2('consent-1004-P',256),'127.0.0.1',NULL,NULL,DATE_SUB(NOW(),INTERVAL 6 DAY),NOW()),
  (8005,1004,'PRIVACY','V3.4',0,DATE_SUB(NOW(),INTERVAL 6 DAY),'DEV-DEMO-1004',SHA2('consent-1004-V',256),'127.0.0.1',DATE_SUB(NOW(),INTERVAL 1 DAY),'用户撤回隐私授权',DATE_SUB(NOW(),INTERVAL 6 DAY),NOW()),
  (8006,1006,'PORTRAIT','V3.4',1,DATE_SUB(NOW(),INTERVAL 12 DAY),'DEV-DEMO-1006',SHA2('consent-1006-P',256),'127.0.0.1',NULL,NULL,DATE_SUB(NOW(),INTERVAL 12 DAY),NOW()),
  (8007,1006,'SERVICE','V3.4',1,DATE_SUB(NOW(),INTERVAL 12 DAY),'DEV-DEMO-1006',SHA2('consent-1006-S',256),'127.0.0.1',NULL,NULL,DATE_SUB(NOW(),INTERVAL 12 DAY),NOW()),
  (8008,1007,'PORTRAIT','V3.4',1,DATE_SUB(NOW(),INTERVAL 10 DAY),'DEV-DEMO-1007',SHA2('consent-1007-P',256),'127.0.0.1',NULL,NULL,DATE_SUB(NOW(),INTERVAL 10 DAY),NOW()),
  (8009,1009,'PORTRAIT','V3.4',1,DATE_SUB(NOW(),INTERVAL 13 DAY),'DEV-DEMO-1009',SHA2('consent-1009-P',256),'127.0.0.1',NULL,NULL,DATE_SUB(NOW(),INTERVAL 13 DAY),NOW()),
  (8010,1002,'PRIVACY','V3.4',1,DATE_SUB(NOW(),INTERVAL 8 DAY),'DEV-DEMO-1002',SHA2('consent-1002-V',256),'127.0.0.1',NULL,NULL,DATE_SUB(NOW(),INTERVAL 8 DAY),NOW())
ON DUPLICATE KEY UPDATE `status`=VALUES(`status`),`revoked_at`=VALUES(`revoked_at`),
  `revoke_reason`=VALUES(`revoke_reason`),`updated_at`=NOW();

-- ---------------------------------------------------------------------
-- 10. 每日汇总（看板备用缓存；管理端优先从明细表实时聚合）
-- ---------------------------------------------------------------------
INSERT INTO `app_daily_stat`
  (`stat_date`,`new_user_count`,`cloud_task_count`,`cloud_success_cnt`,`cloud_fail_cnt`,`up_count`,
   `deletion_count`,`order_amount`,`refund_amount`,`updated_at`)
VALUES
  (DATE_SUB(CURDATE(),INTERVAL 13 DAY),1,2,2,0,2,2,68.00,0.00,NOW()),
  (DATE_SUB(CURDATE(),INTERVAL 12 DAY),1,3,3,0,3,3,149.00,0.00,NOW()),
  (DATE_SUB(CURDATE(),INTERVAL 11 DAY),0,2,2,0,2,2,49.00,0.00,NOW()),
  (DATE_SUB(CURDATE(),INTERVAL 10 DAY),1,3,2,1,3,2,19.00,0.00,NOW()),
  (DATE_SUB(CURDATE(),INTERVAL 9 DAY),1,2,2,0,2,2,9.90,0.00,NOW()),
  (DATE_SUB(CURDATE(),INTERVAL 8 DAY),1,2,1,1,2,1,19.00,0.00,NOW()),
  (DATE_SUB(CURDATE(),INTERVAL 7 DAY),1,3,3,0,3,3,149.00,0.00,NOW()),
  (DATE_SUB(CURDATE(),INTERVAL 6 DAY),1,2,2,0,2,2,49.00,0.00,NOW()),
  (DATE_SUB(CURDATE(),INTERVAL 5 DAY),0,2,2,0,2,2,9.90,0.00,NOW()),
  (DATE_SUB(CURDATE(),INTERVAL 4 DAY),1,2,1,1,2,1,19.00,9.90,NOW()),
  (DATE_SUB(CURDATE(),INTERVAL 3 DAY),1,2,2,0,2,2,9.90,0.00,NOW()),
  (DATE_SUB(CURDATE(),INTERVAL 2 DAY),0,2,2,0,2,2,9.90,49.00,NOW()),
  (DATE_SUB(CURDATE(),INTERVAL 1 DAY),1,2,2,0,2,2,9.90,0.00,NOW()),
  (CURDATE(),1,6,4,1,6,3,19.00,0.00,NOW())
ON DUPLICATE KEY UPDATE `new_user_count`=VALUES(`new_user_count`),`cloud_task_count`=VALUES(`cloud_task_count`),
  `cloud_success_cnt`=VALUES(`cloud_success_cnt`),`cloud_fail_cnt`=VALUES(`cloud_fail_cnt`),
  `up_count`=VALUES(`up_count`),`deletion_count`=VALUES(`deletion_count`),
  `order_amount`=VALUES(`order_amount`),`refund_amount`=VALUES(`refund_amount`),`updated_at`=NOW();
