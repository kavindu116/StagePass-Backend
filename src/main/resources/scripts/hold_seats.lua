-- Atomically hold ALL requested seats, or NONE of them.
-- Redis runs a Lua script as one uninterruptible step, so no other client can
-- grab a seat between our "is it free?" check and our "take it" write.
--
-- KEYS[1]      = hold record key   (stagepass:hold:{holdId})
-- KEYS[2..n]   = seat keys         (stagepass:seat:{showSeatId})
-- ARGV[1]      = holdId
-- ARGV[2]      = TTL in milliseconds
-- ARGV[3]      = hold record payload ("showId:seatId,seatId,...")
--
-- Returns 0 on success, or the 1-based position of the first seat that is already held.

for i = 2, #KEYS do
    if redis.call('EXISTS', KEYS[i]) == 1 then
        return i - 1
    end
end

for i = 2, #KEYS do
    redis.call('SET', KEYS[i], ARGV[1], 'PX', ARGV[2])
end
redis.call('SET', KEYS[1], ARGV[3], 'PX', ARGV[2])

return 0
