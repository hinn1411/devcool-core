-- Users whose check time has passed, oldest first. Read-only.
-- KEYS[1] due_key  ZSET userId -> check time ms
-- ARGV[1] limit
-- Returns a flat list {userId, score, userId, score, ...}

local seconds, micros = unpack(redis.call('TIME'))
local now = tonumber(seconds) * 1000 + math.floor(tonumber(micros) / 1000)

return redis.call('ZRANGEBYSCORE', KEYS[1], '-inf', now, 'WITHSCORES', 'LIMIT', 0, tonumber(ARGV[1]))
