package com.example.auction.dto;

import jakarta.validation.constraints.Positive;

public record WithdrawRequest(@Positive long amountCents) {
}
