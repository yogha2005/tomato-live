package com.tomato.live.order.api;

import com.tomato.live.identity.application.AuthenticatedUser;
import com.tomato.live.order.application.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@Validated
@RequestMapping("/api/orders")
@Tag(name = "Orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Create an order", description = "Requires an Idempotency-Key header. Menu prices are taken from the persisted restaurant menu. Optional deliveryLat/deliveryLng enable rider dispatch when the restaurant marks the order READY.")
    public OrderResponse createOrder(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 128) String idempotencyKey,
            @Valid @RequestBody CreateOrderRequest request) {
        return orderService.createOrder(user.id(), idempotencyKey, request);
    }

    @PostMapping("/{id}/status")
    @Operation(summary = "Transition an order status")
    public OrderResponse updateStatus(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody UpdateOrderStatusRequest request) {
        return orderService.updateStatus(id, user.id(), user.role(), request.status());
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get an order visible to the authenticated user")
    public OrderResponse getOrder(@PathVariable UUID id, @AuthenticationPrincipal AuthenticatedUser user) {
        return orderService.getOrder(id, user.id(), user.role());
    }
}