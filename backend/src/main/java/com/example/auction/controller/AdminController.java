package com.example.auction.controller;

import com.example.auction.auth.Auth;
import com.example.auction.auth.AuthUser;
import com.example.auction.dto.AdminUserUpdateRequest;
import com.example.auction.dto.UserView;
import com.example.auction.exception.AuctionExceptions;
import com.example.auction.model.Auction;
import com.example.auction.model.User;
import com.example.auction.repo.UserRepository;
import com.example.auction.service.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final UserService userService;
    private final AuctionService auctionService;
    private final UserRepository users;
    private final StringRedisTemplate redis;
    private final ActivityService activityService;
    private final NotificationService notifications;
    private final ReportService reportService;
    private final AnnouncementService announcements;
    private final ObjectMapper om;
    private final DefaultRedisScript<List<Object>> refundScript;
    private final long feeBps;
    private final long antiSnipeMs;
    private final long maxWalletCents;

    public AdminController(UserService userService, AuctionService auctionService,
                           UserRepository users, StringRedisTemplate redis,
                           ActivityService activityService, NotificationService notifications,
                           ReportService reportService, AnnouncementService announcements,
                           ObjectMapper om,
                           DefaultRedisScript<List<Object>> refundScript,
                           @Value("${auction.platform-fee-bps:500}") long feeBps,
                           @Value("${auction.anti-snipe-ms:30000}") long antiSnipeMs,
                           @Value("${auction.max-wallet-cents:100000000}") long maxWalletCents) {
        this.userService = userService;
        this.auctionService = auctionService;
        this.users = users;
        this.redis = redis;
        this.activityService = activityService;
        this.notifications = notifications;
        this.reportService = reportService;
        this.announcements = announcements;
        this.om = om;
        this.refundScript = refundScript;
        this.feeBps = feeBps;
        this.antiSnipeMs = antiSnipeMs;
        this.maxWalletCents = maxWalletCents;
    }

    @GetMapping("/stats")
    public Map<String, Object> stats(HttpServletRequest request) {
        Auth.requireRole(request, "ADMIN");
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("users", users.count());
        stats.put("activeAuctions", size(AuctionService.ACTIVE_INDEX));
        stats.put("scheduledAuctions", size(AuctionService.SCHEDULED_INDEX));
        stats.put("endedAuctions", size(AuctionService.ENDED_INDEX));
        stats.put("totalBids", number("platform:bids"));
        stats.put("grossMerchandiseValueCents", number("platform:gmv"));
        stats.put("platformRevenueCents", number("platform:revenue"));
        return stats;
    }

    @GetMapping("/activity")
    public List<Map<String, Object>> activity(HttpServletRequest request) {
        Auth.requireRole(request, "ADMIN");
        return activityService.list();
    }

    @GetMapping("/platform")
    public Map<String, Object> platform(HttpServletRequest request) {
        Auth.requireRole(request, "ADMIN");
        return Map.of(
                "feeBps", feeBps,
                "antiSnipeMs", antiSnipeMs,
                "maxWalletCents", maxWalletCents);
    }

    @GetMapping("/users")
    public List<UserView> users(HttpServletRequest request) {
        Auth.requireRole(request, "ADMIN");
        return userService.listAllForAdmin();
    }

    @GetMapping("/users/{id}")
    public Map<String, Object> userDetail(HttpServletRequest request, @PathVariable String id) {
        Auth.requireRole(request, "ADMIN");
        User user = users.get(id)
                .orElseThrow(() -> new AuctionExceptions.ValidationException("User not found"));
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("user", userService.listAllForAdmin().stream()
                .filter(u -> u.id().equals(id)).findFirst().orElse(UserView.of(user)));
        detail.put("bidsPlaced", Optional.ofNullable(redis.opsForList().size(UserRepository.bidsKey(id))).orElse(0L));
        detail.put("auctionsWon", auctionService.countWonBy(id));
        detail.put("listings", auctionService.countListingsBy(id));
        detail.put("notifications", notifications.list(new AuthUser(id, user.getName(), user.getEmail(), user.getRole())));
        return detail;
    }

    @PatchMapping("/users/{id}")
    public UserView updateUser(HttpServletRequest request, @PathVariable String id,
                               @Valid @RequestBody AdminUserUpdateRequest body) {
        AuthUser admin = Auth.requireRole(request, "ADMIN");
        return userService.adminUpdate(id, body.role(), body.banned(), admin);
    }

    @GetMapping("/auctions")
    public List<Auction> auctions(HttpServletRequest request) {
        Auth.requireRole(request, "ADMIN");
        List<Auction> all = new ArrayList<>(auctionService.listActive(null, null));
        all.addAll(auctionService.listScheduled());
        all.addAll(auctionService.listEnded());
        return all;
    }

    @PostMapping("/auctions/{id}/cancel")
    public Auction cancel(HttpServletRequest request, @PathVariable String id) {
        return auctionService.cancel(id, Auth.requireRole(request, "ADMIN"));
    }

    // ---------- reports, feedback, announcements ----------

    @GetMapping("/reports")
    public List<Map<String, Object>> reports(HttpServletRequest request) {
        Auth.requireRole(request, "ADMIN");
        return reportService.listAll();
    }

    @GetMapping("/feedback")
    public List<Map<String, Object>> feedback(HttpServletRequest request) {
        Auth.requireRole(request, "ADMIN");
        List<String> raw = redis.opsForList().range("feedback:all", 0, 199);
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

    @DeleteMapping("/feedback")
    public void clearFeedback(HttpServletRequest request) {
        Auth.requireRole(request, "ADMIN");
        redis.delete("feedback:all");
    }

    @PostMapping("/announcement")
    public void setAnnouncement(HttpServletRequest request, @RequestBody Map<String, String> body) {
        announcements.set(Auth.requireRole(request, "ADMIN"), body.get("text"));
    }

    @DeleteMapping("/announcement")
    public void clearAnnouncement(HttpServletRequest request) {
        Auth.requireRole(request, "ADMIN");
        announcements.clear();
    }

    /** Reverses a settled payment: refunds the buyer, claws back seller proceeds. */
    @PostMapping("/auctions/{id}/refund")
    public Map<String, Object> refund(HttpServletRequest request, @PathVariable String id) {
        AuthUser admin = Auth.requireRole(request, "ADMIN");
        Auction auction = auctionService.get(id);
        if (!auction.isPaid()) {
            throw new AuctionExceptions.ConflictException("Auction is not settled");
        }
        User seller = users.get(auction.getSellerId())
                .orElseThrow(() -> new AuctionExceptions.ValidationException("Seller not found"));
        String refundId = UUID.randomUUID().toString();
        List<Object> result = redis.execute(refundScript,
                List.of(
                        AuctionService.stateKey(id),
                        AuctionService.paymentKey(id),
                        UserRepository.walletKey(auction.getLeader()),
                        UserRepository.walletKey(seller.getId()),
                        "auction:" + id + ":refund",
                        WalletService.txKey(auction.getLeader()),
                        WalletService.txKey(seller.getId())),
                refundId, String.valueOf(Instant.now().toEpochMilli()));
        long code = ((Number) result.get(0)).longValue();
        if (code != 1) {
            throw new AuctionExceptions.ConflictException("Refund failed: " + result.get(1));
        }
        notifications.record(auction.getLeader(), "sold",
                "Your purchase of \"" + auction.getTitle() + "\" was refunded by an admin", id);
        notifications.record(seller.getId(), "sold",
                "The sale of \"" + auction.getTitle() + "\" was refunded by an admin", id);
        activityService.record("refund", admin.name() + " refunded \"" + auction.getTitle() + "\"", id);
        return Map.of("refundId", refundId, "auctionId", id);
    }

    private long size(String key) {
        Long n = redis.opsForSet().size(key);
        return n == null ? 0 : n;
    }

    private long number(String key) {
        String value = redis.opsForValue().get(key);
        return value == null ? 0 : Long.parseLong(value);
    }
}
