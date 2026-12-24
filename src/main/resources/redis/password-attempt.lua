-- The first three sets hold failed or in-flight checks. The last two hold all admitted attempts.
-- Only remove this request's reservation. Other attempts on the same network remain independent.
local id = ARGV[2]
if ARGV[1] == 'release' then
    for i = 1, 3 do redis.call('ZREM', KEYS[i], id) end
    return {0, 0}
end

local budgets = {
    {5, 300},  -- IP and account
    {10, 900}, -- account, across IPs
    {20, 300}, -- source, across accounts
    {5, 60},   -- all password requests for the account
    {30, 60}   -- all password requests from the source
}
local time = redis.call('TIME')
local now = time[1] * 1000 + math.floor(time[2] / 1000)
local wait, reason = 0, 0
for i, key in ipairs(KEYS) do
    local limit, window = budgets[i][1], budgets[i][2] * 1000
    redis.call('ZREMRANGEBYSCORE', key, '-inf', now - window)
    local count = redis.call('ZCARD', key)
    if count >= limit then
        local entry = redis.call('ZRANGE', key, count - limit, count - limit, 'WITHSCORES')
        local retry = tonumber(entry[2]) + window - now
        if retry > wait then wait, reason = retry, i end
    end
end
-- Rejections never charge another bucket or extend the cooldown.
if wait > 0 then return {math.ceil(wait / 1000), reason} end

for i, key in ipairs(KEYS) do
    redis.call('ZADD', key, now, id)
    redis.call('EXPIRE', key, budgets[i][2])
end
return {0, 0}
