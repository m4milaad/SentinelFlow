-- Checks one or more limits in one step and charges them together, or charges none of them.
--
-- KEYS[i]: where limit i is stored
-- ARGV[1]: tokens
-- ARGV[2]: 1 = charge the limits when allowed, 0 = only look
-- ARGV[3]: when to allow. 1 = every limit has room, 2 = any limit, 3 = limits with at least half of the weight
-- then five per limit: algorithm (see below), capacity, tokens per second, window in ms, weight
--
-- Returns {allowed, then five per limit: has room, free before, free after,
--          ms until it has room (-1 = never), ms until it is unused again}
--
-- A refused check writes nothing, which keeps refusals cheap. Redis' own clock is used, so instances
-- whose clocks differ still agree.

local TOKEN_BUCKET, SLIDING_WINDOW, FIXED_WINDOW = 1, 2, 3 -- 4 is the leaky bucket
local EVERY, ANY = 1, 2
local SLICES = 60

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

local function thousandths(tokens)
    return math.floor(tokens * 1000 + 0.5)
end

local function read(limit)
    if limit.algorithm == SLIDING_WINDOW then
        -- Fields head..tail-1 hold the tokens per slice, with the time of the newest. A slice is a 60th of the window,
        -- so there are never more than about 60 of them. It leaves as a whole with its newest token, so the
        -- limit is never exceeded. 'used' is their sum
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
        if limit.head < limit.tail then
            limit.newest, limit.newest_tokens = entry(limit, limit.tail - 1)
        end
        limit.free, limit.since = limit.capacity - used, now
    elseif limit.algorithm == FIXED_WINDOW then
        local saved = redis.call('HMGET', limit.key, 'count', 'window_start')
        limit.since = math.floor(now / limit.window) * limit.window
        local count = 0
        -- Only move forward: after a failover to a Redis whose clock is behind, the window stays closed
        if tonumber(saved[2] or -1) >= limit.since then
            count = tonumber(saved[1])
            -- Otherwise it is from a shorter window, before the limit was changed
            if tonumber(saved[2]) > now then
                limit.since = tonumber(saved[2])
            end
        end
        limit.free = limit.capacity - count
    else
        -- The token bucket saves the free tokens, the leaky bucket the used ones. Both drain at a steady rate, counted
        -- in thousandths of a token as in SteadyRate.java: every millisecond gives back a whole number of them
        local used
        if limit.algorithm == TOKEN_BUCKET then
            local saved = redis.call('HMGET', limit.key, 'tokens', 'last_refill')
            used, limit.since = limit.capacity - tonumber(saved[1] or limit.capacity), tonumber(saved[2] or now)
        else
            local saved = redis.call('HMGET', limit.key, 'level', 'last_leak_time')
            used, limit.since = tonumber(saved[1] or 0), tonumber(saved[2] or now)
        end
        limit.free = (limit.capacity * 1000
            - math.max(0, thousandths(used) - math.max(0, now - limit.since) * limit.rate)) / 1000
    end
    limit.before = limit.free
    limit.has_room = tokens > 0 and limit.free >= tokens
end

-- Counters leave Redis some time after the window, in case a failover sets the clock back
local function keep(limit)
    redis.call('PEXPIRE', limit.key, math.min(limit.window * 2, limit.window + 60000))
end

local function take(limit)
    limit.free = limit.free - tokens
    if limit.algorithm == SLIDING_WINDOW then
        local index, count = limit.tail, tokens
        -- Not equal but at most: a clock that was set back must not open new slices
        if limit.newest and math.floor(now * SLICES / limit.window) <= math.floor(limit.newest * SLICES / limit.window) then
            index, count = limit.tail - 1, limit.newest_tokens + tokens
        end
        limit.newest = math.max(limit.newest or now, now)
        redis.call('HSET', limit.key, index, string.format('%.0f:%.0f', limit.newest, count),
            'head', limit.head, 'tail', index + 1, 'used', limit.capacity - limit.free)
        keep(limit)
    elseif limit.algorithm == FIXED_WINDOW then
        redis.call('HSET', limit.key, 'count', limit.capacity - limit.free, 'window_start', limit.since)
        keep(limit)
    else
        limit.since = math.max(limit.since, now)
        limit.free = thousandths(limit.free) / 1000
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

-- Nothing drains while the clock is behind the last charge of a bucket
local function paused(limit)
    return math.max(0, limit.since - now)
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
    return limit.rate > 0 and paused(limit) + math.ceil((tokens * 1000 - thousandths(limit.free)) / limit.rate) or -1
end

local function until_unused(limit)
    if limit.free >= limit.capacity then
        return 0
    elseif limit.algorithm == FIXED_WINDOW then
        return limit.since + limit.window - now
    elseif limit.algorithm == SLIDING_WINDOW then
        return limit.newest and limit.newest + limit.window - now or limit.window
    end
    return limit.rate > 0 and paused(limit) + math.ceil((limit.capacity * 1000 - thousandths(limit.free)) / limit.rate) or -1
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
        until_unused(limit)
    }) do
        result[#result + 1] = value
    end
end
return result
