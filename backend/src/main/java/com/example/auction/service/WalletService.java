package com.example.auction.service;

import com.example.auction.auth.AuthUser;
import com.example.auction.exception.AuctionExceptions;
import com.example.auction.repo.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Wallet ledger: every balance movement records an entry (deposit, payment, sale, withdraw, refund). */
@Service
public class WalletService {

    private final StringRedisTemplate redis;
    private final ObjectMapper om;

    public WalletService(StringRedisTemplate redis, ObjectMapper om) {
        this.redis = redis;
        this.om = om;
    }

    public static String txKey(String userId) { return UserRepository.walletKey(userId) + ":tx"; }

    public void recordTx(String userId, String type, long signedAmountCents, long newBalanceCents) {
        try {
            String json = om.writeValueAsString(Map.of(
                    "type", type,
                    "amount", signedAmountCents,
                    "balance", newBalanceCents,
                    "at", System.currentTimeMillis()));
            redis.opsForList().leftPush(txKey(userId), json);
            redis.opsForList().trim(txKey(userId), 0, 99);
        } catch (Exception ignored) {
            // best-effort
        }
    }

    public List<Map<String, Object>> transactions(String userId) {
        List<String> raw = redis.opsForList().range(txKey(userId), 0, 99);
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

    /** Simulated payout to an external bank account. */
    public long withdraw(AuthUser auth, long amountCents) {
        if (amountCents < 100) {
            throw new AuctionExceptions.ValidationException("Minimum withdrawal is $1.00");
        }
        long newBalance = redis.opsForHash().increment(
                UserRepository.walletKey(auth.id()), "balanceCents", -amountCents);
        if (newBalance < 0) {
            redis.opsForHash().increment(UserRepository.walletKey(auth.id()), "balanceCents", amountCents);
            throw new AuctionExceptions.PaymentRejectedException("Insufficient wallet balance");
        }
        recordTx(auth.id(), "withdraw", -amountCents, newBalance);
        return newBalance;
    }
}
