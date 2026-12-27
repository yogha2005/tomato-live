package com.tomato.live.restaurant.api;

import com.tomato.live.identity.application.AuthenticatedUser;
import com.tomato.live.identity.domain.UserRole;
import com.tomato.live.identity.persistence.UserRepository;
import com.tomato.live.restaurant.domain.RestaurantLocation;
import com.tomato.live.restaurant.persistence.RestaurantLocationRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.UUID;

@RestController
@RequestMapping("/api/restaurants/{id}/location")
public class RestaurantLocationController {
    private final RestaurantLocationRepository locations;
    private final UserRepository users;

    public RestaurantLocationController(RestaurantLocationRepository locations, UserRepository users) {
        this.locations = locations;
        this.users = users;
    }

    @PutMapping
    @Transactional
    public LocationRequest update(@PathVariable UUID id, @AuthenticationPrincipal AuthenticatedUser user,
                                  @Valid @RequestBody LocationRequest request) {
        if (user.role() != UserRole.ADMIN && (user.role() != UserRole.RESTAURANT || !user.id().equals(id))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the restaurant or an admin may set its location");
        }
        users.findById(id).filter(account -> account.getRole() == UserRole.RESTAURANT)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Restaurant was not found"));
        RestaurantLocation location = locations.findById(id)
                .orElseGet(() -> new RestaurantLocation(id, request.lat(), request.lng()));
        location.update(request.lat(), request.lng());
        locations.save(location);
        return request;
    }

    public record LocationRequest(
            @NotNull @DecimalMin("-90") @DecimalMax("90") BigDecimal lat,
            @NotNull @DecimalMin("-180") @DecimalMax("180") BigDecimal lng) {}
}
