package com.example.auction.service;

import com.example.auction.auth.AuthUser;
import com.example.auction.dto.OutboundEvent;
import com.example.auction.exception.AuctionExceptions;
import com.example.auction.model.Auction;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Mock order tracking. A shipment is created when a payment settles and
 * auto-advances PAID → SHIPPED → IN_TRANSIT → DELIVERED on a demo schedule.
 * The buyer can confirm delivery early; both parties get notifications and
 * WebSocket updates on every transition.
 */
@Service
public class ShipmentService {

    public static final String ACTIVE_SET = "shipments:active";

    private static final Map<String, Long> NEXT_AFTER_MS = Map.of(
            "PAID", 20_000L,
            "SHIPPED", 60_000L,
            "IN_TRANSIT", 90_000L);

    private final StringRedisTemplate redis;
    private final ObjectMapper om;
    private final ApplicationEventPublisher publisher;
    private final NotificationService notifications;
    private final AuctionService auctionService;

    public ShipmentService(StringRedisTemplate redis, ObjectMapper om,
                           ApplicationEventPublisher publisher,
                           NotificationService notifications, AuctionService auctionService) {
        this.redis = redis;
        this.om = om;
        this.publisher = publisher;
        this.notifications = notifications;
        this.auctionService = auctionService;
    }

    public static String key(String auctionId) { return "shipment:" + auctionId; }

    public void create(String auctionId, String buyerId, String sellerId) {
        try {
            ObjectNode node = om.createObjectNode();
            node.put("auctionId", auctionId);
            node.put("buyerId", buyerId);
            node.put("sellerId", sellerId);
            node.put("status", "PAID");
            node.putArray("history").addObject()
                    .put("status", "PAID").put("at", Instant.now().toEpochMilli());
            redis.opsForValue().set(key(auctionId), om.writeValueAsString(node), Duration.ofHours(24));
            redis.opsForSet().add(ACTIVE_SET, auctionId);
        } catch (Exception e) {
            // shipments are best-effort garnish on top of the settled payment
        }
    }

    public Map<String, Object> get(String auctionId) {
        try {
            String json = redis.opsForValue().get(key(auctionId));
            if (json == null) throw new AuctionExceptions.ValidationException("No shipment for this auction");
            return om.readValue(json, Map.class);
        } catch (AuctionExceptions.ValidationException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to read shipment", e);
        }
    }

    public Map<String, Object> confirmDelivery(AuthUser auth, String auctionId) {
        Map<String, Object> shipment = get(auctionId);
        if (!auth.id().equals(shipment.get("buyerId"))) {
            throw new AuctionExceptions.ForbiddenException("Only the buyer can confirm delivery");
        }
        String status = String.valueOf(shipment.get("status"));
        if ("DELIVERED".equals(status)) {
            return shipment;
        }
        advance(auctionId, "DELIVERED");
        return get(auctionId);
    }

    @Scheduled(fixedDelay = 10_000)
    public void tick() {
        Set<String> ids = redis.opsForSet().members(ACTIVE_SET);
        if (ids == null) return;
        long now = Instant.now().toEpochMilli();
        for (String auctionId : ids) {
            try {
                Map<String, Object> shipment = get(auctionId);
                String status = String.valueOf(shipment.get("status"));
                Long nextAfter = NEXT_AFTER_MS.get(status);
                if (nextAfter == null) continue; // DELIVERED or unknown
                List<Map<String, Object>> history = (List<Map<String, Object>>) shipment.get("history");
                long lastAt = ((Number) history.get(history.size() - 1).get("at")).longValue();
                if (now - lastAt < nextAfter) continue;
                advance(auctionId, switch (status) {
                    case "PAID" -> "SHIPPED";
                    case "SHIPPED" -> "IN_TRANSIT";
                    default -> "DELIVERED";
                });
            } catch (Exception ignored) {
                // skip this tick for this shipment
            }
        }
    }

    private void advance(String auctionId, String newStatus) {
        try {
            var tree = (ObjectNode) om.readTree(redis.opsForValue().get(key(auctionId)));
            tree.put("status", newStatus);
            ((com.fasterxml.jackson.databind.node.ArrayNode) tree.get("history"))
                    .addObject().put("status", newStatus).put("at", Instant.now().toEpochMilli());
            redis.opsForValue().set(key(auctionId), om.writeValueAsString(tree), Duration.ofHours(24));
            if ("DELIVERED".equals(newStatus)) {
                redis.opsForSet().remove(ACTIVE_SET, auctionId);
            }

            Auction auction = auctionService.get(auctionId);
            String buyerId = tree.get("buyerId").asText();
            String sellerId = tree.get("sellerId").asText();
            notifications.record(buyerId, "sold",
                    "Update on \"" + auction.getTitle() + "\": " + newStatus.toLowerCase(), auctionId);
            notifications.record(sellerId, "sold",
                    "\"" + auction.getTitle() + "\" shipment: " + newStatus.toLowerCase(), auctionId);

            String event = om.createObjectNode()
                    .put("type", "SHIPMENT_UPDATE")
                    .put("auctionId", auctionId)
                    .put("status", newStatus)
                    .toString();
            publisher.publishEvent(new OutboundEvent("/topic/auction/" + auctionId + "/events", event));
        } catch (Exception ignored) {
            // best-effort
        }
    }
}
