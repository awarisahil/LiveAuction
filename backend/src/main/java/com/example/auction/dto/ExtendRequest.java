package com.example.auction.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record ExtendRequest(@Min(1) @Max(10080) int minutes) {
}
