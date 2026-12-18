-- 刷新两个种子阿姨的窗口：次日起 7 天，UTC 01:00–10:00（Asia/Shanghai 09:00–18:00），
-- 并把 schedule_version 各 +1；与参考项目 V901 同形，窗口约 7 天后过期，届时新增版本刷新。
DELETE w
FROM t_cleaner_window AS w
JOIN t_user AS u ON u.id = w.cleaner_id
WHERE u.login_name IN ('cleaner1', 'cleaner2');

INSERT INTO t_cleaner_window (cleaner_id, window_start, window_end, created_at, updated_at)
SELECT c.user_id,
       DATE(DATE_ADD(UTC_TIMESTAMP(), INTERVAL d.n DAY)) + INTERVAL 1  HOUR,
       DATE(DATE_ADD(UTC_TIMESTAMP(), INTERVAL d.n DAY)) + INTERVAL 10 HOUR,
       UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)
FROM t_cleaner AS c
JOIN t_user AS u ON u.id = c.user_id
CROSS JOIN (
  SELECT 1 AS n UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4
  UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7
) AS d
WHERE u.login_name IN ('cleaner1', 'cleaner2');

UPDATE t_cleaner
SET schedule_version = schedule_version + 1, updated_at = UTC_TIMESTAMP(3)
WHERE user_id IN (SELECT id FROM t_user WHERE login_name IN ('cleaner1', 'cleaner2'));
