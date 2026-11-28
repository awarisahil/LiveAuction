package com.example.auction.dto;

import jakarta.validation.constraints.Positive;

public record PlaceBidRequest(
        @Positive long amountCents,
        /** Optional proxy ceiling: the system auto-bids on your behalf up to this amount. */
        Long maxAmountCents
) {
}
