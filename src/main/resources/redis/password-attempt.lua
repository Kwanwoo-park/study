-- KEYS: account failures, account reservations, source failures/reservations, source requests, account lock.
-- Reserve atomically before BCrypt. Only completed failures count towards the account lock.
local action, id = ARGV[1], ARGV[2]
local limit, window, cooldown = 5, 900, 900
local time = redis.call('TIME')
local now = time[1] * 1000 + math.floor(time[2] / 1000)

local function trim(key, seconds)
    redis.call('ZREMRANGEBYSCORE', key, '-inf', now - seconds * 1000)
    return redis.call('ZCARD', key)
end

local function add(key, seconds)
    redis.call('ZADD', key, now, id)
    redis.call('EXPIRE', key, seconds)
end

local function retry(key, count, budget, seconds)
    local entry = redis.call('ZRANGE', key, count - budget, count - budget, 'WITHSCORES')
    return math.ceil((tonumber(entry[2]) + seconds * 1000 - now) / 1000)
end

if action ~= 'reserve' then
    local held = redis.call('ZREM', KEYS[2], id)
    if action ~= 'failure' then redis.call('ZREM', KEYS[3], id) end
    if action == 'release' then return {0, 0} end
    -- A reset or an expired reservation must not finalize an old password check.
    if held == 0 then return {1, 4} end
    if action == 'success' then
        redis.call('DEL', KEYS[1])
        return {0, 0}
    end
    local failures = trim(KEYS[1], window) + 1
    if failures >= limit then
        redis.call('SET', KEYS[5], '1', 'EX', cooldown)
        redis.call('DEL', KEYS[1])
        return {cooldown, 1}
    end
    add(KEYS[1], window)
    return {0, limit - failures}
end

-- Rejected requests never prolong a lock or consume another bucket.
local ttl = redis.call('PTTL', KEYS[5])
if ttl > 0 then return {math.ceil(ttl / 1000), 1} end
local failures = trim(KEYS[1], window)
-- Counts accumulated under the previous policy expire on their original schedule.
if failures >= limit then return {retry(KEYS[1], failures, limit, window), 1} end
if failures + trim(KEYS[2], 60) >= limit then return {1, 4} end
local sourceFailures = trim(KEYS[3], 300)
if sourceFailures >= 20 then return {retry(KEYS[3], sourceFailures, 20, 300), 2} end
local requests = trim(KEYS[4], 60)
if requests >= 30 then return {retry(KEYS[4], requests, 30, 60), 3} end
add(KEYS[2], 60)
add(KEYS[3], 300)
add(KEYS[4], 60)
return {0, 0}
