package com.pitchside.backend.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Min;

public record CreateBallEventRequest(
        @Min(value = 0, message = "runs must be >= 0")
        int runs,
        @JsonProperty("isWicket")
        boolean isWicket,
        String extraType,
        String commentary
) {
}
