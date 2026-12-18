-- 1. 账号：两个雇主 / 两个阿姨 / 一个运营
INSERT INTO t_user (login_name, password_hash, role, enabled, created_at, updated_at) VALUES
  ('employer1', '${seedPasswordHash}', 'EMPLOYER', 1, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
  ('employer2', '${seedPasswordHash}', 'EMPLOYER', 1, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
  ('cleaner1',  '${seedPasswordHash}', 'CLEANER',  1, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
  ('cleaner2',  '${seedPasswordHash}', 'CLEANER',  1, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
  ('admin1',    '${seedPasswordHash}', 'ADMIN',    1, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3));

-- 2. 阿姨资源行：种子阿姨默认已通过健康证审核（APPROVED），健康证 180 / 365 天后到期
INSERT INTO t_cleaner (user_id, display_name, enabled, commute_minutes, schedule_version,
                       qualification_status, health_cert_valid_until, qualification_reviewed_at,
                       created_at, updated_at) VALUES
  ((SELECT id FROM t_user WHERE login_name = 'cleaner1'), '保洁 王阿姨', 1, 30, 1, 'APPROVED',
   DATE(DATE_ADD(UTC_TIMESTAMP(), INTERVAL 180 DAY)), UTC_TIMESTAMP(3), UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
  ((SELECT id FROM t_user WHERE login_name = 'cleaner2'), '保洁 李阿姨', 1, 30, 1, 'APPROVED',
   DATE(DATE_ADD(UTC_TIMESTAMP(), INTERVAL 365 DAY)), UTC_TIMESTAMP(3), UTC_TIMESTAMP(3), UTC_TIMESTAMP(3));

-- 3. 种子证书：仅用于展示资质审核列表（file_path 为占位，无真实文件，下载返回 404；
--    演示真实上传请用 cleaner 账号上传后再由 admin1 审核）
INSERT INTO t_cleaner_certificate
  (cleaner_id, cert_type, cert_no, issuing_authority, valid_from, valid_until,
   file_path, file_name, content_type, size_bytes, file_hash, review_status,
   reviewed_by, reviewed_at, reject_reason, row_version, created_at, updated_at) VALUES
  ((SELECT id FROM t_user WHERE login_name = 'cleaner1'), 'HEALTH_CERT', 'SEED-HC-CLEANER1', '演示卫生服务中心',
   DATE(UTC_TIMESTAMP()), DATE(DATE_ADD(UTC_TIMESTAMP(), INTERVAL 180 DAY)),
   'seed/health-cert-cleaner1.pdf', 'health-cert-cleaner1.pdf', 'application/pdf', 1,
   SHA2('seed-health-cert-cleaner1', 256), 'APPROVED',
   (SELECT id FROM t_user WHERE login_name = 'admin1'), UTC_TIMESTAMP(3), NULL, 1, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
  ((SELECT id FROM t_user WHERE login_name = 'cleaner2'), 'HEALTH_CERT', 'SEED-HC-CLEANER2', '演示卫生服务中心',
   DATE(UTC_TIMESTAMP()), DATE(DATE_ADD(UTC_TIMESTAMP(), INTERVAL 365 DAY)),
   'seed/health-cert-cleaner2.pdf', 'health-cert-cleaner2.pdf', 'application/pdf', 1,
   SHA2('seed-health-cert-cleaner2', 256), 'APPROVED',
   (SELECT id FROM t_user WHERE login_name = 'admin1'), UTC_TIMESTAMP(3), NULL, 1, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3));

-- 4. 工作窗口：运行日「次日起 7 天」，每天 Asia/Shanghai 09:00–18:00 → UTC 01:00–10:00
INSERT INTO t_cleaner_window (cleaner_id, window_start, window_end, created_at, updated_at)
SELECT c.user_id,
       DATE(DATE_ADD(UTC_TIMESTAMP(), INTERVAL d.n DAY)) + INTERVAL 1 HOUR,
       DATE(DATE_ADD(UTC_TIMESTAMP(), INTERVAL d.n DAY)) + INTERVAL 10 HOUR,
       UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)
FROM t_cleaner AS c
CROSS JOIN (
  SELECT 1 AS n UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4
  UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7
) AS d;

-- 5. 房屋：每个雇主 1 套
INSERT INTO t_house (employer_id, label, layout, area_sqm, address, row_version, created_at, updated_at) VALUES
  ((SELECT id FROM t_user WHERE login_name = 'employer1'), '自住房', '2室1厅', 89.50, '云栖花园 2 栋 1203 室', 1, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
  ((SELECT id FROM t_user WHERE login_name = 'employer2'), '出租房', '1室1厅', 45.00, '滨江公寓 5 号楼 602 室', 1, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3));

-- 6. 保洁项目（价格/工时为演示值）
INSERT INTO t_service_item (code, name, description, pricing_mode, currency, enabled, version, created_at, updated_at) VALUES
  ('DAILY_CLEAN',   '日常保洁',       '基础居家清洁：除尘、拖地、台面与卫生间基础清洁', 'AREA_TIER', 'CNY', 1, 1, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
  ('DEEP_CLEAN',    '深度保洁',       '全屋深度清洁，含厨房油污、卫生间水垢与卫生死角',  'AREA_TIER', 'CNY', 1, 1, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
  ('KITCHEN_DEEP',  '厨房深度清洁',   '油烟机、灶台、瓷砖与橱柜表面去油',              'FIXED',     'CNY', 1, 1, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
  ('BATHROOM_DEEP', '卫生间深度清洁', '马桶、淋浴区、瓷砖除垢与消毒',                  'FIXED',     'CNY', 1, 1, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
  ('WINDOW_CLEAN',  '玻璃窗清洁',     '室内侧玻璃与窗框清洁（停用样本）',              'FIXED',     'CNY', 0, 1, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3));

-- 7. 面积阶梯价（AREA_TIER：左闭右开连续覆盖 [0, +∞)；FIXED：单档 min=0 max=NULL）
INSERT INTO t_service_item_tier (item_id, tier_no, min_area_sqm, max_area_sqm, price, duration_minutes, created_at, updated_at) VALUES
  ((SELECT id FROM t_service_item WHERE code = 'DAILY_CLEAN'), 1,   0.00,  60.00, 128.00, 120, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
  ((SELECT id FROM t_service_item WHERE code = 'DAILY_CLEAN'), 2,  60.00,  90.00, 168.00, 150, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
  ((SELECT id FROM t_service_item WHERE code = 'DAILY_CLEAN'), 3,  90.00, 120.00, 208.00, 180, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
  ((SELECT id FROM t_service_item WHERE code = 'DAILY_CLEAN'), 4, 120.00,   NULL, 258.00, 210, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
  ((SELECT id FROM t_service_item WHERE code = 'DEEP_CLEAN'), 1,   0.00,  60.00, 328.00, 240, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
  ((SELECT id FROM t_service_item WHERE code = 'DEEP_CLEAN'), 2,  60.00,  90.00, 428.00, 300, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
  ((SELECT id FROM t_service_item WHERE code = 'DEEP_CLEAN'), 3,  90.00, 120.00, 528.00, 360, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
  ((SELECT id FROM t_service_item WHERE code = 'DEEP_CLEAN'), 4, 120.00,   NULL, 668.00, 420, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
  ((SELECT id FROM t_service_item WHERE code = 'KITCHEN_DEEP'),  1, 0.00, NULL, 168.00,  90, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
  ((SELECT id FROM t_service_item WHERE code = 'BATHROOM_DEEP'), 1, 0.00, NULL, 158.00,  80, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
  ((SELECT id FROM t_service_item WHERE code = 'WINDOW_CLEAN'),  1, 0.00, NULL, 138.00,  60, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3));
