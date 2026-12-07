-- Take a job lock if free. The value keeps the acquire time for the hold-at-least release.
-- KEYS[1] lock_key
-- ARGV[1] token       fresh per run
-- ARGV[2] at_most_ms  expiry if the holder never releases (crashed holder)
-- Returns 1 if taken, else 0

local seconds, micros = unpack(redis.call('TIME'))
local now = tonumber(seconds) * 1000 + math.floor(tonumber(micros) / 1000)

if redis.call('SET', KEYS[1], ARGV[1] .. ':' .. now, 'NX', 'PX', ARGV[2]) then
  return 1
end
return 0
