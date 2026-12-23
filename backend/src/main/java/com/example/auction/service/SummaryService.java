package com.example.auction.service;

import com.example.auction.auth.AuthUser;
import com.example.auction.model.Auction;
import com.example.auction.repo.UserRepository;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;

/** Aggregations powering profiles, dashboards, leaderboards and search facets. */
@Service
public class SummaryService {

    private final AuctionService auctionService;
    private final UserRepository users;
    private final StringRedisTemplate redis;
    private final WalletService wallets;

    public SummaryService(AuctionService auctionService, UserRepository users,
                          StringRedisTemplate redis, WalletService wallets) {
        this.auctionService = auctionService;
        this.users = users;
        this.redis = redis;
        this.wallets = wallets;
    }

    /** Profile header: totals, level/XP and daily bidding streak. */
    public Map<String, Object> profileSummary(AuthUser auth) {
        long bids = size(UserRepository.bidsKey(auth.id()));
        long wins = auctionService.countWonBy(auth.id());
        long listings = auctionService.countListingsBy(auth.id());
        long sales = auctionService.listEnded().stream()
                .filter(a -> auth.id().equals(a.getSellerId()) && a.isPaid()).count();
        long spent = sumAbs("payment", wallets.transactions(auth.id()));
        long earned = sumAbs("sale", wallets.transactions(auth.id()));
        long xp = bids * 5 + wins * 50 + listings * 10 + sales * 30;

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("bidsPlaced", bids);
        summary.put("auctionsWon", wins);
        summary.put("listings", listings);
        summary.put("itemsSold", sales);
        summary.put("spentCents", spent);
        summary.put("earnedCents", earned);
        summary.put("watching", Optional.ofNullable(redis.opsForSet().size(UserRepository.watchKey(auth.id()))).orElse(0L));
        summary.put("xp", xp);
        summary.put("level", xp / 100 + 1);
        summary.put("xpProgressPct", xp % 100);
        summary.put("streakDays", biddingStreak(auth.id()));
        return summary;
    }

    public Map<String, Object> sellerDashboard(AuthUser auth) {
        List<Auction> ended = auctionService.listEnded();
        List<Long> salePrices = ended.stream()
                .filter(a -> auth.id().equals(a.getSellerId()) && a.isPaid())
                .map(Auction::getCurrentBidCents)
                .toList();
        long revenue = salePrices.stream().mapToLong(Long::longValue).sum();
        Map<String, Object> dash = new LinkedHashMap<>();
        dash.put("activeListings", auctionService.listActive(null, null).stream()
                .filter(a -> auth.id().equals(a.getSellerId())).count());
        dash.put("scheduledListings", auctionService.listScheduled().stream()
                .filter(a -> auth.id().equals(a.getSellerId())).count());
        dash.put("itemsSold", salePrices.size());
        dash.put("revenueCents", revenue);
        dash.put("avgSaleCents", salePrices.isEmpty() ? 0 : revenue / salePrices.size());
        dash.put("openShipments", Optional.ofNullable(redis.opsForSet().size(ShipmentService.ACTIVE_SET)).orElse(0L));
        return dash;
    }

    public Map<String, Object> leaderboard() {
        List<Map<String, Object>> topBidders = new ArrayList<>();
        for (String id : Optional.ofNullable(redis.opsForSet().members(UserRepository.INDEX)).orElse(Set.of())) {
            users.get(id).ifPresent(u -> {
                long n = size(UserRepository.bidsKey(id));
                if (n > 0) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("userId", id);
                    row.put("name", u.getName());
                    row.put("avatarEmoji", u.getAvatarEmoji());
                    row.put("score", n);
                    topBidders.add(row);
                }
            });
        }
        topBidders.sort((a, b) -> Long.compare((Long) b.get("score"), (Long) a.get("score")));

        Map<String, Long> sellerRevenue = new HashMap<>();
        for (Auction a : auctionService.listEnded()) {
            if (a.isPaid()) {
                sellerRevenue.merge(a.getSellerId(), a.getCurrentBidCents(), Long::sum);
            }
        }
        List<Map<String, Object>> topSellers = new ArrayList<>();
        sellerRevenue.forEach((sellerId, cents) -> users.get(sellerId).ifPresent(u -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("userId", sellerId);
            row.put("name", u.getName());
            row.put("avatarEmoji", u.getAvatarEmoji());
            row.put("score", cents);
            topSellers.add(row);
        }));
        topSellers.sort((a, b) -> Long.compare((Long) b.get("score"), (Long) a.get("score")));

        return Map.of(
                "topBidders", topBidders.stream().limit(5).toList(),
                "topSellers", topSellers.stream().limit(5).toList());
    }

    public Map<String, Object> facets(String q, String category) {
        List<Auction> all = auctionService.listActive(q, category);
        Map<String, Long> categories = new TreeMap<>();
        long min = Long.MAX_VALUE;
        long max = 0;
        for (Auction a : all) {
            categories.merge(a.getCategory() == null ? "OTHER" : a.getCategory(), 1L, Long::sum);
            min = Math.min(min, a.getCurrentBidCents());
            max = Math.max(max, a.getCurrentBidCents());
        }
        Map<String, Object> facets = new LinkedHashMap<>();
        facets.put("categories", categories);
        facets.put("minCents", all.isEmpty() ? 0 : min);
        facets.put("maxCents", max);
        facets.put("resultCount", all.size());
        return facets;
    }

    public long watcherCount(String auctionId) {
        return auctionService.watchers(auctionId).size();
    }

    private long biddingStreak(String userId) {
        List<String> raw = redis.opsForList().range(UserRepository.bidsKey(userId), 0, 99);
        if (raw == null || raw.isEmpty()) return 0;
        Set<LocalDate> days = new HashSet<>();
        for (String json : raw) {
            try {
                long at = com.fasterxml.jackson.databind.ObjectMapperHolder
                        .readTree(json).get("at").asLong();
                days.add(LocalDate.ofInstant(Instant.ofEpochMilli(at), ZoneOffset.UTC));
            } catch (Exception ignored) {
                // skip malformed
            }
        }
        long streak = 0;
        LocalDate cursor = LocalDate.now(ZoneOffset.UTC);
        while (days.contains(cursor)) {
            streak++;
            cursor = cursor.minusDays(1);
        }
        return streak;
    }

    private long sumAbs(String type, List<Map<String, Object>> txs) {
        return txs.stream()
                .filter(t -> type.equals(t.get("type")))
                .mapToLong(t -> Math.abs((Long) t.get("amount")))
                .sum();
    }

    private long size(String key) {
        Long n = redis.opsForList().size(key);
        return n == null ? 0 : n;
    }

    /** Tiny helper to avoid injecting an ObjectMapper just for one field. */
    static final class ObjectMapperHolder {
        static final com.fasterxml.jackson.databind.ObjectMapper OM = new com.fasterxml.jackson.databind.ObjectMapper();

        static com.fasterxml.jackson.databind.JsonNode readTree(String json) throws Exception {
            return OM.readTree(json);
        }
    }
}
