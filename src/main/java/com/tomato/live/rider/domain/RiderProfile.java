package com.tomato.live.rider.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "rider_profiles")
public class RiderProfile {

    public static final Duration ONLINE_WINDOW = Duration.ofSeconds(60);

    @Id
    @Column(name = "rider_id", nullable = false)
    private UUID riderId;

    @Column(nullable = false)
    private int capacity;

    @Column(name = "accepting_orders", nullable = false)
    private boolean acceptingOrders;

    @Column(name = "last_location_update")
    private Instant lastLocationUpdate;

    @Version
    @Column(nullable = false)
    private long version;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected RiderProfile() {
    }

    public RiderProfile(UUID riderId, int capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException("Rider capacity must be positive");
        }
        this.riderId = riderId;
        this.capacity = capacity;
        this.acceptingOrders = true;
    }

    public void recordLocationUpdate(Instant updatedAt) {
        if (updatedAt == null) {
            throw new IllegalArgumentException("Location update time is required");
        }
        this.lastLocationUpdate = updatedAt;
    }

    public void setAcceptingOrders(boolean acceptingOrders) {
        this.acceptingOrders = acceptingOrders;
    }

    public boolean isOnline(Instant now) {
        return lastLocationUpdate != null && lastLocationUpdate.isAfter(now.minus(ONLINE_WINDOW));
    }

    public boolean hasCapacity(int activeAssignments) {
        return activeAssignments >= 0 && activeAssignments < capacity;
    }

    public boolean isAvailableForDispatch(Instant now, int activeAssignments) {
        return acceptingOrders && isOnline(now) && hasCapacity(activeAssignments);
    }

    public UUID getRiderId() {
        return riderId;
    }

    public int getCapacity() {
        return capacity;
    }

    public boolean isAcceptingOrders() {
        return acceptingOrders;
    }

    public Instant getLastLocationUpdate() {
        return lastLocationUpdate;
    }
}