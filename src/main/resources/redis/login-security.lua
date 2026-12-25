-- Only opaque account labels and masked source labels are retained. Never gate a login here.
local bucket, locks, failures, notified, pending = unpack(KEYS)
local action, account, source, threshold = unpack(ARGV)
local now = tonumber(redis.call('TIME')[1])
if action == 'reset' then
    redis.call('ZREM', locks, account)
    return 0
end
local function count(field)
    redis.call('HINCRBY', bucket, field, 1)
end
count(action)
if action == 'success' then redis.call('ZREM', locks, account) end
if action == 'locked' then
    redis.call('ZREMRANGEBYSCORE', locks, '-inf', now)
    redis.call('ZADD', locks, now+900, account)
    redis.call('ZREMRANGEBYRANK', locks, 0, -1001)
    redis.call('EXPIRE', locks, 900)
end
if action == 'failure' or action == 'locked' or action == 'ipLimit' or action == 'accountLimit' then
    local field = action .. '|' .. account .. '|' .. source
    if redis.call('HLEN', bucket) < 2000 or redis.call('HEXISTS',bucket,field)==1 then
        count(field)
    else
        count('overflow')
    end
end
redis.call('EXPIRE',bucket,86400)
if action == 'failure' or action == 'locked' then
    redis.call('ZREMRANGEBYSCORE', failures, '-inf', now-300)
    redis.call('ZADD', failures, now, ARGV[5])
    redis.call('ZREMRANGEBYRANK', failures, 0, -tonumber(threshold)-1)
    redis.call('EXPIRE',failures,300)
    if redis.call('ZCARD', failures) >= tonumber(threshold)
        and redis.call('SET', notified, '1', 'EX', 900, 'NX') then
        redis.call('SET', pending, ARGV[5], 'EX', 86400, 'NX')
        count('alerts')
        return 1
    end
end
return 0
