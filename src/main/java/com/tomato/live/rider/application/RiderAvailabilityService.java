package com.tomato.live.rider.application;

import com.tomato.live.order.domain.OrderStatus;
import com.tomato.live.dispatch.domain.RiderOfferStatus;
import com.tomato.live.rider.api.NearbyRiderResponse;
import com.tomato.live.rider.domain.RiderProfile;
import com.tomato.live.rider.persistence.RiderProfileRepository;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class RiderAvailabilityService {

    private static final int SQL_ID_BATCH_SIZE = 500;
    private static final List<OrderStatus> ACTIVE_ASSIGNMENT_STATUSES = List.of(
            OrderStatus.ACCEPTED, OrderStatus.READY, OrderStatus.PICKED_UP);

    private final RedisTemplate<String, String> redisTemplate;
    private final RiderProfileRepository riderProfileRepository;
    private final Clock clock;

    public RiderAvailabilityService(
            RedisTemplate<String, String> redisTemplate,
            RiderProfileRepository riderProfileRepository,
            Clock clock) {
        this.redisTemplate = redisTemplate;
        this.riderProfileRepository = riderProfileRepository;
        this.clock = clock;
    }

    /**
     * Finds the nearest Redis GEO members in the requested radius, then filters those candidates using
     * PostgreSQL's authoritative heartbeat, opt-in, and assigned-order capacity data.
     */
    @Transactional(readOnly = true)
    public List<NearbyRiderResponse> findNearbyAvailableRiders(
            double latitude, double longitude, double radiusMeters, int limit) {
        validateSearch(latitude, longitude, radiusMeters, limit);
        if (limit > 100) {
            throw new IllegalArgumentException("Result limit must be between 1 and 100");
        }
        return search(latitude, longitude, radiusMeters, limit);
    }

    public List<NearbyRiderResponse> findAllNearbyAvailableRiders(
            double latitude, double longitude, double radiusMeters) {
        validateSearch(latitude, longitude, radiusMeters, 1);
        return search(latitude, longitude, radiusMeters, Integer.MAX_VALUE);
    }

    private List<NearbyRiderResponse> search(double latitude, double longitude,
                                             double radiusMeters, int limit) {
        GeoResults<RedisGeoCommands.GeoLocation<String>> geoResults = redisTemplate.opsForGeo().search(
                RiderLocationService.RIDER_GEO_KEY,
                GeoReference.fromCoordinate(longitude, latitude),
                new Distance(radiusMeters, RedisGeoCommands.DistanceUnit.METERS),
                RedisGeoCommands.GeoSearchCommandArgs.newGeoSearchArgs()
                    .includeCoordinates()
                    .includeDistance()
                    .sortAscending());
        if (geoResults == null || geoResults.getContent().isEmpty()) {
            return List.of();
        }

        List<GeoCandidate> orderedCandidates = new ArrayList<>();
        for (GeoResult<RedisGeoCommands.GeoLocation<String>> result : geoResults) {
            RedisGeoCommands.GeoLocation<String> location = result.getContent();
            try {
                UUID riderId = UUID.fromString(location.getName());
                Point point = location.getPoint();
                if (point != null && result.getDistance() != null) {
                    orderedCandidates.add(new GeoCandidate(riderId, point.getY(), point.getX(),
                            result.getDistance().getValue()));
                }
            } catch (IllegalArgumentException ignored) {
                // Ignore malformed members rather than turning one corrupt cache entry into a dispatch failure.
            }
        }
        if (orderedCandidates.isEmpty()) {
            return List.of();
        }

        Instant now = clock.instant();
        Instant freshSince = now.minus(RiderProfile.ONLINE_WINDOW);
        Map<UUID, RiderProfile> availableProfiles = new HashMap<>();
        for (int start = 0; start < orderedCandidates.size(); start += SQL_ID_BATCH_SIZE) {
            List<UUID> ids = orderedCandidates.subList(start,
                    Math.min(start + SQL_ID_BATCH_SIZE, orderedCandidates.size()))
                    .stream().map(GeoCandidate::riderId).distinct().toList();
            if (!ids.isEmpty()) {
                riderProfileRepository.findAvailableForDispatch(ids, freshSince, now,
                                ACTIVE_ASSIGNMENT_STATUSES, RiderOfferStatus.PENDING)
                        .forEach(profile -> availableProfiles.put(profile.getRiderId(), profile));
            }
        }

        List<NearbyRiderResponse> nearby = new ArrayList<>();
        Set<UUID> included = new HashSet<>();
        for (GeoCandidate candidate : orderedCandidates) {
            RiderProfile profile = availableProfiles.get(candidate.riderId());
            if (profile == null || !included.add(candidate.riderId())) {
                continue;
            }
            nearby.add(new NearbyRiderResponse(profile.getRiderId(), candidate.latitude(), candidate.longitude(),
                    candidate.distanceMeters(), profile.getLastLocationUpdate(), profile.getCapacity()));
            if (nearby.size() == limit) {
                break;
            }
        }
        return List.copyOf(nearby);
    }

    private void validateSearch(double latitude, double longitude, double radiusMeters, int limit) {
        if (!Double.isFinite(latitude) || latitude < -90 || latitude > 90
                || !Double.isFinite(longitude) || longitude < -180 || longitude > 180) {
            throw new IllegalArgumentException("Search coordinates are outside the valid latitude/longitude range");
        }
        if (!Double.isFinite(radiusMeters) || radiusMeters <= 0) {
            throw new IllegalArgumentException("Search radius must be a positive number of meters");
        }
        if (limit < 1) {
            throw new IllegalArgumentException("Result limit must be positive");
        }
    }

    private record GeoCandidate(UUID riderId, double latitude, double longitude, double distanceMeters) {
    }
}