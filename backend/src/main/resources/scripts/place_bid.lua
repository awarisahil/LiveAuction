-- Atomically validates and places a bid, then resolves proxy (max-bid) wars.
--
-- KEYS[1] = auction:{id}:state   (hash: currentBidCents, minIncrementCents, status, endsAt,
--                                       leader (user id), leaderName, bidCount, buyNowPriceCents)
-- KEYS[2] = auction:idem:{key}   (idempotency slot for this bid attempt)
-- KEYS[3] = auction:{id}:bids    (list of recent bids, JSON, newest first)
-- KEYS[4] = auction:{id}:proxy   (hash: userId -> JSON {max, name})
--
-- ARGV[1] = bidId
-- ARGV[2] = bidder user id
-- ARGV[3] = bidder display name
-- ARGV[4] = amountCents
-- ARGV[5] = now (epoch millis)
-- ARGV[6] = idempotency key TTL (seconds)
-- ARGV[7] = recent bids list max length
-- ARGV[8] = anti-snipe window (ms)
-- ARGV[9] = maxAmountCents (proxy ceiling; 0 = none)
--
-- Returns {status, payload, prevLeaderId}:
--   { 1, bidId, prevLeaderId }  bid accepted (extra bids may follow from proxy wars)
--   { 0, bidId, '' }            idempotent replay
--   {-1, minNextCents, '' }     amount below the required minimum
--   {-2, status, '' }           auction closed (ended/cancelled/past deadline)

local existing = redis.call('GET', KEYS[2])
if existing then
    return {0, existing, ''}
end

local status = redis.call('HGET', KEYS[1], 'status') or 'ACTIVE'
if status ~= 'ACTIVE' then
    return {-2, status, ''}
end

local now = tonumber(ARGV[5])
local endsAt = tonumber(redis.call('HGET', KEYS[1], 'endsAt'))
if endsAt and now > endsAt then
    return {-2, 'ENDED', ''}
end

local current = tonumber(redis.call('HGET', KEYS[1], 'currentBidCents')) or 0
local minInc = tonumber(redis.call('HGET', KEYS[1], 'minIncrementCents')) or 1
local amount = tonumber(ARGV[4])
local minNext = current + minInc

if amount < minNext then
    return {-1, tostring(minNext), ''}
end

local prevLeader = redis.call('HGET', KEYS[1], 'leader') or ''
local listMax = tonumber(ARGV[7])

local function pushBid(bidId, uid, name, price, at, auto)
    local bid = cjson.encode({
        id = bidId, bidderId = uid, bidder = name,
        amountCents = price, at = at, auto = auto or false
    })
    redis.call('LPUSH', KEYS[3], bid)
    redis.call('LTRIM', KEYS[3], 0, listMax - 1)
    redis.call('HINCRBY', KEYS[1], 'bidCount', 1)
    redis.call('INCR', 'platform:bids')
    local day = os.date('%Y%m%d', math.floor(at / 1000))
    redis.call('INCR', 'platform:bids:day:' .. day)
end

-- accept the incoming bid
redis.call('HSET', KEYS[1],
    'currentBidCents', amount,
    'leader', ARGV[2],
    'leaderName', ARGV[3])
pushBid(ARGV[1], ARGV[2], ARGV[3], amount, now, false)

-- remember the bidder's proxy ceiling
local maxAmount = tonumber(ARGV[9]) or 0
if maxAmount > amount then
    redis.call('HSET', KEYS[4], ARGV[2],
        cjson.encode({max = maxAmount, name = ARGV[3]}))
end

-- anti-sniping: a bid in the final window extends the deadline
if endsAt and (endsAt - now) < tonumber(ARGV[8]) then
    redis.call('HSET', KEYS[1], 'endsAt', now + tonumber(ARGV[8]))
end

-- proxy war: repeatedly let the best non-leader proxy counter-bid
local rounds = 0
while rounds < 25 do
    rounds = rounds + 1
    local leader = redis.call('HGET', KEYS[1], 'leader')
    local cur = tonumber(redis.call('HGET', KEYS[1], 'currentBidCents'))
    local bestUid, bestMax, bestName
    local proxies = redis.call('HGETALL', KEYS[4])
    for i = 1, #proxies, 2 do
        local uid = proxies[i]
        if uid ~= leader then
            local ok, decoded = pcall(cjson.decode, proxies[i + 1])
            if ok and decoded.max and tonumber(decoded.max) >= cur + minInc then
                if not bestMax or tonumber(decoded.max) > bestMax then
                    bestUid = uid
                    bestMax = tonumber(decoded.max)
                    bestName = decoded.name or uid
                end
            end
        end
    end
    if not bestUid then break end

    local newAmount = math.min(cur + minInc, bestMax)
    redis.call('HSET', KEYS[1],
        'currentBidCents', newAmount,
        'leader', bestUid,
        'leaderName', bestName)
    pushBid('proxy-' .. ARGV[1] .. '-' .. rounds, bestUid, bestName, newAmount, now, true)
    if newAmount >= bestMax then
        redis.call('HDEL', KEYS[4], bestUid)
    end
end

redis.call('SET', KEYS[2], ARGV[1], 'EX', tonumber(ARGV[6]))
return {1, ARGV[1], prevLeader}
