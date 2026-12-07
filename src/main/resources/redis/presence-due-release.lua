-- Drop a user from the index only if not re-indexed since the sweep found them.
-- KEYS[1] due_key   ZSET userId -> check time ms
-- ARGV[1] user_id
-- ARGV[2] seen_ms   the score the sweep found
-- Returns 1 if removed, else 0

local score = redis.call('ZSCORE', KEYS[1], ARGV[1])
if score and tonumber(score) <= tonumber(ARGV[2]) then
  return redis.call('ZREM', KEYS[1], ARGV[1])
end
return 0
