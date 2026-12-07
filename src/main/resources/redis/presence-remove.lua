-- Remove a connection; the last live one starts a pending offline (same atomic step).
-- KEYS[1] conns_key      ZSET connId -> expiry ms
-- KEYS[2] pending_key    set to "<offline_token>:<now ms>" when went_offline
-- KEYS[3] closed_key     ZSET of recently closed connIds
-- ARGV[1] conn_id
-- ARGV[2] offline_token  fresh per close
-- ARGV[3] retention_ms   safety expiry of pending_key
-- ARGV[4] closed_ms      how long a closed conn_id is remembered
-- Returns {went_offline 0/1, next check ms or -1}: the earliest expiry, or now on went_offline so
-- the P4-T11 sweeper finds a grace whose node died. An unknown conn is never went_offline

local conns_key = KEYS[1]
local pending_key = KEYS[2]
local closed_key = KEYS[3]
local conn_id = ARGV[1]
local offline_token = ARGV[2]
local retention_ms = tonumber(ARGV[3])
local closed_ms = tonumber(ARGV[4])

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
local removed = redis.call('ZREM', conns_key, conn_id)
prune_expired(conns_key, now)
prune_expired(closed_key, now)
redis.call('ZADD', closed_key, now + closed_ms, conn_id)
redis.call('PEXPIRE', closed_key, closed_ms)
local earliest = earliest_expiry(conns_key)

local went_offline = (removed == 1 and earliest == -1) and 1 or 0
if went_offline == 1 then
  redis.call('SET', pending_key, offline_token .. ':' .. now, 'PX', retention_ms)
  return {1, now}
end
return {0, earliest}
