package com.tomato.live.tracking.api;

import com.tomato.live.identity.application.AuthenticatedUser;
import com.tomato.live.tracking.application.TrackingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.UUID;

@RestController
@RequestMapping("/api/orders")
@Tag(name = "Order Tracking")
public class OrderTrackingController {

    private final TrackingService trackingService;

    public OrderTrackingController(TrackingService trackingService) {
        this.trackingService = trackingService;
    }

    @GetMapping(value = "/{id}/track", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Subscribe to live order tracking",
            description = "Sends an initial snapshot followed by status, rider assignment, and rider location events. The stream closes after delivery or cancellation. ETA is straight-line distance divided by configured average speed; it does not model traffic.")
    public SseEmitter track(@PathVariable UUID id, @AuthenticationPrincipal AuthenticatedUser user) {
        return trackingService.subscribe(id, user.id(), user.role());
    }
}