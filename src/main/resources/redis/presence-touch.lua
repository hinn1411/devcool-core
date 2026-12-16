-- Add a connection or push its expiry to now + ttl; cancels a pending offline.
-- KEYS[1] conns_key     ZSET connId -> expiry ms
-- KEYS[2] pending_key   offline token of a running grace timer
-- KEYS[3] closed_key    ZSET of recently closed connIds
-- ARGV[1] conn_id
-- ARGV[2] ttl_ms
-- ARGV[3] retention_ms  safety expiry of conns_key
-- ARGV[4] max_live      optional cap on live connections; a new conn_id at the cap is refused
-- Returns {0 live / 1 became_online / 2 refused, earliest_expiry_ms or -1}

local conns_key = KEYS[1]
local pending_key = KEYS[2]
local closed_key = KEYS[3]
local conn_id = ARGV[1]
local ttl_ms = tonumber(ARGV[2])
local retention_ms = tonumber(ARGV[3])
local max_live = tonumber(ARGV[4] or '0')

-- Valkey's clock, so node clocks don't matter.
local function now_millis()
  local seconds, micros = unpack(redis.call('TIME'))
  return tonumber(seconds) * 1000 + math.floor(tonumber(micros) / 1000)
end

local function prune_expired(key, now)
  redis.call('ZREMRANGEBYSCORE', key, '-inf', now)
end

local function earliest_expiry(key)
  local first = redis.call('ZRANGE', key, 0, 0, 'WITHSCORES')
  if #first == 0 then
    return -1
  end
  return tonumber(first[2])
end

local now = now_millis()
prune_expired(conns_key, now)
prune_expired(closed_key, now)
if redis.call('ZSCORE', closed_key, conn_id) then -- a PING that raced its own close
  return {0, earliest_expiry(conns_key)}
end
local live_before = redis.call('ZCARD', conns_key)
-- Count and add in one step: tickets minted together can't all pass (P4-T13b).
if max_live > 0 and live_before >= max_live and not redis.call('ZSCORE', conns_key, conn_id) then
  return {2, earliest_expiry(conns_key)}
end
redis.call('ZADD', conns_key, now + ttl_ms, conn_id)
redis.call('PEXPIRE', conns_key, retention_ms)
local grace_cancelled = redis.call('DEL', pending_key)

-- A reconnect within the grace resumes silently. 0/1: Lua false reaches the caller as nil.
local became_online = (live_before == 0 and grace_cancelled == 0) and 1 or 0
return {became_online, earliest_expiry(conns_key)}
