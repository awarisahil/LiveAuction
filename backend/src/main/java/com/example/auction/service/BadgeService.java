package com.example.auction.service;

import com.example.auction.auth.AuthUser;
import com.example.auction.repo.UserRepository;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/** Achievement badges computed from live platform activity. */
@Service
public class BadgeService {

    private final AuctionService auctionService;
    private final UserRepository users;
    private final StringRedisTemplate redis;

    public BadgeService(AuctionService auctionService, UserRepository users, StringRedisTemplate redis) {
        this.auctionService = auctionService;
        this.users = users;
        this.redis = redis;
    }

    public List<String> compute(AuthUser auth) {
        List<String> badges = new ArrayList<>();
        long won = auctionService.countWonBy(auth.id());
        long bids = size(UserRepository.bidsKey(auth.id()));
        long listings = auctionService.countListingsBy(auth.id());
        long sales = auctionService.listEnded().stream()
                .filter(a -> auth.id().equals(a.getSellerId()) && a.isPaid()).count();
        long balance = users.balance(auth.id());

        if (won >= 1) badges.add("First Win");
        if (won >= 5) badges.add("Collector");
        if (bids >= 10) badges.add("Active Bidder");
        if (listings >= 3) badges.add("Entrepreneur");
        if (sales >= 3) badges.add("Power Seller");
        if (balance >= 1_000_000) badges.add("Whale");
        if (listings == 0 && won == 0 && bids == 0) badges.add("Fresh Face");
        return badges;
    }

    private long size(String key) {
        Long n = redis.opsForList().size(key);
        return n == null ? 0 : n;
    }
}
