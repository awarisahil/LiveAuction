package com.example.auction.service;

import com.example.auction.auth.AuthUser;
import com.example.auction.exception.AuctionExceptions;
import com.example.auction.model.Auction;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Listing reports: users flag suspicious auctions; admins review the feed. */
@Service
public class ReportService {

    public static final String ALL_KEY = "reports:all";

    private final StringRedisTemplate redis;
    private final ObjectMapper om;
    private final AuctionService auctionService;

    public ReportService(StringRedisTemplate redis, ObjectMapper om, AuctionService auctionService) {
        this.redis = redis;
        this.om = om;
        this.auctionService = auctionService;
    }

    public Map<String, Object> report(AuthUser reporter, String auctionId, String reason) {
        Auction auction = auctionService.get(auctionId);
        String trimmed = reason == null ? "" : reason.trim();
        if (trimmed.isEmpty() || trimmed.length() > 300) {
            throw new AuctionExceptions.ValidationException("Reason must be 1-300 characters");
        }
        boolean already = listForUser(reporter.id()).stream()
                .anyMatch(r -> auctionId.equals(r.get("auctionId")));
        if (already) {
            throw new AuctionExceptions.ConflictException("You already reported this listing");
        }
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("id", UUID.randomUUID().toString().substring(0, 8));
        report.put("reporterId", reporter.id());
        report.put("reporterName", reporter.name());
        report.put("auctionId", auctionId);
        report.put("auctionTitle", auction.getTitle());
        report.put("sellerId", auction.getSellerId());
        report.put("reason", trimmed);
        report.put("at", System.currentTimeMillis());
        try {
            String json = om.writeValueAsString(report);
            redis.opsForList().leftPush(ALL_KEY, json);
            redis.opsForList().trim(ALL_KEY, 0, 199);
            redis.opsForList().leftPush("user:" + reporter.id() + ":reports", json);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to store report", e);
        }
        return report;
    }

    public List<Map<String, Object>> listForUser(String userId) {
        return parse(redis.opsForList().range("user:" + userId + ":reports", 0, 49));
    }

    public List<Map<String, Object>> listAll() {
        return parse(redis.opsForList().range(ALL_KEY, 0, 199));
    }

    private List<Map<String, Object>> parse(List<String> raw) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (raw == null) return out;
        for (String json : raw) {
            try {
                out.add(om.readValue(json, Map.class));
            } catch (Exception ignored) {
                // skip malformed
            }
        }
        return out;
    }
}
