-- Atomically reverses a settled payment (admin moderation). Buyer is credited
-- the full amount, the seller's proceeds are clawed back, and platform
-- accounting (revenue/GMV) is decremented. Wallet ledgers get an entry each.
--
-- KEYS[1] = auction:{id}:state
-- KEYS[2] = auction:{id}:payment   (receipt JSON)
-- KEYS[3] = wallet:{buyerId}
-- KEYS[4] = wallet:{sellerId}
-- KEYS[5] = auction:{id}:refund    (refund record, set once)
-- KEYS[6] = wallet:{buyerId}:tx
-- KEYS[7] = wallet:{sellerId}:tx
--
-- ARGV[1] = refundId
-- ARGV[2] = now (epoch millis)
--
-- Returns {status, payload}:
--   { 1, refundId }     refunded
--   { 0, 'NOT_PAID' }   auction was not settled

if redis.call('HGET', KEYS[1], 'paid') ~= '1' then
    return {0, 'NOT_PAID'}
end

local receipt = cjson.decode(redis.call('GET', KEYS[2]) or '{}')
local amount = tonumber(receipt.amountCents) or 0
local fee = tonumber(receipt.feeCents) or 0
local sellerCents = tonumber(receipt.sellerCents) or (amount - fee)

local buyerBalance = (tonumber(redis.call('HGET', KEYS[3], 'balanceCents')) or 0) + amount
local sellerBalance = (tonumber(redis.call('HGET', KEYS[4], 'balanceCents')) or 0) - sellerCents
redis.call('HSET', KEYS[3], 'balanceCents', buyerBalance)
redis.call('HSET', KEYS[4], 'balanceCents', sellerBalance)
redis.call('DECRBY', 'platform:revenue', fee)
redis.call('DECRBY', 'platform:gmv', amount)
redis.call('HSET', KEYS[1], 'paid', '0')

local now = tonumber(ARGV[2])
local refund = cjson.encode({
    id = ARGV[1], amountCents = amount, feeCents = fee,
    buyerCents = amount, sellerClawbackCents = sellerCents, at = now
})
redis.call('SET', KEYS[5], refund)

redis.call('LPUSH', KEYS[6], cjson.encode({type = 'refund', amount = amount, balance = buyerBalance, at = now}))
redis.call('LTRIM', KEYS[6], 0, 99)
redis.call('LPUSH', KEYS[7], cjson.encode({type = 'refund_clawback', amount = -sellerCents, balance = sellerBalance, at = now}))
redis.call('LTRIM', KEYS[7], 0, 99)

return {1, ARGV[1]}
