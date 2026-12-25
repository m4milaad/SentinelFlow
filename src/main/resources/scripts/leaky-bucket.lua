-- Redis Lua script for atomic leaky bucket operations
-- The bucket is a level that rises with every accepted token and drains at the leak rate.
-- KEYS[1]: bucket key
-- ARGV[1]: capacity
-- ARGV[2]: leak rate per second
-- ARGV[3]: tokens to consume (0 only reads the state)
-- ARGV[4]: current time in milliseconds

local bucket_key = KEYS[1]
local capacity = tonumber(ARGV[1])
local leak_rate = tonumber(ARGV[2])
local tokens_to_consume = tonumber(ARGV[3])
local current_time = tonumber(ARGV[4])

if capacity <= 0 or leak_rate <= 0 or tokens_to_consume < 0 then
    return {-1, -1, capacity, leak_rate, current_time, 0}
end

local data = redis.call('HMGET', bucket_key, 'level', 'last_leak_time')
local level = tonumber(data[1] or 0)
local last_leak_time = tonumber(data[2] or current_time)

local elapsed = math.max(0, current_time - last_leak_time)
level = math.max(0, level - elapsed / 1000 * leak_rate)

local success = 0
local estimated_wait = 0
if tokens_to_consume > 0 then
    if level + tokens_to_consume <= capacity then
        level = level + tokens_to_consume
        success = 1
        estimated_wait = math.floor(level / leak_rate * 1000)
    else
        estimated_wait = -1 -- rejected, bucket full
    end
    last_leak_time = math.max(last_leak_time, current_time)
    redis.call('HSET', bucket_key, 'level', level, 'last_leak_time', last_leak_time)
    redis.call('EXPIRE', bucket_key, math.ceil(capacity / leak_rate) + 60)
end

-- Return result: {success, level, capacity, leak_rate, last_leak_time, estimated_wait_ms}
return {success, math.ceil(level), capacity, leak_rate, last_leak_time, estimated_wait}
