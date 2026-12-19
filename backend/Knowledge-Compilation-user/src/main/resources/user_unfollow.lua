-- KEYS[1]: 当前用户的关注集合 key
-- ARGV[1]: 被取关用户 ID
-- 成功移除返回 1，集合或成员不存在返回 0
return redis.call('SREM', KEYS[1], ARGV[1])
