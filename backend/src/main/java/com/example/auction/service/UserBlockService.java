package com.example.auction.service;

import com.example.auction.auth.AuthUser;
import com.example.auction.exception.AuctionExceptions;
import com.example.auction.model.User;
import com.example.auction.repo.UserRepository;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** User blocking: blocked users can't bid on your listings or follow you. */
@Service
public class UserBlockService {

    private final StringRedisTemplate redis;
    private final UserRepository users;

    public UserBlockService(StringRedisTemplate redis, UserRepository users) {
        this.redis = redis;
        this.users = users;
    }

    public static String blockedKey(String userId) { return "user:" + userId + ":blocked"; }

    public void block(AuthUser auth, String targetId) {
        User target = users.get(targetId)
                .orElseThrow(() -> new AuctionExceptions.ValidationException("User not found"));
        if (target.getId().equals(auth.id())) {
            throw new AuctionExceptions.ValidationException("You cannot block yourself");
        }
        redis.opsForSet().add(blockedKey(auth.id()), targetId);
    }

    public void unblock(AuthUser auth, String targetId) {
        redis.opsForSet().remove(blockedKey(auth.id()), targetId);
    }

    public boolean isBlocked(String blockerId, String targetId) {
        return Boolean.TRUE.equals(redis.opsForSet().isMember(blockedKey(blockerId), targetId));
    }

    public List<User> blockedList(String userId) {
        Set<String> ids = redis.opsForSet().members(blockedKey(userId));
        List<User> out = new ArrayList<>();
        if (ids == null) return out;
        for (String id : ids) {
            users.get(id).ifPresent(out::add);
        }
        return out;
    }
}
