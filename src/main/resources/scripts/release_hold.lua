-- Release a hold: delete each seat key ONLY if it still belongs to this hold
-- (compare-and-delete). If our hold already expired and someone else now holds
-- the seat, we must not delete their hold.
--
-- KEYS[1]    = hold record key
-- KEYS[2..n] = seat keys
-- ARGV[1]    = holdId
--
-- Returns the number of seats released.

local released = 0
for i = 2, #KEYS do
    if redis.call('GET', KEYS[i]) == ARGV[1] then
        redis.call('DEL', KEYS[i])
        released = released + 1
    end
end
redis.call('DEL', KEYS[1])

return released
