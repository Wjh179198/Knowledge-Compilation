-- 可选维护脚本。暂停关注写入后按关系重算 MySQL 计数，不发送 Kafka 消息。
UPDATE user_stats AS stats
LEFT JOIN (SELECT followee_id, COUNT(*) AS total FROM user_follow GROUP BY followee_id) AS fans
    ON fans.followee_id = stats.user_id
LEFT JOIN (SELECT follower_id, COUNT(*) AS total FROM user_follow GROUP BY follower_id) AS outgoing
    ON outgoing.follower_id = stats.user_id
SET stats.follower_count = COALESCE(fans.total, 0),
    stats.following_count = COALESCE(outgoing.total, 0);
