package com.tomato.live.rider.application;

import com.tomato.live.identity.domain.AppUser;
import com.tomato.live.identity.domain.UserRole;
import com.tomato.live.identity.persistence.UserRepository;
import com.tomato.live.rider.api.RiderLocationRequest;
import com.tomato.live.rider.domain.RiderProfile;
import com.tomato.live.rider.persistence.RiderProfileRepository;
import com.tomato.live.tracking.application.TrackingEventPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.core.GeoOperations;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RiderLocationServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-26T12:00:00Z");

    @Mock
    private UserRepository userRepository;
    @Mock
    private RiderProfileRepository riderProfileRepository;
    @Mock
    private RedisTemplate<String, String> redisTemplate;
    @Mock
    private GeoOperations<String, String> geoOperations;
        @Mock
        private ValueOperations<String, String> valueOperations;
        @Mock
        private TrackingEventPublisher trackingEventPublisher;

    private RiderLocationService service;
    private UUID riderId;
    private RiderProfile profile;

    @BeforeEach
    void setUp() {
        service = new RiderLocationService(userRepository, riderProfileRepository, redisTemplate,
                Clock.fixed(NOW, ZoneOffset.UTC), trackingEventPublisher);
        riderId = UUID.randomUUID();
        profile = new RiderProfile(riderId, 2);
        lenient().when(redisTemplate.opsForGeo()).thenReturn(geoOperations);
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        lenient().when(userRepository.findById(riderId)).thenReturn(Optional.of(
                new AppUser("rider@example.com", "encoded", UserRole.RIDER)));
        lenient().when(riderProfileRepository.findByRiderIdForUpdate(riderId)).thenReturn(Optional.of(profile));
        lenient().when(riderProfileRepository.saveAndFlush(any(RiderProfile.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void riderUpdateWritesCoordinatesAndHeartbeatToPersistenceAndRedisGeo() {
        var response = service.updateLocation(riderId, riderId, UserRole.RIDER,
                new RiderLocationRequest(new BigDecimal("13.0827"), new BigDecimal("80.2707")));

        assertEquals(NOW, response.lastLocationUpdate());
        assertTrue(response.online());
        assertEquals(NOW, profile.getLastLocationUpdate());
        ArgumentCaptor<Point> pointCaptor = ArgumentCaptor.forClass(Point.class);
        verify(geoOperations).add(eq(RiderLocationService.RIDER_GEO_KEY), pointCaptor.capture(), eq(riderId.toString()));
        assertEquals(80.2707, pointCaptor.getValue().getX(), 0.000001);
        assertEquals(13.0827, pointCaptor.getValue().getY(), 0.000001);
        verify(redisTemplate).opsForValue();
        verify(valueOperations).set("tomato:riders:last-location:" + riderId, "13.0827,80.2707");
        verify(trackingEventPublisher).riderLocationChanged(riderId);
    }

    @Test
    void repeatedPingsReplaceTheExistingGeoMember() {
        service.updateLocation(riderId, riderId, UserRole.RIDER,
                new RiderLocationRequest(new BigDecimal("13.0827"), new BigDecimal("80.2707")));
        service.updateLocation(riderId, riderId, UserRole.RIDER,
                new RiderLocationRequest(new BigDecimal("13.1000"), new BigDecimal("80.3000")));

        verify(geoOperations, times(2)).add(eq(RiderLocationService.RIDER_GEO_KEY), any(Point.class),
                eq(riderId.toString()));
    }

    @Test
    void riderCannotUpdateAnotherRidersLocation() {
        assertThrows(ResponseStatusException.class, () -> service.updateLocation(
                UUID.randomUUID(), riderId, UserRole.RIDER,
                new RiderLocationRequest(BigDecimal.ZERO, BigDecimal.ZERO)));
    }

    @Test
    void adminMayUpdateRiderLocation() {
        var response = service.updateLocation(riderId, UUID.randomUUID(), UserRole.ADMIN,
                new RiderLocationRequest(BigDecimal.ZERO, BigDecimal.ZERO));

        assertEquals(riderId, response.riderId());
        verify(geoOperations).add(eq(RiderLocationService.RIDER_GEO_KEY), any(Point.class), eq(riderId.toString()));
    }
}