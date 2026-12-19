-- KEYS[1]: 当前用户的关注集合 key
-- ARGV[1]: 被关注用户 ID
return redis.call('SADD', KEYS[1], ARGV[1])
