package com.tomato.live.tracking.application;

import com.tomato.live.tracking.api.EtaEstimate;
import com.tomato.live.tracking.api.RiderLocationSnapshot;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

@Component
public class EtaCalculator {

    private static final double EARTH_RADIUS_METERS = 6_371_000.0;

    private final double averageSpeedMetersPerSecond;

    public EtaCalculator(@Value("${app.tracking.average-speed-meters-per-second:5.0}") double averageSpeedMetersPerSecond) {
        if (!Double.isFinite(averageSpeedMetersPerSecond) || averageSpeedMetersPerSecond <= 0) {
            throw new IllegalArgumentException("Tracking average speed must be positive");
        }
        this.averageSpeedMetersPerSecond = averageSpeedMetersPerSecond;
    }

    public Optional<EtaEstimate> estimate(RiderLocationSnapshot riderLocation,
                                          BigDecimal deliveryLatitude,
                                          BigDecimal deliveryLongitude,
                                          Instant now) {
        if (riderLocation == null || deliveryLatitude == null || deliveryLongitude == null) {
            return Optional.empty();
        }
        double distanceMeters = haversineMeters(
                riderLocation.lat().doubleValue(), riderLocation.lng().doubleValue(),
                deliveryLatitude.doubleValue(), deliveryLongitude.doubleValue());
        long travelSeconds = Math.max(0, (long) Math.ceil(distanceMeters / averageSpeedMetersPerSecond));
        return Optional.of(new EtaEstimate(now.plusSeconds(travelSeconds), distanceMeters,
                averageSpeedMetersPerSecond, "straight-line Haversine distance / configured average speed"));
    }

    public double haversineMeters(double fromLatitude, double fromLongitude,
                                  double toLatitude, double toLongitude) {
        double latitudeDelta = Math.toRadians(toLatitude - fromLatitude);
        double longitudeDelta = Math.toRadians(toLongitude - fromLongitude);
        double a = Math.pow(Math.sin(latitudeDelta / 2), 2)
                + Math.cos(Math.toRadians(fromLatitude)) * Math.cos(Math.toRadians(toLatitude))
                * Math.pow(Math.sin(longitudeDelta / 2), 2);
        return 2 * EARTH_RADIUS_METERS * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    public double averageSpeedMetersPerSecond() {
        return averageSpeedMetersPerSecond;
    }
}