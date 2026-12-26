package com.tomato.live.evaluation.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record EvalActorsRequest(
        @Min(0) @Max(200) int riders,
        @Min(0) @Max(50) int restaurants,
        @Min(0) @Max(100) int customers,
        @NotNull @Valid EvalLocation near,
        @JsonProperty("rider_capacity") @Min(1) @Max(100) int riderCapacity) {
}