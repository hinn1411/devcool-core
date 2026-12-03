-- P4-T10. KEYS[1] presence:{u}:conns (connId -> expiry ms). ARGV: connId.
-- Returns {1 if this call removed the conn and no live conn is left, earliest live expiry ms or -1}.
local t = redis.call('TIME')
local now = tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)
local removed = redis.call('ZREM', KEYS[1], ARGV[1])
redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', now)
local first = redis.call('ZRANGE', KEYS[1], 0, 0, 'WITHSCORES')
if #first == 0 then
  return {removed, -1}
end
return {0, tonumber(first[2])}
