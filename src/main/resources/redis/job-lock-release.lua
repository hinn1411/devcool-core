-- Release a job lock only if this token holds it, and not before at_least after acquiring.
-- KEYS[1] lock_key
-- ARGV[1] token
-- ARGV[2] at_least_ms
-- Returns 1 if released or shortened, 0 if not the holder

local seconds, micros = unpack(redis.call('TIME'))
local now = tonumber(seconds) * 1000 + math.floor(tonumber(micros) / 1000)

local value = redis.call('GET', KEYS[1])
if not value then
  return 0
end
local token, acquired_at = string.match(value, '^(.*):(%d+)$')
if token ~= ARGV[1] then -- expired and taken by another run
  return 0
end
local hold_ms = tonumber(acquired_at) + tonumber(ARGV[2]) - now
if hold_ms > 0 then
  redis.call('PEXPIRE', KEYS[1], hold_ms)
else
  redis.call('DEL', KEYS[1])
end
return 1
