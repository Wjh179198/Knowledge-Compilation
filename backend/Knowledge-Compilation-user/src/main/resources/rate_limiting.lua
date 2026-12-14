-- KEYS[1] 限流key
-- ARGV[1] 当前时间戳 毫秒
-- ARGV[2] 窗口长度 毫秒
-- ARGV[3] 最大请求数
-- ARGV[4] 本次请求唯一Id

local key = KEYS[1]
local now = tonumber(ARGV[1])
local window = tonumber(ARGV[2])
local max_requests = tonumber(ARGV[3])
local request_id = ARGV[4]

-- 删除窗口之外的请求记录
redis.call(
    'ZREMRANGEBYSCORE',
    key,
    "-inf",
    now - window
)

local count = redis.call(
    'ZCARD',
    key
)

if count < max_requests then
    redis.call(
        'ZADD',
        key,
        now,
        request_id
    )
    return 1
else
    return 0
end

