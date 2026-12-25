-- A list contains the newest accepted timestamps for one policy and identity.
-- Only admit the request when every applicable rolling window has a slot.
local time = redis.call('TIME')
local now = time[1] * 1000 + math.floor(time[2] / 1000)
local function waitFor(key, limit, seconds)
    if limit == 0 then return 0 end
    local oldest = redis.call('LINDEX', key, limit - 1)
    if not oldest then return 0 end
    return tonumber(oldest) + seconds * 1000 - now
end

local wait = 0
for i, key in ipairs(KEYS) do
    local n = (i - 1) * 3
    wait = math.max(wait, waitFor(key, tonumber(ARGV[n + 1]), 1),
        waitFor(key, tonumber(ARGV[n + 2]), tonumber(ARGV[n + 3])))
end
if wait > 0 then return math.ceil(wait / 1000) end
if ARGV[#KEYS * 3 + 1] == 'peek' then return 0 end

for i, key in ipairs(KEYS) do
    local n = (i - 1) * 3
    local capacity = math.max(tonumber(ARGV[n + 1]), tonumber(ARGV[n + 2]))
    redis.call('LPUSH', key, now)
    redis.call('LTRIM', key, 0, capacity - 1)
    redis.call('EXPIRE', key, math.max(1, tonumber(ARGV[n + 3])))
end
return 0
