package com.example.auction.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RatingRequest(
        @NotBlank String sellerId,
        @Min(1) @Max(5) int stars,
        @Size(max = 300) String comment
) {
}
