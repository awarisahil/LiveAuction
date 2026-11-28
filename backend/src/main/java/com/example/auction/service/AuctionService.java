package com.example.auction.service;

import com.example.auction.auth.AuthUser;
import com.example.auction.dto.CreateAuctionRequest;
import com.example.auction.dto.OutboundEvent;
import com.example.auction.exception.AuctionExceptions;
import com.example.auction.model.Auction;
import com.example.auction.model.Bid;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.Locale;

/**
 * Auction catalog and lifecycle: creation (with optional Buy It Now and
 * scheduled start), Buy It Now purchases, deadline extension, relisting, and
 * moderation transitions. Hot bidding fields live in a hash that Lua scripts
 * mutate atomically; reads merge hash state over the catalog JSON.
 */
@Service
public class AuctionService {

    public static final String ACTIVE_INDEX = "auction:index:active";
    public static final String ENDED_INDEX = "auction:index:ended";
    public static final String SCHEDULED_INDEX = "auction:index:scheduled";
    public static final Set<String> CATEGORIES = Set.of(
            "ELECTRONICS", "FASHION", "COLLECTIBLES", "HOME", "ART", "SPORTS", "VEHICLES", "OTHER");

    private final StringRedisTemplate redis;
    private final ObjectMapper om;
    private final ApplicationEventPublisher publisher;
    private final DefaultRedisScript<List<Object>> setStatusScript;
    private final DefaultRedisScript<List<Object>> buyNowScript;
    private final NotificationService notifications;
    private final ActivityService activity;
    private final long idemTtlSeconds;
    private final int recentBidsLimit;

    public AuctionService(StringRedisTemplate redis,
                          ObjectMapper om,
                          ApplicationEventPublisher publisher,
                          DefaultRedisScript<List<Object>> setStatusScript,
                          DefaultRedisScript<List<Object>> buyNowScript,
                          NotificationService notifications,
                          ActivityService activity,
                          @Value("${auction.idempotency-ttl-seconds:86400}") long idemTtlSeconds,
                          @Value("${auction.recent-bids-limit:50}") int recentBidsLimit) {
        this.redis = redis;
        this.om = om;
        this.publisher = publisher;
        this.setStatusScript = setStatusScript;
        this.buyNowScript = buyNowScript;
        this.notifications = notifications;
        this.activity = activity;
        this.idemTtlSeconds = idemTtlSeconds;
        this.recentBidsLimit = recentBidsLimit;
    }

    public static String key(String id) { return "auction:" + id; }
    public static String stateKey(String id) { return "auction:" + id + ":state"; }
    public static String bidsKey(String id) { return "auction:" + id + ":bids"; }
    public static String paymentKey(String id) { return "auction:" + id + ":payment"; }

    public Auction get(String id) {
        String json = redis.opsForValue().get(key(id));
        if (json == null) {
            throw new AuctionExceptions.AuctionNotFoundException(id);
        }
        try {
            Auction auction = om.readValue(json, Auction.class);
            mergeState(auction, redis.opsForHash().entries(stateKey(id)));
            return auction;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to read auction " + id, e);
        }
    }

    public List<Auction> listActive(String query, String category) {
        return listIndex(ACTIVE_INDEX, query, category);
    }

    public List<Auction> listScheduled() {
        return listIndex(SCHEDULED_INDEX, null, null);
    }

    public List<Auction> listEnded() {
        return listIndex(ENDED_INDEX, null, null);
    }

    private List<Auction> listIndex(String index, String query, String category) {
        Set<String> ids = redis.opsForSet().members(index);
        List<Auction> auctions = new ArrayList<>();
        if (ids == null) return auctions;
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        String cat = category == null ? "" : category.trim().toUpperCase(Locale.ROOT);
        for (String id : ids) {
            try {
                Auction a = get(id);
                if (!q.isEmpty() && !a.getTitle().toLowerCase(Locale.ROOT).contains(q)
                        && !(a.getDescription() != null && a.getDescription().toLowerCase(Locale.ROOT).contains(q))) {
                    continue;
                }
                if (!cat.isEmpty() && !cat.equals(a.getCategory())) {
                    continue;
                }
                auctions.add(a);
            } catch (AuctionExceptions.AuctionNotFoundException ignored) {
                // index entry without catalog data; skip
            }
        }
        auctions.sort((a, b) -> Long.compare(a.getEndsAt(), b.getEndsAt()));
        return auctions;
    }

