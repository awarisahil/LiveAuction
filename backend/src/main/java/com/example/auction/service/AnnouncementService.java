package com.example.auction.service;

import com.example.auction.auth.AuthUser;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.Map;

/** Site-wide announcement banner (admin-controlled). */
@Service
public class AnnouncementService {

    public static final String KEY = "platform:announcement";

    private final StringRedisTemplate redis;
    private final ObjectMapper om;

    public AnnouncementService(StringRedisTemplate redis, ObjectMapper om) {
        this.redis = redis;
        this.om = om;
    }

    public void set(AuthUser admin, String text) {
        try {
            redis.opsForValue().set(KEY, om.writeValueAsString(Map.of(
                    "text", text, "by", admin.name(), "at", System.currentTimeMillis())));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to store announcement", e);
        }
    }

    public void clear() {
        redis.delete(KEY);
    }

    public Map<String, Object> get() {
        try {
            String json = redis.opsForValue().get(KEY);
            return json == null ? null : om.readValue(json, Map.class);
        } catch (Exception e) {
            return null;
        }
    }
}
