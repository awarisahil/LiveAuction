package com.example.auction.controller;

import com.example.auction.auth.Auth;
import com.example.auction.auth.AuthUser;
import com.example.auction.dto.CreateAuctionRequest;
import com.example.auction.dto.ExtendRequest;
import com.example.auction.dto.QuestionRequest;
import com.example.auction.model.Auction;
import com.example.auction.model.Bid;
import com.example.auction.service.AuctionService;
import com.example.auction.service.QuestionService;
import com.example.auction.service.ReportService;
import com.example.auction.service.ShipmentService;
import com.example.auction.service.SummaryService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/auctions")
public class AuctionController {

    private final AuctionService auctionService;
    private final QuestionService questions;
    private final SummaryService watchers;
    private final ReportService reports;
    private final ShipmentService shipments;

    public AuctionController(AuctionService auctionService, QuestionService questions,
                             SummaryService watchers, ReportService reports, ShipmentService shipments) {
        this.auctionService = auctionService;
        this.questions = questions;
        this.watchers = watchers;
        this.reports = reports;
        this.shipments = shipments;
    }

    @GetMapping
    public AuctionListResponse list(@RequestParam(required = false) String q,
                                    @RequestParam(required = false) String category,
                                    @RequestParam(required = false) String sort,
                                    @RequestParam(required = false) Long minCents,
                                    @RequestParam(required = false) Long maxCents) {
        return new AuctionListResponse(
                auctionService.listActive(q, category, sort, minCents, maxCents), now());
    }

    @GetMapping("/{id}")
    public AuctionDetailResponse detail(@PathVariable String id) {
        Auction auction = auctionService.get(id);
        List<Bid> recent = auctionService.recentBids(id, 50);
        List<Map<String, Object>> qa = questions.listFor(id);
        return new AuctionDetailResponse(auction, now(), recent, qa);
    }

    @PostMapping
    public Auction create(HttpServletRequest request,
                          @Valid @RequestBody CreateAuctionRequest body) {
        return auctionService.create(Auth.requireRole(request, "SELLER"), body);
    }

    // ---------- lifecycle operations ----------

    @PostMapping("/{id}/buy-now")
    public Auction buyNow(HttpServletRequest request, @PathVariable String id,
                          @RequestHeader(value = "Idempotency-Key", required = false) String idemKey) {
        return auctionService.buyNow(id, Auth.require(request), idemKey);
    }

    @PostMapping("/{id}/extend")
    public Auction extend(HttpServletRequest request, @PathVariable String id,
                          @Valid @RequestBody ExtendRequest body) {
        return auctionService.extend(id, Auth.require(request), body.minutes());
    }

    @PostMapping("/{id}/relist")
    public Auction relist(HttpServletRequest request, @PathVariable String id,
                          @RequestParam @jakarta.validation.constraints.Min(1) int durationMinutes) {
        return auctionService.relist(id, Auth.require(request), durationMinutes);
    }

    // ---------- engagement & safety ----------

    @GetMapping("/{id}/watchers")
    public Map<String, Object> watchers(@PathVariable String id) {
        auctionService.get(id);
        return Map.of("count", watchers.watcherCount(id));
    }

    @PostMapping("/{id}/report")
    public Map<String, Object> report(HttpServletRequest request, @PathVariable String id,
                                      @RequestBody Map<String, String> body) {
        return reports.report(Auth.require(request), id, body.get("reason"));
    }

    @GetMapping("/{id}/shipment")
    public Map<String, Object> shipment(@PathVariable String id) {
        return shipments.get(id);
    }

    // ---------- Q&A ----------

    @PostMapping("/{id}/questions")
    public Map<String, Object> ask(HttpServletRequest request, @PathVariable String id,
                                   @Valid @RequestBody QuestionRequest body) {
        return questions.ask(Auth.require(request), id, body.text());
    }

    @PostMapping("/{id}/questions/{questionId}/answer")
    public Map<String, Object> answer(HttpServletRequest request, @PathVariable String id,
                                      @PathVariable String questionId,
                                      @RequestBody Map<String, String> body) {
        return questions.answer(Auth.require(request), id, questionId, body.get("text"));
    }

    private static long now() {
        return Instant.now().toEpochMilli();
    }

    public record AuctionListResponse(List<Auction> auctions, long serverNow) {}
    public record AuctionDetailResponse(Auction auction, long serverNow, List<Bid> recentBids,
                                        List<Map<String, Object>> questions) {}
}
