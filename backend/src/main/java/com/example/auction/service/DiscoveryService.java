package com.example.auction.service;

import com.example.auction.model.Auction;
import com.example.auction.repo.UserRepository;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Homepage discovery: ending soon, trending, newest, categories, suggestions, summary. */
@Service
public class DiscoveryService {

    private final AuctionService auctionService;
    private final UserRepository users;
    private final StringRedisTemplate redis;

    public DiscoveryService(AuctionService auctionService, UserRepository users, StringRedisTemplate redis) {
        this.auctionService = auctionService;
        this.users = users;
        this.redis = redis;
    }

    public List<Auction> endingSoon(long withinMs, int limit) {
        long now = Instant.now().toEpochMilli();
        return auctionService.listActive(null, null).stream()
                .filter(a -> a.getEndsAt() - now <= withinMs)
                .sorted(Comparator.comparingLong(Auction::getEndsAt))
                .limit(limit)
                .toList();
    }

    public List<Auction> trending(int limit) {
        return auctionService.listActive(null, null).stream()
                .sorted((a, b) -> Long.compare(b.getBidCount(), a.getBidCount()))
                .limit(limit)
                .toList();
    }

    public List<Auction> newest(int limit) {
        return auctionService.listActive(null, null).stream()
                .sorted((a, b) -> Long.compare(b.getStartsAt(), a.getStartsAt()))
                .limit(limit)
                .toList();
    }

    public Map<String, Long> categoriesWithCounts() {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (Auction a : auctionService.listActive(null, null)) {
            counts.merge(a.getCategory() == null ? "OTHER" : a.getCategory(), 1L, Long::sum);
        }
        return counts;
    }

    public List<String> suggest(String query, int limit) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        if (q.isEmpty()) return out;
        for (Auction a : auctionService.listActive(null, null)) {
            if (a.getTitle().toLowerCase(Locale.ROOT).contains(q) && !out.contains(a.getTitle())) {
                out.add(a.getTitle());
                if (out.size() >= limit) break;
            }
        }
        return out;
    }

    public Map<String, Object> summary() {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("activeAuctions", auctionService.listActive(null, null).size());
        Long members = redis.opsForSet().size(UserRepository.INDEX);
        summary.put("members", members == null ? 0 : members);
        String day = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC)
                .format(Instant.now());
        String bidsToday = redis.opsForValue().get("platform:bids:day:" + day);
        summary.put("bidsToday", bidsToday == null ? 0 : Long.parseLong(bidsToday));
        String gmv = redis.opsForValue().get("platform:gmv");
        summary.put("grossMerchandiseValueCents", gmv == null ? 0 : Long.parseLong(gmv));
        return summary;
    }
}
