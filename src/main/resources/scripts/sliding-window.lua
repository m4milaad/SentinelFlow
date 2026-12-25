-- Redis Lua script for atomic sliding window operations
-- One hash holds a log of accepted requests: fields head..tail-1 are "timestamp:tokens",
-- 'used' is their sum. Expired entries are dropped from the head.
-- KEYS[1]: window key
-- ARGV[1]: capacity (max tokens per window)
-- ARGV[2]: window duration in milliseconds
-- ARGV[3]: tokens to consume (0 only reads the state)
-- ARGV[4]: current time in milliseconds

local key = KEYS[1]
local capacity = tonumber(ARGV[1])
local window = tonumber(ARGV[2])
local tokens = tonumber(ARGV[3])
local now = tonumber(ARGV[4])

local data = redis.call('HMGET', key, 'head', 'tail', 'used')
local head = tonumber(data[1] or 0)
local tail = tonumber(data[2] or 0)
local used = tonumber(data[3] or 0)

local first = head
while head < tail do
    local timestamp, count = string.match(redis.call('HGET', key, head), '(%d+):(%d+)')
    if tonumber(timestamp) >= now - window then
        break
    end
    used = used - tonumber(count)
    redis.call('HDEL', key, head)
    head = head + 1
end

local success = 0
if tokens > 0 and used + tokens <= capacity then
    redis.call('HSET', key, tail, string.format('%.0f:%.0f', now, tokens))
    tail = tail + 1
    used = used + tokens
    success = 1
end

if success == 1 or head > first then
    redis.call('HSET', key, 'head', head, 'tail', tail, 'used', used)
    redis.call('PEXPIRE', key, window * 2)
end

-- Return result: {success, remaining_tokens}
return {success, math.max(0, capacity - used)}
