package com.example.auction.service;

import com.example.auction.auth.AuthUser;
import com.example.auction.exception.AuctionExceptions;
import com.example.auction.model.Auction;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Public buyer-to-seller Q&A on each auction listing. */
@Service
public class QuestionService {

    private final StringRedisTemplate redis;
    private final ObjectMapper om;
    private final AuctionService auctionService;
    private final NotificationService notifications;

    public QuestionService(StringRedisTemplate redis, ObjectMapper om,
                           AuctionService auctionService, NotificationService notifications) {
        this.redis = redis;
        this.om = om;
        this.auctionService = auctionService;
        this.notifications = notifications;
    }

    public static String questionsKey(String auctionId) { return "auction:" + auctionId + ":questions"; }

    public Map<String, Object> ask(AuthUser asker, String auctionId, String text) {
        Auction auction = auctionService.get(auctionId);
        String trimmed = text == null ? "" : text.trim();
        if (trimmed.isEmpty() || trimmed.length() > 300) {
            throw new AuctionExceptions.ValidationException("Question must be 1-300 characters");
        }
        Map<String, Object> question = new LinkedHashMap<>();
        question.put("id", UUID.randomUUID().toString().substring(0, 8));
        question.put("askerId", asker.id());
        question.put("askerName", asker.name());
        question.put("text", trimmed);
        question.put("at", System.currentTimeMillis());
        question.put("answer", null);
        try {
            redis.opsForList().leftPush(questionsKey(auctionId), om.writeValueAsString(question));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to store question", e);
        }
        notifications.record(auction.getSellerId(), "sold",
                asker.name() + " asked a question on \"" + auction.getTitle() + "\"", auctionId);
        return question;
    }

    public Map<String, Object> answer(AuthUser answerer, String auctionId, String questionId, String text) {
        Auction auction = auctionService.get(auctionId);
        boolean allowed = answerer.isAdmin() || answerer.id().equals(auction.getSellerId());
        if (!allowed) {
            throw new AuctionExceptions.ForbiddenException("Only the seller can answer questions");
        }
        List<String> raw = redis.opsForList().range(questionsKey(auctionId), 0, 99);
        if (raw == null) {
            throw new AuctionExceptions.ValidationException("Question not found");
        }
        for (int i = 0; i < raw.size(); i++) {
            try {
                var tree = om.readTree(raw.get(i));
                if (questionId.equals(tree.get("id").asText())) {
                    if (tree.hasNonNull("answer")) {
                        throw new AuctionExceptions.ConflictException("Already answered");
                    }
                    ObjectNode updated = ((ObjectNode) tree).deepCopy();
                    updated.put("answer", text == null ? "" : text.trim());
                    updated.put("answeredAt", System.currentTimeMillis());
                    redis.opsForList().set(questionsKey(auctionId), i, om.writeValueAsString(updated));
                    notifications.record(tree.get("askerId").asText(), "sold",
                            "Your question on \"" + auction.getTitle() + "\" was answered", auctionId);
                    return om.readValue(om.writeValueAsString(updated), Map.class);
                }
            } catch (AuctionExceptions.ConflictException e) {
                throw e;
            } catch (Exception ignored) {
                // keep scanning
            }
        }
        throw new AuctionExceptions.ValidationException("Question not found");
    }

    public List<Map<String, Object>> listFor(String auctionId) {
        List<String> raw = redis.opsForList().range(questionsKey(auctionId), 0, 99);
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