    /** Sort/filter helper for the catalog UI. */
    public List<Auction> listActive(String query, String category, String sort, Long minCents, Long maxCents) {
        List<Auction> auctions = listActive(query, category);
        if (minCents != null) {
            auctions = auctions.stream().filter(a -> a.getCurrentBidCents() >= minCents).toList();
        }
        if (maxCents != null) {
            auctions = auctions.stream().filter(a -> a.getCurrentBidCents() <= maxCents).toList();
        }
        List<Auction> sorted = new ArrayList<>(auctions);
        if (sort != null) {
            switch (sort) {
                case "newest" -> sorted.sort((a, b) -> Long.compare(b.getStartsAt(), a.getStartsAt()));
                case "priceAsc" -> sorted.sort((a, b) -> Long.compare(a.getCurrentBidCents(), b.getCurrentBidCents()));
                case "priceDesc" -> sorted.sort((a, b) -> Long.compare(b.getCurrentBidCents(), a.getCurrentBidCents()));
                case "bids" -> sorted.sort((a, b) -> Long.compare(b.getBidCount(), a.getBidCount()));
                default -> sorted.sort((a, b) -> Long.compare(a.getEndsAt(), b.getEndsAt()));
            }
        }
        return sorted;
    }

    public Auction create(AuthUser seller, CreateAuctionRequest request) {
        String category = request.category().trim().toUpperCase(Locale.ROOT);
        if (!CATEGORIES.contains(category)) {
            throw new AuctionExceptions.ValidationException(
                    "Unknown category; use one of " + String.join(", ", CATEGORIES));
        }
        long bin = request.buyNowPriceCents() == null ? 0 : request.buyNowPriceCents();
        if (bin > 0 && bin <= request.startPriceCents()) {
            throw new AuctionExceptions.ValidationException("Buy It Now must be above the starting price");
        }
        long now = Instant.now().toEpochMilli();
        long startsAt = request.startsInMinutes() != null && request.startsInMinutes() > 0
                ? now + request.startsInMinutes() * 60_000L
                : now;

        Auction auction = new Auction();
        auction.setId(UUID.randomUUID().toString().substring(0, 8));
        auction.setTitle(request.title().trim());
        auction.setDescription(request.description() == null ? "" : request.description().trim());
        auction.setCategory(category);
        auction.setSellerId(seller.id());
        auction.setSellerName(seller.name());
        auction.setImageEmoji(request.imageEmoji() == null || request.imageEmoji().isBlank()
                ? "\uD83D\uDCE6" : request.imageEmoji());
        auction.setImageUrl(request.imageUrl() == null ? "" : request.imageUrl().trim());
        auction.setStartPriceCents(request.startPriceCents());
        auction.setMinIncrementCents(request.minIncrementCents());
        auction.setCurrentBidCents(request.startPriceCents());
        auction.setBuyNowPriceCents(bin);
        auction.setStatus(startsAt > now ? "SCHEDULED" : "ACTIVE");
        auction.setStartsAt(startsAt);
        auction.setEndsAt(startsAt + request.durationMinutes() * 60_000L);
        persistNew(auction);
        activity.record("listing", seller.name() + " listed \"" + auction.getTitle() + "\"", auction.getId());
        return auction;
    }

    public void persistNew(Auction auction) {
        try {
            redis.opsForValue().set(key(auction.getId()), om.writeValueAsString(auction));
            redis.opsForHash().putAll(stateKey(auction.getId()), Map.of(
                    "currentBidCents", String.valueOf(auction.getCurrentBidCents()),
                    "minIncrementCents", String.valueOf(auction.getMinIncrementCents()),
                    "status", auction.getStatus(),
                    "bidCount", "0",
                    "endsAt", String.valueOf(auction.getEndsAt()),
                    "sellerId", auction.getSellerId()));
            if (auction.getBuyNowPriceCents() > 0) {
                redis.opsForHash().put(stateKey(auction.getId()), "buyNowPriceCents",
                        String.valueOf(auction.getBuyNowPriceCents()));
            }
            if ("SCHEDULED".equals(auction.getStatus())) {
                redis.opsForSet().add(SCHEDULED_INDEX, auction.getId());
            } else {
                redis.opsForSet().add(ACTIVE_INDEX, auction.getId());
            }
        } catch (Exception e) {
            throw new IllegalStateException("Failed to persist auction " + auction.getId(), e);
        }
    }

