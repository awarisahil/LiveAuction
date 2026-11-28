package com.example.auction.service;

import com.example.auction.dto.OutboundEvent;
import com.example.auction.model.Auction;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * Auction timekeeper (1s tick):
 *  - activates scheduled auctions when their start time arrives,
 *  - flips expired auctions to ENDED exactly once (HSETNX-style claim),
 *  - notifies the winner and watchers ("ending soon" once per auction),
 *  - publishes lifecycle events to WebSocket subscribers.
 */
@Service
public class AuctionCloser {

    private static final long ENDING_SOON_WINDOW_MS = 5 * 60_000L;

    private final StringRedisTemplate redis;
    private final DefaultRedisScript<List<Object>> claimEndScript;
    private final DefaultRedisScript<List<Object>> setStatusScript;
    private final AuctionService auctionService;
    private final ApplicationEventPublisher publisher;
    private final NotificationService notifications;
    private final ActivityService activity;
    private final ObjectMapper om;

    public AuctionCloser(StringRedisTemplate redis,
                         DefaultRedisScript<List<Object>> claimEndScript,
                         DefaultRedisScript<List<Object>> setStatusScript,
                         AuctionService auctionService,
                         ApplicationEventPublisher publisher,
                         NotificationService notifications,
                         ActivityService activity,
                         ObjectMapper om) {
        this.redis = redis;
        this.claimEndScript = claimEndScript;
        this.setStatusScript = setStatusScript;
        this.auctionService = auctionService;
        this.publisher = publisher;
        this.notifications = notifications;
        this.activity = activity;
        this.om = om;
    }

    @Scheduled(fixedDelay = 1000)
    public void tick() {
        long now = Instant.now().toEpochMilli();
        activateScheduled(now);
        closeExpired(now);
        alertEndingSoon(now);
    }

    private void activateScheduled(long now) {
        Set<String> ids = redis.opsForSet().members(AuctionService.SCHEDULED_INDEX);
        if (ids == null) return;
        for (String id : ids) {
            try {
                Auction auction = auctionService.get(id);
                if (auction.getStartsAt() > now) continue;
                List<Object> result = redis.execute(setStatusScript,
                        List.of(AuctionService.stateKey(id)), "SCHEDULED", "ACTIVE");
                if (((Number) result.get(0)).longValue() != 1) continue;
                redis.opsForSet().remove(AuctionService.SCHEDULED_INDEX, id);
                redis.opsForSet().add(AuctionService.ACTIVE_INDEX, id);
                publish(id, "AUCTION_STARTED", auctionService.get(id));
                activity.record("started", "\"" + auction.getTitle() + "\" went live", id);
            } catch (Exception ignored) {
                // retried next tick
            }
        }
    }

    private void closeExpired(long now) {
        Set<String> ids = redis.opsForSet().members(AuctionService.ACTIVE_INDEX);
        if (ids == null) return;
        for (String id : ids) {
            try {
                Auction auction = auctionService.get(id);
                if (auction.getEndsAt() > now) continue;

                List<Object> result = redis.execute(claimEndScript,
                        List.of(AuctionService.stateKey(id)), String.valueOf(now));
                if (((Number) result.get(0)).longValue() != 1) continue;

                redis.opsForSet().remove(AuctionService.ACTIVE_INDEX, id);
                redis.opsForSet().add(AuctionService.ENDED_INDEX, id);

                Auction ended = auctionService.get(id);
                publish(id, "AUCTION_ENDED", ended);
                if (ended.getLeader() != null) {
                    notifications.record(ended.getLeader(), "sold",
                            "You won \"" + ended.getTitle() + "\" — settle it before it's gone", id);
                }
                for (String watcher : auctionService.watchers(id)) {
                    notifications.record(watcher, "ending",
                            "\"" + ended.getTitle() + "\" has ended", id);
                }
                activity.record("ended", "\"" + ended.getTitle() + "\" ended"
                        + (ended.getLeaderName() != null ? " — won by " + ended.getLeaderName() : ""), id);
            } catch (Exception ignored) {
                // retried next tick
            }
        }
    }

    private void alertEndingSoon(long now) {
        Set<String> ids = redis.opsForSet().members(AuctionService.ACTIVE_INDEX);
        if (ids == null) return;
        for (String id : ids) {
            try {
                Auction auction = auctionService.get(id);
                long remain = auction.getEndsAt() - now;
                if (remain < 0 || remain > ENDING_SOON_WINDOW_MS) continue;
                Boolean fresh = redis.opsForValue().setIfAbsent(
                        "auction:" + id + ":endingAlerted", "1", java.time.Duration.ofHours(24));
                if (!Boolean.TRUE.equals(fresh)) continue;
                for (String watcher : auctionService.watchers(id)) {
                    notifications.record(watcher, "ending",
                            "\"" + auction.getTitle() + "\" ends in under 5 minutes", id);
                }
            } catch (Exception ignored) {
                // retried next tick
            }
        }
    }

    private void publish(String auctionId, String type, Object payload) {
        try {
            String event = om.createObjectNode()
                    .put("type", type)
                    .set("auction", om.valueToTree(payload))
                    .toString();
            publisher.publishEvent(new OutboundEvent(
                    "/topic/auction/" + auctionId + "/events", event));
        } catch (Exception ignored) {
            // best-effort
        }
    }
}
