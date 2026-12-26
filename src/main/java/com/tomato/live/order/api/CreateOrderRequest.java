package com.tomato.live.order.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.math.BigDecimal;
import java.util.UUID;

public record CreateOrderRequest(
        @NotNull UUID restaurantId,
                @NotEmpty @Size(max = 50) List<@Valid CreateOrderItemRequest> items,
                @jakarta.validation.constraints.DecimalMin("-90.0")
                @jakarta.validation.constraints.DecimalMax("90.0") BigDecimal deliveryLat,
                @jakarta.validation.constraints.DecimalMin("-180.0")
                @jakarta.validation.constraints.DecimalMax("180.0") BigDecimal deliveryLng) {

        public CreateOrderRequest(UUID restaurantId, List<CreateOrderItemRequest> items) {
                this(restaurantId, items, null, null);
        }
}