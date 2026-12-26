-- 在 MySQL 中生成 Redis 命令。会话时区应与文章服务写入 published_at 时一致。
-- 使用 mysql -N -B --raw 导出，核对后交给 redis-cli 执行。仅追加，不删除现有成员。
SELECT CONCAT('ZADD article:verified:', a.author_id, ' ',
              CAST(UNIX_TIMESTAMP(a.published_at) * 1000 AS UNSIGNED), ' ',
              LPAD(a.id, 19, '0'))
FROM article a
JOIN user_account u ON u.id = a.author_id
WHERE u.is_verified = 1;

-- 仅在需要初始化历史关注关系时执行此段。避免与关注、取关操作并发回填。
SELECT CONCAT('SADD user:follow:verified:', f.follower_id, ' ', f.followee_id)
FROM user_follow f
JOIN user_account u ON u.id = f.followee_id
WHERE u.is_verified = 1;
