package com.example.auction.controller;

import com.example.auction.model.Auction;
import com.example.auction.service.AnnouncementService;
import com.example.auction.service.DiscoveryService;
import com.example.auction.service.SummaryService;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Public discovery endpoints: feeds, categories, search suggestions, platform summary, health. */
@RestController
@RequestMapping("/api")
public class DiscoveryController {

    private final DiscoveryService discovery;
    private final SummaryService summaryService;
    private final AnnouncementService announcements;
    private final StringRedisTemplate redis;

    public DiscoveryController(DiscoveryService discovery, SummaryService summaryService,
                               AnnouncementService announcements, StringRedisTemplate redis) {
        this.discovery = discovery;
        this.summaryService = summaryService;
        this.announcements = announcements;
        this.redis = redis;
    }

    @GetMapping("/discovery/ending")
    public Map<String, Object> ending() {
        return feed(discovery.endingSoon(5 * 60_000L, 12));
    }

    @GetMapping("/discovery/trending")
    public Map<String, Object> trending() {
        return feed(discovery.trending(12));
    }

    @GetMapping("/discovery/newest")
    public Map<String, Object> newest() {
        return feed(discovery.newest(12));
    }

    @GetMapping("/categories")
    public Map<String, Long> categories() {
        return discovery.categoriesWithCounts();
    }

    @GetMapping("/search/suggest")
    public Map<String, Object> suggest(@RequestParam String q) {
        return Map.of("suggestions", discovery.suggest(q, 8));
    }

    @GetMapping("/platform/summary")
    public Map<String, Object> summary() {
        return discovery.summary();
    }

    @GetMapping("/platform/leaderboard")
    public Map<String, Object> leaderboard() {
        return summaryService.leaderboard();
    }

    @GetMapping("/platform/announcement")
    public Map<String, Object> announcement() {
        Map<String, Object> a = announcements.get();
        return a == null ? Map.of() : a;
    }

    @GetMapping("/search/facets")
    public Map<String, Object> facets(@RequestParam(required = false) String q,
                                      @RequestParam(required = false) String category) {
        return summaryService.facets(q, category);
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        Map<String, Object> health = new LinkedHashMap<>();
        boolean redisUp;
        try {
            redisUp = Boolean.TRUE.equals(redis.hasKey("user:index"));
        } catch (Exception e) {
            redisUp = false;
        }
        health.put("status", redisUp ? "UP" : "DOWN");
        health.put("redis", redisUp);
        health.put("time", Instant.now().toEpochMilli());
        health.put("version", "3.0.0");
        return health;
    }

    private Map<String, Object> feed(List<Auction> auctions) {
        return Map.of("auctions", auctions, "serverNow", Instant.now().toEpochMilli());
    }
}
