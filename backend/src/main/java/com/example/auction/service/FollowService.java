package com.example.auction.service;

import com.example.auction.auth.AuthUser;
import com.example.auction.dto.UserView;
import com.example.auction.exception.AuctionExceptions;
import com.example.auction.model.User;
import com.example.auction.repo.UserRepository;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Seller following: users follow favorite sellers and get their listings surfaced. */
@Service
public class FollowService {

    private final StringRedisTemplate redis;
    private final UserRepository users;
    private final UserBlockService blocks;

    public FollowService(StringRedisTemplate redis, UserRepository users, UserBlockService blocks) {
        this.redis = redis;
        this.users = users;
        this.blocks = blocks;
    }

    public static String followingKey(String userId) { return "user:" + userId + ":following"; }
    public static String followersKey(String userId) { return "user:" + userId + ":followers"; }

    public void follow(AuthUser auth, String targetId) {
        User target = users.get(targetId)
                .orElseThrow(() -> new AuctionExceptions.ValidationException("User not found"));
        if (target.getId().equals(auth.id())) {
            throw new AuctionExceptions.ValidationException("You cannot follow yourself");
        }
        if (blocks.isBlocked(auth.id(), targetId)) {
            throw new AuctionExceptions.ConflictException("Unblock this user before following them");
        }
        if (blocks.isBlocked(targetId, auth.id())) {
            throw new AuctionExceptions.ForbiddenException("This user has blocked you");
        }
        redis.opsForSet().add(followingKey(auth.id()), targetId);
        redis.opsForSet().add(followersKey(targetId), auth.id());
    }

    public void unfollow(AuthUser auth, String targetId) {
        redis.opsForSet().remove(followingKey(auth.id()), targetId);
        redis.opsForSet().remove(followersKey(targetId), auth.id());
    }

    public List<UserView> following(String userId) {
        return resolve(redis.opsForSet().members(followingKey(userId)));
    }

    public List<UserView> followers(String userId) {
        return resolve(redis.opsForSet().members(followersKey(userId)));
    }

    public long followerCount(String userId) {
        Long n = redis.opsForSet().size(followersKey(userId));
        return n == null ? 0 : n;
    }

    public boolean isFollowing(String userId, String targetId) {
        return Boolean.TRUE.equals(redis.opsForSet().isMember(followingKey(userId), targetId));
    }

    private List<UserView> resolve(Set<String> ids) {
        List<UserView> out = new ArrayList<>();
        if (ids == null) return out;
        for (String id : ids) {
            users.get(id).map(u -> {
                u.setBalanceCents(users.balance(id));
                return UserView.of(u);
            }).ifPresent(out::add);
        }
        return out;
    }
}
