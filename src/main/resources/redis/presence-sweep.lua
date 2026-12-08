-- Atomic check of one due user: only the call that finds a transition reports it.
-- KEYS[1] conns_key  KEYS[2] pending_key ("<token>:<closedAt ms>", or a legacy "<token>")
-- ARGV[1] stale_ms   ARGV[2] retention_ms (the pending's PX)
-- Returns {kind, at_ms, next_due_ms}

local NOTHING = 0
local EXPIRED = 1           -- node died while the user was online; at = last expiry
local ABANDONED_GRACE = 2   -- node died during the grace; at = close time
local NO_TIME = -1
local DROP_FROM_INDEX = -1

local conns_key = KEYS[1]
local pending_key = KEYS[2]
local stale_ms = tonumber(ARGV[1])
local retention_ms = tonumber(ARGV[2])

local seconds, micros = unpack(redis.call('TIME'))
local now = tonumber(seconds) * 1000 + math.floor(tonumber(micros) / 1000)

local last_expired = redis.call('ZREVRANGEBYSCORE', conns_key, now, '-inf', 'WITHSCORES', 'LIMIT', 0, 1)
local pruned = redis.call('ZREMRANGEBYSCORE', conns_key, '-inf', now)

local first_live = redis.call('ZRANGE', conns_key, 0, 0, 'WITHSCORES')
if #first_live > 0 then
  return {NOTHING, NO_TIME, tonumber(first_live[2])}
end

if pruned > 0 then
  redis.call('DEL', pending_key)
  return {EXPIRED, tonumber(last_expired[2]), DROP_FROM_INDEX}
end

local pending = redis.call('GET', pending_key)
if pending then
  local closed_at = tonumber(string.match(pending, ':(%d+)$'))
  if closed_at == nil then -- legacy value: its age is what the TTL has lost
    closed_at = now - (retention_ms - redis.call('PTTL', pending_key))
  end
  if closed_at + stale_ms <= now then
    redis.call('DEL', pending_key)
    return {ABANDONED_GRACE, closed_at, DROP_FROM_INDEX}
  end
  return {NOTHING, NO_TIME, closed_at + stale_ms}
end
return {NOTHING, NO_TIME, DROP_FROM_INDEX}
