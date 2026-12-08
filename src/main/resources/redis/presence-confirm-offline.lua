-- Compare-and-delete the pending offline when its grace timer fires.
-- KEYS[1] conns_key      ZSET connId -> expiry ms
-- KEYS[2] pending_key    "<token>:<closedAt ms>" of the latest last close
-- ARGV[1] offline_token  the token this timer holds
-- Returns 1 if the token still matches and no conn is live, else 0 (cancelled or stale timer)

local conns_key = KEYS[1]
local pending_key = KEYS[2]
local offline_token = ARGV[1]

local function now_millis()
  local seconds, micros = unpack(redis.call('TIME'))
  return tonumber(seconds) * 1000 + math.floor(tonumber(micros) / 1000)
end

local pending = redis.call('GET', pending_key)
if not pending or string.sub(pending, 1, #offline_token + 1) ~= offline_token .. ':' then
  return 0
end
redis.call('ZREMRANGEBYSCORE', conns_key, '-inf', now_millis())
if redis.call('ZCARD', conns_key) > 0 then
  return 0
end
redis.call('DEL', pending_key)
return 1
