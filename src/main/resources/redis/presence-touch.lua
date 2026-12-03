-- P4-T10. KEYS[1] presence:{u}:conns (connId -> expiry ms). ARGV: connId, ttlMs, retentionMs.
-- Returns {1 if the user had no live conn before, earliest live expiry ms}.
local t = redis.call('TIME')
local now = tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)
redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', now)
local live = redis.call('ZCARD', KEYS[1])
redis.call('ZADD', KEYS[1], now + tonumber(ARGV[2]), ARGV[1])
redis.call('PEXPIRE', KEYS[1], ARGV[3])
local first = redis.call('ZRANGE', KEYS[1], 0, 0, 'WITHSCORES')
return {live == 0 and 1 or 0, tonumber(first[2])}
