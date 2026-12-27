package com.tomato.live.restaurant.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "restaurant_locations")
public class RestaurantLocation {
    @Id
    @Column(name = "restaurant_id")
    private UUID restaurantId;
    @Column(nullable = false, precision = 10, scale = 7)
    private BigDecimal latitude;
    @Column(nullable = false, precision = 10, scale = 7)
    private BigDecimal longitude;

    protected RestaurantLocation() {}

    public RestaurantLocation(UUID restaurantId, BigDecimal latitude, BigDecimal longitude) {
        this.restaurantId = restaurantId;
        update(latitude, longitude);
    }

    public void update(BigDecimal latitude, BigDecimal longitude) {
        this.latitude = latitude;
        this.longitude = longitude;
    }

    public BigDecimal getLatitude() { return latitude; }
    public BigDecimal getLongitude() { return longitude; }
}
