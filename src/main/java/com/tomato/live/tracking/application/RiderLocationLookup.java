package com.tomato.live.tracking.application;

import com.tomato.live.tracking.api.RiderLocationSnapshot;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
public class RiderLocationLookup {

    private final RedisTemplate<String, String> redisTemplate;

    public RiderLocationLookup(RedisTemplate<String, String> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public Optional<RiderLocationSnapshot> findLatest(UUID riderId, Instant updatedAt) {
        if (riderId == null || updatedAt == null) {
            return Optional.empty();
        }
        String value;
        try {
            value = redisTemplate.opsForValue().get("tomato:riders:last-location:" + riderId);
        } catch (DataAccessException exception) {
            return Optional.empty();
        }
        if (value == null) {
            return Optional.empty();
        }
        String[] coordinates = value.split(",", -1);
        if (coordinates.length != 2) {
            return Optional.empty();
        }
        try {
            return Optional.of(new RiderLocationSnapshot(riderId,
                    new BigDecimal(coordinates[0]), new BigDecimal(coordinates[1]), updatedAt));
        } catch (NumberFormatException exception) {
            return Optional.empty();
        }
    }
}