package com.tomato.live.rider.application;

import com.tomato.live.identity.domain.UserRole;
import com.tomato.live.identity.persistence.UserRepository;
import com.tomato.live.rider.api.RiderLocationRequest;
import com.tomato.live.rider.api.RiderLocationResponse;
import com.tomato.live.rider.domain.RiderProfile;
import com.tomato.live.rider.persistence.RiderProfileRepository;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import com.tomato.live.tracking.application.TrackingEventPublisher;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
public class RiderLocationService {

    public static final String RIDER_GEO_KEY = "tomato:riders:geo";

    private final UserRepository userRepository;
    private final RiderProfileRepository riderProfileRepository;
    private final RedisTemplate<String, String> redisTemplate;
    private final Clock clock;
        private final TrackingEventPublisher trackingEventPublisher;

    public RiderLocationService(
            UserRepository userRepository,
            RiderProfileRepository riderProfileRepository,
            RedisTemplate<String, String> redisTemplate,
            Clock clock,
            TrackingEventPublisher trackingEventPublisher) {
        this.userRepository = userRepository;
        this.riderProfileRepository = riderProfileRepository;
        this.redisTemplate = redisTemplate;
        this.clock = clock;
        this.trackingEventPublisher = trackingEventPublisher;
    }

    @Transactional
    public RiderLocationResponse updateLocation(UUID riderId, UUID requesterId,
                                                UserRole requesterRole, RiderLocationRequest request) {
        if (requesterRole == UserRole.RIDER && !riderId.equals(requesterId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Riders may update only their own location");
        }
        if (requesterRole != UserRole.RIDER && requesterRole != UserRole.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Only riders and admins may update rider locations");
        }

        userRepository.findById(riderId)
                .filter(user -> user.getRole() == UserRole.RIDER)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Rider was not found"));
        RiderProfile profile = riderProfileRepository.findByRiderIdForUpdate(riderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Rider profile was not found"));

        Instant updatedAt = clock.instant();
        profile.recordLocationUpdate(updatedAt);
        riderProfileRepository.saveAndFlush(profile);

        // Redis GEO stores longitude as X and latitude as Y and replaces the same rider member on every ping.
        redisTemplate.opsForGeo().add(RIDER_GEO_KEY,
                new Point(request.lng().doubleValue(), request.lat().doubleValue()), riderId.toString());
        redisTemplate.opsForValue().set("tomato:riders:last-location:" + riderId,
                request.lat().toPlainString() + "," + request.lng().toPlainString());
        trackingEventPublisher.riderLocationChanged(riderId);

        return new RiderLocationResponse(riderId, request.lat(), request.lng(), updatedAt,
                profile.isOnline(clock.instant()));
    }
}