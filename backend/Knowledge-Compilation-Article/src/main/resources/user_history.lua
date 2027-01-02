-- KEYS[1] 浏览历史Key
-- ARGV[1] 当前时间戳
-- ARGV[2] 文章ID

redis.call('ZADD', KEYS[1], ARGV[1], ARGV[2])
redis.call('ZREMRANGEBYRANK', KEYS[1], 0, -1001)
redis.call('EXPIRE', KEYS[1], 7776000)

return 1