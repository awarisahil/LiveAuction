package com.example.auction.service;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/** Notification preferences, stored per user with everything on by default. */
@Service
public class SettingsService {

    public static final Map<String, String> TYPE_TO_SETTING = Map.of(
            "outbid", "notifyOutbid",
            "ending", "notifyEndingSoon",
            "sold", "notifySold",
            "rating", "notifyRating");

    private final StringRedisTemplate redis;

    public SettingsService(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public static String settingsKey(String userId) { return "user:" + userId + ":settings"; }

    public boolean isEnabled(String userId, String type) {
        String setting = TYPE_TO_SETTING.get(type);
        if (setting == null) return true;
        Object value = redis.opsForHash().get(settingsKey(userId), setting);
        return value == null || !"0".equals(value.toString());
    }

    public Map<String, Boolean> get(String userId) {
        Map<String, Boolean> out = new LinkedHashMap<>();
        for (String setting : TYPE_TO_SETTING.values()) {
            Object value = redis.opsForHash().get(settingsKey(userId), setting);
            out.put(setting, value == null || !"0".equals(value.toString()));
        }
        return out;
    }

    public Map<String, Boolean> update(String userId, Map<String, Boolean> prefs) {
        for (var entry : prefs.entrySet()) {
            if (TYPE_TO_SETTING.containsValue(entry.getKey())) {
                redis.opsForHash().put(settingsKey(userId), entry.getKey(), entry.getValue() ? "1" : "0");
            }
        }
        return get(userId);
    }
}
