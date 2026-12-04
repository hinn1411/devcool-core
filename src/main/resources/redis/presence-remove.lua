-- P4-T10: remove a connection and prune expired ones; the last close starts a pending offline.
--
-- KEYS[1]  conns_key      presence:{userId}:conns, a ZSET of connId -> expiry (epoch ms)
-- KEYS[2]  pending_key    presence:{userId}:pending, set to offline_token when went_offline
-- ARGV[1]  conn_id        the WebSocket connection id
-- ARGV[2]  offline_token  fresh per close; only the grace timer holding it may confirm offline
-- ARGV[3]  retention_ms   safety expiry of the pending key if no timer ever confirms it
--
-- Returns {went_offline, earliest_expiry_ms}:
--   went_offline        1 if this call removed the connection and no live one is left, else 0
--                       (removing an unknown connection is never a transition)
--   earliest_expiry_ms  the soonest expiry among the user's live connections, or -1 when none

local conns_key = KEYS[1]
local pending_key = KEYS[2]
local conn_id = ARGV[1]
local offline_token = ARGV[2]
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
local removed = redis.call('ZREM', conns_key, conn_id) -- 1 if it was there, else 0
prune_expired(conns_key, now)
local earliest = earliest_expiry(conns_key)

-- 0/1, not a boolean: Lua false reaches the caller as nil.
local went_offline = (removed == 1 and earliest == -1) and 1 or 0
if went_offline == 1 then
  -- Same atomic step as the ZREM: a reconnect can't slip in between and miss the token.
  redis.call('SET', pending_key, offline_token, 'PX', retention_ms)
end
return {went_offline, earliest}
