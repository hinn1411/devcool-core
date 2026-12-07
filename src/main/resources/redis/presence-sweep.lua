-- One atomic check of a due user (P4-T11): the call that finds the transition is the only one.
-- KEYS[1] conns_key     ZSET connId -> expiry ms
-- KEYS[2] pending_key   "<token>:<closedAt ms>" of the last close
-- ARGV[1] stale_ms      a pending older than this was abandoned by a dead node
-- Returns {kind, at_ms, next_due_ms}:
--   kind 0 nothing (at -1), 1 expired (at = last expiry), 2 abandoned grace (at = close time);
--   next_due_ms = when to look again, or -1 to drop the user from the index

local conns_key = KEYS[1]
local pending_key = KEYS[2]
local stale_ms = tonumber(ARGV[1])

local seconds, micros = unpack(redis.call('TIME'))
local now = tonumber(seconds) * 1000 + math.floor(tonumber(micros) / 1000)

local last_expired = redis.call('ZREVRANGEBYSCORE', conns_key, now, '-inf', 'WITHSCORES', 'LIMIT', 0, 1)
local pruned = redis.call('ZREMRANGEBYSCORE', conns_key, '-inf', now)

local first_live = redis.call('ZRANGE', conns_key, 0, 0, 'WITHSCORES')
if #first_live > 0 then
  return {0, -1, tonumber(first_live[2])}
end

-- Conns expired without a close: the node died while the user was online.
if pruned > 0 then
  redis.call('DEL', pending_key)
  return {1, tonumber(last_expired[2]), -1}
end

local pending = redis.call('GET', pending_key)
if pending then
  local closed_at = tonumber(string.match(pending, ':(%d+)$'))
  if closed_at == nil then -- no close time: leave it to its safety expiry
    return {0, -1, -1}
  end
  if closed_at + stale_ms <= now then -- the grace timer died with its node
    redis.call('DEL', pending_key)
    return {2, closed_at, -1}
  end
  return {0, -1, closed_at + stale_ms}
end
return {0, -1, -1}
