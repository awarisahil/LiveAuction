package com.example.auction.service;

import com.example.auction.auth.AuthUser;
import com.example.auction.exception.AuctionExceptions;
import com.example.auction.model.Auction;
import com.example.auction.model.User;
import com.example.auction.repo.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Seller ratings: only buyers who won and paid for a seller's item can rate. */
@Service
public class RatingService {

    private final StringRedisTemplate redis;
    private final ObjectMapper om;
    private final UserRepository users;
    private final AuctionService auctionService;
    private final NotificationService notifications;

    public RatingService(StringRedisTemplate redis, ObjectMapper om, UserRepository users,
                         AuctionService auctionService, NotificationService notifications) {
        this.redis = redis;
        this.om = om;
        this.users = users;
        this.auctionService = auctionService;
        this.notifications = notifications;
    }

    public static String ratingKey(String userId) { return "rating:" + userId; }
    public static String aggKey(String userId) { return "rating:" + userId + ":agg"; }

    public Map<String, Object> rate(AuthUser rater, String sellerId, int stars, String comment) {
        if (stars < 1 || stars > 5) {
            throw new AuctionExceptions.ValidationException("Stars must be 1-5");
        }
        if (sellerId.equals(rater.id())) {
            throw new AuctionExceptions.ValidationException("You cannot rate yourself");
        }
        User seller = users.get(sellerId)
                .orElseThrow(() -> new AuctionExceptions.ValidationException("User not found"));
        boolean eligible = auctionService.listEnded().stream().anyMatch(a ->
                sellerId.equals(a.getSellerId()) && rater.id().equals(a.getLeader()) && a.isPaid());
        if (!eligible) {
            throw new AuctionExceptions.ForbiddenException(
                    "Only buyers who completed a purchase from this seller can rate");
        }
        boolean alreadyRated = listFor(sellerId).stream()
                .anyMatch(r -> rater.id().equals(r.get("raterId")));
        if (alreadyRated) {
            throw new AuctionExceptions.ConflictException("You already rated this seller");
        }

        Map<String, Object> rating = new LinkedHashMap<>();
        rating.put("id", UUID.randomUUID().toString().substring(0, 8));
        rating.put("raterId", rater.id());
        rating.put("raterName", rater.name());
        rating.put("stars", stars);
        rating.put("comment", comment == null ? "" : comment);
        rating.put("at", System.currentTimeMillis());
        try {
            redis.opsForList().leftPush(ratingKey(sellerId), om.writeValueAsString(rating));
            redis.opsForList().trim(ratingKey(sellerId), 0, 499);
            redis.opsForHash().increment(aggKey(sellerId), "sum", stars);
            redis.opsForHash().increment(aggKey(sellerId), "count", 1);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to store rating", e);
        }
        notifications.record(sellerId, "rating",
                rater.name() + " rated you " + stars + " stars", null);
        return rating;
    }

    public List<Map<String, Object>> listFor(String userId) {
        List<String> raw = redis.opsForList().range(ratingKey(userId), 0, 499);
        List<Map<String, Object>> out = new ArrayList<>();
        if (raw == null) return out;
        for (String json : raw) {
            try {
                out.add(om.readValue(json, Map.class));
            } catch (Exception ignored) {
                // skip
            }
        }
        return out;
    }

    public Map<String, Object> aggregateFor(String userId) {
        Object sum = redis.opsForHash().get(aggKey(userId), "sum");
        Object count = redis.opsForHash().get(aggKey(userId), "count");
        long c = count == null ? 0 : Long.parseLong(count.toString());
        double avg = (c == 0 || sum == null) ? 0
                : Math.round((Double.parseDouble(sum.toString()) / c) * 10.0) / 10.0;
        return Map.of("average", avg, "count", c);
    }
}
