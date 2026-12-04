-- P4-T10: compare-and-delete the pending offline when its grace timer fires.
--
-- KEYS[1]  conns_key      presence:{userId}:conns, a ZSET of connId -> expiry (epoch ms)
-- KEYS[2]  pending_key    presence:{userId}:pending, the token of the latest last-close
-- ARGV[1]  offline_token  the token this timer was started with
--
-- Returns 1 if the token is still pending and no connection is live (the caller publishes
-- offline), else 0: a reconnect cancelled it, or a later close replaced it (a stale timer).

local conns_key = KEYS[1]
local pending_key = KEYS[2]
local offline_token = ARGV[1]

-- Valkey's clock, not the caller's: every node scores against the same time.
local function now_millis()
  local seconds, micros = unpack(redis.call('TIME'))
  return tonumber(seconds) * 1000 + math.floor(tonumber(micros) / 1000)
end

-- A connection whose expiry has passed is dead.
local function prune_expired(key, now)
  redis.call('ZREMRANGEBYSCORE', key, '-inf', now)
end

if redis.call('GET', pending_key) ~= offline_token then -- a missing key reads as false
  return 0
end
prune_expired(conns_key, now_millis())
if redis.call('ZCARD', conns_key) > 0 then
  return 0
end
redis.call('DEL', pending_key)
return 1
