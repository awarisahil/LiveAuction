package com.example.auction.service;

import com.example.auction.auth.AuthUser;
import com.example.auction.exception.AuctionExceptions;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Per-user notification inbox. Every user-facing event (outbid, auction won,
 * watched auction ending, item sold, rating received) lands here, respecting
 * the user's notification settings.
 */
@Service
public class NotificationService {

    public static final String KEY_PREFIX = "user:";

    private final StringRedisTemplate redis;
    private final ObjectMapper om;
    private final SettingsService settings;

    public NotificationService(StringRedisTemplate redis, ObjectMapper om, SettingsService settings) {
        this.redis = redis;
        this.om = om;
        this.settings = settings;
    }

    public static String notifKey(String userId) { return KEY_PREFIX + userId + ":notifications"; }

    /** Records a notification unless the user disabled this category. */
    public void record(String userId, String type, String text, String auctionId) {
        if (userId == null || userId.isBlank()) return;
        if (!settings.isEnabled(userId, type)) return;
        try {
            String json = om.writeValueAsString(Map.of(
                    "id", UUID.randomUUID().toString().substring(0, 8),
                    "type", type,
                    "text", text,
                    "auctionId", auctionId == null ? "" : auctionId,
                    "at", System.currentTimeMillis(),
                    "read", false));
            redis.opsForList().leftPush(notifKey(userId), json);
            redis.opsForList().trim(notifKey(userId), 0, 99);
        } catch (Exception ignored) {
            // notifications are best-effort
        }
    }

    public List<Map<String, Object>> list(AuthUser auth) {
        require(auth);
        List<String> raw = redis.opsForList().range(notifKey(auth.id()), 0, 99);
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

    public long unreadCount(AuthUser auth) {
        require(auth);
        return list(auth).stream().filter(n -> !Boolean.TRUE.equals(n.get("read"))).count();
    }

    public void markAllRead(AuthUser auth) {
        require(auth);
        List<String> raw = redis.opsForList().range(notifKey(auth.id()), 0, 99);
        if (raw == null) return;
        for (int i = 0; i < raw.size(); i++) {
            try {
                ObjectNode node = (ObjectNode) om.readTree(raw.get(i));
                if (!node.get("read").asBoolean()) {
                    node.put("read", true);
                    redis.opsForList().set(notifKey(auth.id()), i, om.writeValueAsString(node));
                }
            } catch (Exception ignored) {
                // skip
            }
        }
    }

    private static void require(AuthUser auth) {
        if (auth == null) throw new AuctionExceptions.UnauthorizedException();
    }
}
