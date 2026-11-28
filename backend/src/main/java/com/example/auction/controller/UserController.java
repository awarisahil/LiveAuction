package com.example.auction.controller;

import com.example.auction.auth.Auth;
import com.example.auction.auth.AuthUser;
import com.example.auction.dto.RatingRequest;
import com.example.auction.exception.AuctionExceptions;
import com.example.auction.model.User;
import com.example.auction.repo.UserRepository;
import com.example.auction.service.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserRepository users;
    private final AuctionService auctionService;
    private final StringRedisTemplate redis;
    private final RatingService ratings;
    private final FollowService follows;

    public UserController(UserRepository users, AuctionService auctionService,
                          StringRedisTemplate redis, RatingService ratings, FollowService follows) {
        this.users = users;
        this.auctionService = auctionService;
        this.redis = redis;
        this.ratings = ratings;
        this.follows = follows;
    }

    /** Public profile with activity stats, ratings aggregate and social counts. */
    @GetMapping("/{id}")
    public Map<String, Object> profile(@PathVariable String id, HttpServletRequest request) {
        User user = users.get(id)
                .orElseThrow(() -> new AuctionExceptions.ValidationException("User not found"));
        AuthUser auth = Auth.current(request);

        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("id", user.getId());
        profile.put("name", user.getName());
        profile.put("avatarEmoji", user.getAvatarEmoji());
        profile.put("bio", user.getBio());
        profile.put("role", user.getRole());
        profile.put("createdAt", user.getCreatedAt());
        Long bidCount = redis.opsForList().size(UserRepository.bidsKey(id));
        profile.put("bidsPlaced", bidCount == null ? 0 : bidCount);
        profile.put("auctionsWon", auctionService.countWonBy(id));
        profile.put("listings", auctionService.countListingsBy(id));
        profile.put("ratings", ratings.aggregateFor(id));
        profile.put("followerCount", follows.followerCount(id));
        profile.put("following", auth != null && follows.isFollowing(auth.id(), id));
        profile.put("canRate", auth != null && canRate(auth, id));
        return profile;
    }

    @GetMapping("/{id}/ratings")
    public List<Map<String, Object>> ratings(@PathVariable String id) {
        return ratings.listFor(id);
    }

    @PostMapping("/{id}/ratings")
    public Map<String, Object> rate(HttpServletRequest request, @PathVariable String id,
                                    @Valid @RequestBody RatingRequest body) {
        if (!id.equals(body.sellerId())) {
            throw new AuctionExceptions.ValidationException("Rating target mismatch");
        }
        return ratings.rate(Auth.require(request), id, body.stars(), body.comment());
    }

    @GetMapping("/{id}/followers")
    public Map<String, Object> followers(@PathVariable String id) {
        return Map.of(
                "count", follows.followerCount(id),
                "followers", follows.followers(id));
    }

    private boolean canRate(AuthUser rater, String sellerId) {
        if (rater.id().equals(sellerId)) return false;
        boolean purchased = auctionService.listEnded().stream().anyMatch(a ->
                sellerId.equals(a.getSellerId()) && rater.id().equals(a.getLeader()) && a.isPaid());
        boolean alreadyRated = ratings.listFor(sellerId).stream()
                .anyMatch(r -> rater.id().equals(r.get("raterId")));
        return purchased && !alreadyRated;
    }
}
