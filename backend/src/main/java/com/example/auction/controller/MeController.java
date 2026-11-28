package com.example.auction.controller;

import com.example.auction.auth.Auth;
import com.example.auction.auth.AuthUser;
import com.example.auction.dto.DepositRequest;
import com.example.auction.dto.PaymentReceipt;
import com.example.auction.dto.UpdateProfileRequest;
import com.example.auction.dto.UserView;
import com.example.auction.dto.WithdrawRequest;
import com.example.auction.model.Auction;
import com.example.auction.model.Bid;
import com.example.auction.repo.UserRepository;
import com.example.auction.service.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api/me")
public class MeController {

    private final UserService userService;
    private final AuctionService auctionService;
    private final UserRepository users;
    private final StringRedisTemplate redis;
    private final ObjectMapper om;
    private final NotificationService notifications;
    private final WalletService wallets;
    private final FollowService follows;
    private final BadgeService badges;
    private final SettingsService settings;

    public MeController(UserService userService, AuctionService auctionService,
                        UserRepository users, StringRedisTemplate redis, ObjectMapper om,
                        NotificationService notifications, WalletService wallets,
                        FollowService follows, BadgeService badges, SettingsService settings) {
        this.userService = userService;
        this.auctionService = auctionService;
        this.users = users;
        this.redis = redis;
        this.om = om;
        this.notifications = notifications;
        this.wallets = wallets;
        this.follows = follows;
        this.badges = badges;
        this.settings = settings;
    }

    @GetMapping
    public UserView me(HttpServletRequest request) {
        return userService.profile(Auth.require(request));
    }

    @PatchMapping
    public UserView update(HttpServletRequest request,
                           @Valid @RequestBody UpdateProfileRequest body) {
        return userService.updateProfile(Auth.require(request), body);
    }

    // ---------- wallet ----------

    @PostMapping("/wallet/deposit")
    public UserView deposit(HttpServletRequest request,
                            @Valid @RequestBody DepositRequest body) {
        return userService.deposit(Auth.require(request), body.amountCents());
    }

    @PostMapping("/wallet/withdraw")
    public UserView withdraw(HttpServletRequest request,
                             @Valid @RequestBody WithdrawRequest body) {
        AuthUser auth = Auth.require(request);
        wallets.withdraw(auth, body.amountCents());
        return userService.profile(auth);
    }

    @GetMapping("/wallet/transactions")
    public List<Map<String, Object>> walletTransactions(HttpServletRequest request) {
        return wallets.transactions(Auth.require(request).id());
    }

    // ---------- activity ----------

    @GetMapping("/bids")
    public List<BidView> myBids(HttpServletRequest request) {
        AuthUser auth = Auth.require(request);
        List<String> raw = redis.opsForList().range(UserRepository.bidsKey(auth.id()), 0, 49);
        List<BidView> views = new ArrayList<>();
        if (raw == null) return views;
        for (String json : raw) {
            try {
                Bid bid = om.readValue(json, Bid.class);
                String title = auctionService.get(bid.auctionId()).getTitle();
                views.add(new BidView(bid.id(), bid.auctionId(), title, bid.amountCents(), bid.at()));
            } catch (Exception ignored) {
                // auction gone; skip
            }
        }
        return views;
    }

    @GetMapping("/winnings")
    public List<Auction> winnings(HttpServletRequest request) {
        AuthUser auth = Auth.require(request);
        return auctionService.listEnded().stream()
                .filter(a -> auth.id().equals(a.getLeader()))
                .toList();
    }

    @GetMapping("/listings")
    public List<Auction> listings(HttpServletRequest request) {
        AuthUser auth = Auth.require(request);
        List<Auction> all = new ArrayList<>(auctionService.listActive(null, null));
        all.addAll(auctionService.listEnded());
        all.addAll(auctionService.listScheduled());
        return all.stream().filter(a -> auth.id().equals(a.getSellerId())).toList();
    }

    @GetMapping("/payments")
    public List<PaymentReceipt> payments(HttpServletRequest request) {
        AuthUser auth = Auth.require(request);
        List<String> raw = redis.opsForList().range(UserRepository.paymentsKey(auth.id()), 0, 49);
        List<PaymentReceipt> receipts = new ArrayList<>();
        if (raw == null) return receipts;
        for (String json : raw) {
            try {
                var tree = om.readTree(json);
                receipts.add(new PaymentReceipt(
                        tree.get("id").asText(), "",
                        tree.get("payer").asText(),
                        tree.get("amountCents").asLong(),
                        tree.has("feeCents") ? tree.get("feeCents").asLong() : 0,
                        tree.get("paidAt").asLong()));
            } catch (Exception ignored) {
                // skip malformed
            }
        }
        return receipts;
    }

    // ---------- notifications ----------

    @GetMapping("/notifications")
    public List<Map<String, Object>> notifications(HttpServletRequest request) {
        return notifications.list(Auth.require(request));
    }

    @GetMapping("/notifications/unread-count")
    public Map<String, Long> unreadCount(HttpServletRequest request) {
        return Map.of("unread", notifications.unreadCount(Auth.require(request)));
    }

    @PostMapping("/notifications/read-all")
    public void markAllRead(HttpServletRequest request) {
        notifications.markAllRead(Auth.require(request));
    }

    // ---------- social ----------

    @PutMapping("/follow/{userId}")
    public void follow(HttpServletRequest request, @PathVariable String userId) {
        follows.follow(Auth.require(request), userId);
    }

    @DeleteMapping("/follow/{userId}")
    public void unfollow(HttpServletRequest request, @PathVariable String userId) {
        follows.unfollow(Auth.require(request), userId);
    }

    @GetMapping("/following")
    public List<UserView> following(HttpServletRequest request) {
        return follows.following(Auth.require(request).id());
    }

    // ---------- gamification & preferences ----------

    @GetMapping("/badges")
    public List<String> badges(HttpServletRequest request) {
        return badges.compute(Auth.require(request));
    }

    @GetMapping("/settings")
    public Map<String, Boolean> settings(HttpServletRequest request) {
        return settings.get(Auth.require(request).id());
    }

    @PutMapping("/settings")
    public Map<String, Boolean> updateSettings(HttpServletRequest request,
                                               @RequestBody Map<String, Boolean> body) {
        return settings.update(Auth.require(request).id(), body);
    }

    // ---------- watchlist ----------

    @PutMapping("/watchlist/{auctionId}")
    public void watch(HttpServletRequest request, @PathVariable String auctionId) {
        AuthUser auth = Auth.require(request);
        auctionService.get(auctionId);
        redis.opsForSet().add(UserRepository.watchKey(auth.id()), auctionId);
    }

    @DeleteMapping("/watchlist/{auctionId}")
    public void unwatch(HttpServletRequest request, @PathVariable String auctionId) {
        AuthUser auth = Auth.require(request);
        redis.opsForSet().remove(UserRepository.watchKey(auth.id()), auctionId);
    }

    @GetMapping("/watchlist")
    public List<Auction> watchlist(HttpServletRequest request) {
        AuthUser auth = Auth.require(request);
        Set<String> ids = redis.opsForSet().members(UserRepository.watchKey(auth.id()));
        List<Auction> auctions = new ArrayList<>();
        if (ids == null) return auctions;
        for (String id : ids) {
            try {
                auctions.add(auctionService.get(id));
            } catch (Exception ignored) {
                // dropped auction; skip
            }
        }
        return auctions;
    }

    public record BidView(String id, String auctionId, String auctionTitle,
                          long amountCents, long at) {}
}
