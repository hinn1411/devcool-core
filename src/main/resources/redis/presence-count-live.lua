-- Count a user's live connections. Read-only.
-- KEYS[1] conns_key  ZSET connId -> expiry ms

local seconds, micros = unpack(redis.call('TIME'))
local now = tonumber(seconds) * 1000 + math.floor(tonumber(micros) / 1000)

-- '(' = exclusive: an expiry equal to now is dead, as in the write scripts.
return redis.call('ZCOUNT', KEYS[1], '(' .. now, '+inf')
