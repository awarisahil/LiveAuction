package com.example.auction.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Platform-wide activity feed for the admin console (capped at 200 entries). */
@Service
public class ActivityService {

    public static final String KEY = "platform:activity";

    private final StringRedisTemplate redis;
    private final ObjectMapper om;

    public ActivityService(StringRedisTemplate redis, ObjectMapper om) {
        this.redis = redis;
        this.om = om;
    }

    public void record(String type, String text, String auctionId) {
        try {
            String json = om.writeValueAsString(Map.of(
                    "type", type, "text", text,
                    "auctionId", auctionId == null ? "" : auctionId,
                    "at", System.currentTimeMillis()));
            redis.opsForList().leftPush(KEY, json);
            redis.opsForList().trim(KEY, 0, 199);
        } catch (Exception ignored) {
            // best-effort
        }
    }

    public List<Map<String, Object>> list() {
        List<String> raw = redis.opsForList().range(KEY, 0, 199);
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
}
