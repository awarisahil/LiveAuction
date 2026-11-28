-- Atomically ends an auction via Buy It Now. The price is read from the
-- server-side state (never trusted from the client) and the auction is
-- flipped to ENDED in the same atomic step.
--
-- KEYS[1] = auction:{id}:state
-- KEYS[2] = auction:idem:{key}
-- KEYS[3] = auction:{id}:bids
--
-- ARGV[1] = buyerId
-- ARGV[2] = buyerName
-- ARGV[3] = bidId
-- ARGV[4] = now (epoch millis)
-- ARGV[5] = idempotency TTL (seconds)
-- ARGV[6] = recent bids list max length
--
-- Returns {status, payload}:
--   { 1, bidId }       purchased, auction ENDED
--   { 0, bidId }       idempotent replay
--   {-2, status }      auction closed
--   {-4, 'NO_BIN' }    no buy-it-now price on this auction

local existing = redis.call('GET', KEYS[2])
if existing then
    return {0, existing}
end

local status = redis.call('HGET', KEYS[1], 'status') or 'ACTIVE'
if status ~= 'ACTIVE' then
    return {-2, status}
end

local now = tonumber(ARGV[4])
local endsAt = tonumber(redis.call('HGET', KEYS[1], 'endsAt'))
if endsAt and now > endsAt then
    return {-2, 'ENDED'}
end

local bin = tonumber(redis.call('HGET', KEYS[1], 'buyNowPriceCents'))
if not bin then
    return {-4, 'NO_BIN'}
end

redis.call('HSET', KEYS[1],
    'currentBidCents', bin,
    'leader', ARGV[1],
    'leaderName', ARGV[2],
    'status', 'ENDED')
redis.call('HINCRBY', KEYS[1], 'bidCount', 1)

local bid = cjson.encode({
    id = ARGV[3], bidderId = ARGV[1], bidder = ARGV[2],
    amountCents = bin, at = now, buyNow = true
})
redis.call('LPUSH', KEYS[3], bid)
redis.call('LTRIM', KEYS[3], 0, tonumber(ARGV[6]) - 1)
redis.call('INCR', 'platform:bids')

redis.call('SET', KEYS[2], ARGV[3], 'EX', tonumber(ARGV[5]))
return {1, ARGV[3]}
