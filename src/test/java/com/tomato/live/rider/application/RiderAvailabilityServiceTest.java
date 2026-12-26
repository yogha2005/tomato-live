package com.tomato.live.rider.application;

import com.tomato.live.order.domain.OrderStatus;
import com.tomato.live.dispatch.domain.RiderOfferStatus;
import com.tomato.live.rider.domain.RiderProfile;
import com.tomato.live.rider.persistence.RiderProfileRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.GeoOperations;
import org.springframework.data.redis.core.RedisTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RiderAvailabilityServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-26T12:00:00Z");

    @Mock
    private RedisTemplate<String, String> redisTemplate;
    @Mock
    private GeoOperations<String, String> geoOperations;
    @Mock
    private RiderProfileRepository riderProfileRepository;

    private RiderAvailabilityService service;

    @BeforeEach
    void setUp() {
        service = new RiderAvailabilityService(redisTemplate, riderProfileRepository,
                Clock.fixed(NOW, ZoneOffset.UTC));
        when(redisTemplate.opsForGeo()).thenReturn(geoOperations);
    }

    @Test
    void nearbySearchUsesRedisGeoAndReturnsOnlyDatabaseEligibleRidersInNearestOrder() {
        UUID nearestId = UUID.randomUUID();
        UUID nextId = UUID.randomUUID();
        UUID offlineId = UUID.randomUUID();
        GeoResults<RedisGeoCommands.GeoLocation<String>> geoResults = new GeoResults<>(List.of(
                new GeoResult<>(new RedisGeoCommands.GeoLocation<>(nearestId.toString(), new Point(80.2707, 13.0827)),
                        new Distance(100, RedisGeoCommands.DistanceUnit.METERS)),
                new GeoResult<>(new RedisGeoCommands.GeoLocation<>(offlineId.toString(), new Point(80.2710, 13.0830)),
                        new Distance(150, RedisGeoCommands.DistanceUnit.METERS)),
                new GeoResult<>(new RedisGeoCommands.GeoLocation<>(nextId.toString(), new Point(80.2720, 13.0840)),
                        new Distance(250, RedisGeoCommands.DistanceUnit.METERS))),
                new Distance(166, RedisGeoCommands.DistanceUnit.METERS));
        when(geoOperations.search(eq(RiderLocationService.RIDER_GEO_KEY), any(), any(Distance.class), any()))
                .thenReturn(geoResults);
        RiderProfile nearest = profile(nearestId, 3, NOW.minusSeconds(2));
        RiderProfile next = profile(nextId, 2, NOW.minusSeconds(8));
        when(riderProfileRepository.findAvailableForDispatch(anyCollection(), any(Instant.class),
                any(Instant.class), anyCollection(), any(RiderOfferStatus.class)))
                .thenReturn(List.of(next, nearest));

        var result = service.findNearbyAvailableRiders(13.0827, 80.2707, 1_000, 2);

        assertEquals(List.of(nearestId, nextId), result.stream().map(rider -> rider.riderId()).toList());
        assertEquals(100, result.get(0).distanceMeters());
        ArgumentCaptor<RedisGeoCommands.GeoSearchCommandArgs> geoArgsCaptor =
                ArgumentCaptor.forClass(RedisGeoCommands.GeoSearchCommandArgs.class);
        verify(geoOperations).search(eq(RiderLocationService.RIDER_GEO_KEY), any(),
                eq(new Distance(1_000, RedisGeoCommands.DistanceUnit.METERS)), geoArgsCaptor.capture());
        assertTrue(geoArgsCaptor.getValue().getFlags().contains(RedisGeoCommands.GeoCommandArgs.GeoCommandFlag.withCord()));
        assertTrue(geoArgsCaptor.getValue().getFlags().contains(RedisGeoCommands.GeoCommandArgs.GeoCommandFlag.withDist()));
        ArgumentCaptor<Instant> freshnessCaptor = ArgumentCaptor.forClass(Instant.class);
        ArgumentCaptor<Instant> nowCaptor = ArgumentCaptor.forClass(Instant.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<java.util.Collection<OrderStatus>> statusesCaptor = ArgumentCaptor.forClass(java.util.Collection.class);
        verify(riderProfileRepository).findAvailableForDispatch(anyCollection(), freshnessCaptor.capture(),
                nowCaptor.capture(), statusesCaptor.capture(), eq(RiderOfferStatus.PENDING));
        assertEquals(NOW.minusSeconds(60), freshnessCaptor.getValue());
        assertEquals(NOW, nowCaptor.getValue());
        assertEquals(List.of(OrderStatus.ACCEPTED, OrderStatus.READY, OrderStatus.PICKED_UP),
                List.copyOf(statusesCaptor.getValue()));
    }

    @Test
    void capacityAndOfflineFilteringAreDelegatedToTheDatabaseCandidateQuery() {
        UUID riderId = UUID.randomUUID();
        GeoResults<RedisGeoCommands.GeoLocation<String>> geoResults = new GeoResults<>(List.of(
                new GeoResult<>(new RedisGeoCommands.GeoLocation<>(riderId.toString(), new Point(80.27, 13.08)),
                        new Distance(20, RedisGeoCommands.DistanceUnit.METERS))),
                new Distance(20, RedisGeoCommands.DistanceUnit.METERS));
        when(geoOperations.search(eq(RiderLocationService.RIDER_GEO_KEY), any(), any(Distance.class), any()))
                .thenReturn(geoResults);
        when(riderProfileRepository.findAvailableForDispatch(anyCollection(), any(Instant.class),
                any(Instant.class), anyCollection(), any(RiderOfferStatus.class)))
                .thenReturn(List.of()); // The persisted heartbeat/capacity query excludes this rider.

        assertEquals(List.of(), service.findNearbyAvailableRiders(13, 80, 500, 10));
    }

    private RiderProfile profile(UUID id, int capacity, Instant lastUpdate) {
        RiderProfile profile = new RiderProfile(id, capacity);
        profile.recordLocationUpdate(lastUpdate);
        return profile;
    }
}