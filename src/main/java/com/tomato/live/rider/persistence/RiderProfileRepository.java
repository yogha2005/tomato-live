package com.tomato.live.rider.persistence;

import com.tomato.live.order.domain.OrderStatus;
import com.tomato.live.dispatch.domain.RiderOfferStatus;
import com.tomato.live.rider.domain.RiderProfile;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RiderProfileRepository extends JpaRepository<RiderProfile, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select profile from RiderProfile profile where profile.riderId = :riderId")
    Optional<RiderProfile> findByRiderIdForUpdate(@Param("riderId") UUID riderId);

    @Query("""
            select profile from RiderProfile profile
            where profile.riderId in :riderIds
              and profile.acceptingOrders = true
              and profile.lastLocationUpdate > :lastSeenAfter
              and (select count(orderEntity) from CustomerOrder orderEntity
                   where orderEntity.assignedRiderId = profile.riderId
                                                                                 and orderEntity.status in :activeStatuses)
                                                                        + (select count(offer) from RiderOffer offer
                                                                                 where offer.riderId = profile.riderId
                                                                                         and offer.status = :pendingStatus and offer.expiresAt > :now) < profile.capacity
            """)
    List<RiderProfile> findAvailableForDispatch(
            @Param("riderIds") Collection<UUID> riderIds,
            @Param("lastSeenAfter") Instant lastSeenAfter,
                                                @Param("now") Instant now,
                                                @Param("activeStatuses") Collection<OrderStatus> activeStatuses,
                                                @Param("pendingStatus") RiderOfferStatus pendingStatus);
}