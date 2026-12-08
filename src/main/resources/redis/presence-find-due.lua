-- Due users by Valkey time, oldest first. Read-only.
-- KEYS[1] due_key  ARGV[1] limit
-- Returns {{userId, dueAtMs}, ...}; userId stays a string: Lua numbers are doubles

local seconds, micros = unpack(redis.call('TIME'))
local now = tonumber(seconds) * 1000 + math.floor(tonumber(micros) / 1000)

local flat = redis.call('ZRANGEBYSCORE', KEYS[1], '-inf', now, 'WITHSCORES', 'LIMIT', 0, tonumber(ARGV[1]))
local due = {}
for i = 1, #flat, 2 do
  due[#due + 1] = {flat[i], tonumber(flat[i + 1])}
end
return due
