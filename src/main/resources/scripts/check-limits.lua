-- Checks one or more limits in one step and charges them together, or charges none of them.
--
-- KEYS[i]: where limit i is stored
-- ARGV[1]: tokens
-- ARGV[2]: 1 = charge the limits when allowed, 0 = only look
-- ARGV[3]: when to allow. 1 = every limit has room, 2 = any limit, 3 = limits with at least half of the weight
-- then five per limit: algorithm (see below), capacity, tokens per second, window in ms, weight
--
-- Returns {allowed, then six per limit: has room, free before, free after,
--          ms until it has room (-1 = never), ms until it is unused again, time of its last change}
--
-- A refused check writes nothing, which keeps refusals cheap. Redis' own clock is used, so instances
-- whose clocks differ still agree.

local TOKEN_BUCKET, SLIDING_WINDOW, FIXED_WINDOW = 1, 2, 3 -- 4 is the leaky bucket
local EVERY, ANY = 1, 2

local tokens = tonumber(ARGV[1])
local charge = tonumber(ARGV[2]) == 1
local rule = tonumber(ARGV[3])
local time = redis.call('TIME')
local now = tonumber(time[1]) * 1000 + math.floor(tonumber(time[2]) / 1000)

-- Entry of a sliding window: "timestamp:tokens"
local function entry(limit, index)
    local timestamp, count = string.match(redis.call('HGET', limit.key, index), '(%d+):(%d+)')
    return tonumber(timestamp), tonumber(count)
end

local function read(limit)
    if limit.algorithm == TOKEN_BUCKET then
        local saved = redis.call('HMGET', limit.key, 'tokens', 'last_refill')
        limit.since = tonumber(saved[2] or now)
        -- Fractions are kept: rounding would lose refills for keys that are checked often
        limit.free = math.min(limit.capacity, tonumber(saved[1] or limit.capacity)
            + math.max(0, now - limit.since) / 1000 * limit.rate)
    elseif limit.algorithm == SLIDING_WINDOW then
        -- A log of the accepted requests in fields head..tail-1. 'used' is their sum
        local saved = redis.call('HMGET', limit.key, 'head', 'tail', 'used')
        limit.head, limit.tail = tonumber(saved[1] or 0), tonumber(saved[2] or 0)
        local used, first = tonumber(saved[3] or 0), limit.head
        while limit.head < limit.tail do
            local timestamp, count = entry(limit, limit.head)
            if timestamp >= now - limit.window then
                break
            end
            redis.call('HDEL', limit.key, limit.head)
            used = used - count
            limit.head = limit.head + 1
        end
        if limit.head > first then
            redis.call('HSET', limit.key, 'head', limit.head, 'used', used)
        end
        limit.free, limit.since = limit.capacity - used, now
    elseif limit.algorithm == FIXED_WINDOW then
        local saved = redis.call('HMGET', limit.key, 'count', 'window_start')
        limit.since = math.floor(now / limit.window) * limit.window
        local count = 0
        -- Only move forward: after a failover to a Redis whose clock is behind, the window stays closed
        if tonumber(saved[2] or -1) >= limit.since then
            count, limit.since = tonumber(saved[1]), tonumber(saved[2])
        end
        limit.free = limit.capacity - count
    else
        local saved = redis.call('HMGET', limit.key, 'level', 'last_leak_time')
        limit.since = tonumber(saved[2] or now)
        limit.free = limit.capacity - math.max(0, tonumber(saved[1] or 0)
            - math.max(0, now - limit.since) / 1000 * limit.rate)
    end
    limit.before = limit.free
    limit.has_room = tokens > 0 and limit.free >= tokens
end

local function take(limit)
    limit.free = limit.free - tokens
    if limit.algorithm == SLIDING_WINDOW then
        redis.call('HSET', limit.key, limit.tail, string.format('%.0f:%.0f', now, tokens),
            'head', limit.head, 'tail', limit.tail + 1, 'used', limit.capacity - limit.free)
        redis.call('PEXPIRE', limit.key, limit.window * 2)
    elseif limit.algorithm == FIXED_WINDOW then
        redis.call('HSET', limit.key, 'count', limit.capacity - limit.free, 'window_start', limit.since)
        redis.call('PEXPIRE', limit.key, limit.window * 2)
    else
        limit.since = math.max(limit.since, now)
        local seconds_to_reset = limit.rate > 0 and math.ceil(limit.capacity / limit.rate) or 0
        if limit.algorithm == TOKEN_BUCKET then
            redis.call('HSET', limit.key, 'tokens', limit.free, 'last_refill', limit.since)
            redis.call('EXPIRE', limit.key, math.max(86400, seconds_to_reset))
        else
            redis.call('HSET', limit.key, 'level', limit.capacity - limit.free, 'last_leak_time', limit.since)
            redis.call('EXPIRE', limit.key, math.max(60, seconds_to_reset + 60))
        end
    end
end

local function until_it_has_room(limit)
    if limit.has_room or tokens <= 0 then
        return 0
    elseif tokens > limit.capacity then
        return -1
    elseif limit.algorithm == FIXED_WINDOW then
        return limit.since + limit.window - now
    elseif limit.algorithm == SLIDING_WINDOW then
        local missing, index = tokens - limit.free, limit.head
        while index < limit.tail do
            local timestamp, count = entry(limit, index)
            missing = missing - count
            if missing <= 0 then
                return timestamp + limit.window - now + 1
            end
            index = index + 1
        end
        return limit.window
    end
    return limit.rate > 0 and math.ceil((tokens - limit.free) / limit.rate * 1000) or -1
end

local function until_unused(limit)
    if limit.free >= limit.capacity then
        return 0
    elseif limit.algorithm == FIXED_WINDOW then
        return limit.since + limit.window - now
    elseif limit.algorithm == SLIDING_WINDOW then
        return limit.window
    end
    return limit.rate > 0 and math.ceil((limit.capacity - limit.free) / limit.rate * 1000) or -1
end

local limits, with_room, weight, weight_with_room = {}, 0, 0, 0
for i, key in ipairs(KEYS) do
    local at = 4 + (i - 1) * 5
    local limit = {
        key = key,
        algorithm = tonumber(ARGV[at]),
        capacity = tonumber(ARGV[at + 1]),
        rate = tonumber(ARGV[at + 2]),
        window = tonumber(ARGV[at + 3])
    }
    read(limit)
    limits[i] = limit
    weight = weight + tonumber(ARGV[at + 4])
    if limit.has_room then
        with_room = with_room + 1
        weight_with_room = weight_with_room + tonumber(ARGV[at + 4])
    end
end

local allowed = with_room > 0
if rule == EVERY then
    allowed = with_room == #limits
elseif rule ~= ANY then
    allowed = allowed and weight_with_room / weight >= 0.5
end

if allowed and charge then
    for _, limit in ipairs(limits) do
        if limit.has_room then
            take(limit)
            if rule == ANY then
                break
            end
        end
    end
end

local result = {allowed and 1 or 0}
for _, limit in ipairs(limits) do
    for _, value in ipairs({
        limit.has_room and 1 or 0,
        math.max(0, math.floor(limit.before)),
        math.max(0, math.floor(limit.free)),
        until_it_has_room(limit),
        until_unused(limit),
        limit.since
    }) do
        result[#result + 1] = value
    end
end
return result