    /** Buy It Now: atomic purchase at the server-stored BIN price; ends the auction immediately. */
    public Auction buyNow(String id, AuthUser buyer, String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new AuctionExceptions.IdempotencyKeyRequiredException();
        }
        Auction auction = get(id);
        if (buyer.id().equals(auction.getSellerId())) {
            throw new AuctionExceptions.ForbiddenException("You cannot buy your own listing");
        }
        String bidId = UUID.randomUUID().toString();
        List<Object> result = redis.execute(buyNowScript,
                List.of(stateKey(id), "auction:idem:" + idempotencyKey, bidsKey(id)),
                buyer.id(), buyer.name(), bidId,
                String.valueOf(Instant.now().toEpochMilli()),
                String.valueOf(idemTtlSeconds), String.valueOf(recentBidsLimit));
        long code = ((Number) result.get(0)).longValue();
        if (code == 0) {
            return get(id); // idempotent replay
        }
        if (code == -4) {
            throw new AuctionExceptions.ConflictException("This auction has no Buy It Now price");
        }
        if (code != 1) {
            throw new AuctionExceptions.AuctionNotActiveException(String.valueOf(result.get(1)));
        }

        redis.opsForSet().remove(ACTIVE_INDEX, id);
        redis.opsForSet().remove(SCHEDULED_INDEX, id);
        redis.opsForSet().add(ENDED_INDEX, id);
        Auction ended = get(id);
        publishEvent(id, "AUCTION_ENDED", ended);
        notifications.record(auction.getSellerId(), "sold",
                "\"" + auction.getTitle() + "\" was purchased with Buy It Now", id);
        activity.record("buy_now", buyer.name() + " bought \"" + auction.getTitle() + "\" via Buy It Now", id);
        return ended;
    }

    /** Extend the deadline (seller or admin): extends from the current end time. */
    public Auction extend(String id, AuthUser caller, int minutes) {
        if (minutes < 1 || minutes > 10080) {
            throw new AuctionExceptions.ValidationException("Extension must be 1-10080 minutes");
        }
        Auction auction = get(id);
        boolean allowed = caller.isAdmin() || caller.id().equals(auction.getSellerId());
        if (!allowed) {
            throw new AuctionExceptions.ForbiddenException("Only the seller or an admin can extend");
        }
        if (!"ACTIVE".equals(auction.getStatus())) {
            throw new AuctionExceptions.AuctionNotActiveException(auction.getStatus());
        }
        long now = Instant.now().toEpochMilli();
        long newEndsAt = Math.max(auction.getEndsAt(), now) + minutes * 60_000L;
        redis.opsForHash().put(stateKey(id), "endsAt", String.valueOf(newEndsAt));
        Auction extended = get(id);
        publishEvent(id, "AUCTION_EXTENDED", extended);
        activity.record("extend", "Deadline of \"" + auction.getTitle() + "\" extended by " + minutes + "m", id);
        return extended;
    }

    /** Relist an ended unsold auction as a fresh listing. */
    public Auction relist(String id, AuthUser seller, int durationMinutes) {
        Auction original = get(id);
        if (!seller.id().equals(original.getSellerId()) && !seller.isAdmin()) {
            throw new AuctionExceptions.ForbiddenException("Only the seller can relist");
        }
        if (!"ENDED".equals(original.getStatus()) || original.getLeader() != null) {
            throw new AuctionExceptions.ConflictException("Only ended auctions with no winner can be relisted");
        }
        CreateAuctionRequest request = new CreateAuctionRequest(
                original.getTitle(), original.getDescription(), original.getCategory(),
                original.getStartPriceCents(), original.getMinIncrementCents(),
                durationMinutes, original.getImageEmoji(), original.getImageUrl(),
                original.getBuyNowPriceCents(), null);
        return create(seller, request);
    }

    public Auction cancel(String id, AuthUser caller) {
        Auction auction = get(id);
        boolean admin = caller.isAdmin();
        boolean ownListing = caller.id().equals(auction.getSellerId());
        if (!admin && !ownListing) {
            throw new AuctionExceptions.ForbiddenException("Only the seller or an admin can cancel this auction");
        }
        if (!admin && auction.getBidCount() > 0) {
            throw new AuctionExceptions.ConflictException("Auctions with bids can only be cancelled by an admin");
        }
        String expected = "SCHEDULED".equals(auction.getStatus()) ? "SCHEDULED" : "ACTIVE";
        List<Object> result = redis.execute(setStatusScript,
                List.of(stateKey(id)), expected, "CANCELLED");
        long code = ((Number) result.get(0)).longValue();
        if (code != 1) {
            throw new AuctionExceptions.AuctionNotActiveException(String.valueOf(result.get(1)));
        }
        redis.opsForSet().remove(ACTIVE_INDEX, id);
        redis.opsForSet().remove(SCHEDULED_INDEX, id);
        redis.opsForSet().add(ENDED_INDEX, id);

        Auction cancelled = get(id);
        publishEvent(id, "AUCTION_CANCELLED", cancelled);
        activity.record("cancel", "\"" + auction.getTitle() + "\" was cancelled", id);
        return cancelled;
    }

    public List<Bid> recentBids(String id, int limit) {
        List<String> raw = redis.opsForList().range(bidsKey(id), 0, limit - 1);
        List<Bid> bids = new ArrayList<>();
        if (raw == null) return bids;
        for (String json : raw) {
            try {
                bids.add(om.readValue(json, Bid.class));
            } catch (Exception ignored) {
                // skip malformed entry
            }
        }
        return bids;
    }

    public String paymentJson(String id) {
        return redis.opsForValue().get(paymentKey(id));
    }

    public long countWonBy(String userId) {
        return listEnded().stream().filter(a -> userId.equals(a.getLeader())).count();
    }

    public long countListingsBy(String userId) {
        long n = listActive(null, null).stream().filter(a -> userId.equals(a.getSellerId())).count();
        return n + listEnded().stream().filter(a -> userId.equals(a.getSellerId())).count()
                + listScheduled().stream().filter(a -> userId.equals(a.getSellerId())).count();
    }

    public Set<String> watchers(String auctionId) {
        // scan is over a bounded user population in this deployment
        Set<String> watchers = new java.util.HashSet<>();
        for (String userId : redis.opsForSet().members(com.example.auction.repo.UserRepository.INDEX)) {
            if (Boolean.TRUE.equals(redis.opsForSet().isMember("user:" + userId + ":watch", auctionId))) {
                watchers.add(userId);
            }
        }
        return watchers;
    }

    private void publishEvent(String auctionId, String type, Object payload) {
        try {
            String event = om.createObjectNode()
                    .put("type", type)
                    .set("auction", om.valueToTree(payload))
                    .toString();
            publisher.publishEvent(new OutboundEvent(
                    "/topic/auction/" + auctionId + "/events", event));
        } catch (Exception ignored) {
            // broadcast is best-effort
        }
    }

    private void mergeState(Auction auction, Map<Object, Object> state) {
        if (state == null || state.isEmpty()) return;
        Object current = state.get("currentBidCents");
        if (current != null) auction.setCurrentBidCents(Long.parseLong(current.toString()));
        Object leader = state.get("leader");
        if (leader != null) auction.setLeader(leader.toString());
        Object leaderName = state.get("leaderName");
        if (leaderName != null) auction.setLeaderName(leaderName.toString());
        Object status = state.get("status");
        if (status != null) auction.setStatus(status.toString());
        Object bidCount = state.get("bidCount");
        if (bidCount != null) auction.setBidCount(Long.parseLong(bidCount.toString()));
        Object paid = state.get("paid");
        if (paid != null) auction.setPaid("1".equals(paid.toString()));
        Object endsAt = state.get("endsAt");
        if (endsAt != null) auction.setEndsAt(Long.parseLong(endsAt.toString()));
    }
}
