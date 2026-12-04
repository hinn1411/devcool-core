-- P4-T10: add a connection, or push its expiry to now + ttl, and cancel a pending offline.
--
-- KEYS[1]  conns_key     presence:{userId}:conns, a ZSET of connId -> expiry (epoch ms)
-- KEYS[2]  pending_key   presence:{userId}:pending, the offline token of a running grace timer
-- ARGV[1]  conn_id       the WebSocket connection id
-- ARGV[2]  ttl_ms        how long the connection stays live without another touch
-- ARGV[3]  retention_ms  safety expiry of the whole key, so an abandoned user is cleaned up
--
-- Returns {became_online, earliest_expiry_ms}:
--   became_online       1 if the user had no live connection and no pending offline, else 0
--                       (a reconnect within the grace resumes silently: nobody saw offline)
--   earliest_expiry_ms  the soonest expiry among the user's live connections (for presence:due)

local conns_key = KEYS[1]
local pending_key = KEYS[2]
local conn_id = ARGV[1]
local ttl_ms = tonumber(ARGV[2])
local retention_ms = tonumber(ARGV[3])

-- Valkey's clock, not the caller's: every node scores against the same time.
local function now_millis()
  local seconds, micros = unpack(redis.call('TIME'))
  return tonumber(seconds) * 1000 + math.floor(tonumber(micros) / 1000)
end

-- A connection whose expiry has passed is dead.
local function prune_expired(key, now)
  redis.call('ZREMRANGEBYSCORE', key, '-inf', now)
end

-- The lowest score, or -1 when the set is empty.
local function earliest_expiry(key)
  local first = redis.call('ZRANGE', key, 0, 0, 'WITHSCORES') -- {member, score} or {}
  if #first == 0 then
    return -1
  end
  return tonumber(first[2])
end

local now = now_millis()
prune_expired(conns_key, now)
local live_before = redis.call('ZCARD', conns_key)
redis.call('ZADD', conns_key, now + ttl_ms, conn_id)
redis.call('PEXPIRE', conns_key, retention_ms)
local grace_cancelled = redis.call('DEL', pending_key) -- 1 if a grace timer was running

-- 0/1, not a boolean: Lua false reaches the caller as nil.
local became_online = (live_before == 0 and grace_cancelled == 0) and 1 or 0
return {became_online, earliest_expiry(conns_key)}
