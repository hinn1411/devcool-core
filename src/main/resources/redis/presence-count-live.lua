-- P4-T10: count a user's live connections for a presence pull. Read-only: never prunes.
--
-- KEYS[1]  conns_key  presence:{userId}:conns, a ZSET of connId -> expiry (epoch ms)
--
-- Returns the number of connections whose expiry is after now (Valkey's clock, as the writers use).

local conns_key = KEYS[1]

local function now_millis()
  local seconds, micros = unpack(redis.call('TIME'))
  return tonumber(seconds) * 1000 + math.floor(tonumber(micros) / 1000)
end

-- '(' makes now exclusive: an expiry equal to now is dead, as in prune_expired.
return redis.call('ZCOUNT', conns_key, '(' .. now_millis(), '+inf')
