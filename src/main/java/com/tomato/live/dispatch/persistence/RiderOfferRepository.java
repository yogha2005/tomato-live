package com.tomato.live.dispatch.persistence;

import com.tomato.live.dispatch.domain.RiderOffer;
import com.tomato.live.dispatch.domain.RiderOfferStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RiderOfferRepository extends JpaRepository<RiderOffer, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select offer from RiderOffer offer where offer.id = :offerId")
    Optional<RiderOffer> findByIdForUpdate(@Param("offerId") UUID offerId);

    Optional<RiderOffer> findFirstByOrderIdAndStatus(UUID orderId, RiderOfferStatus status);

    List<RiderOffer> findByRiderIdAndStatusAndExpiresAtAfterOrderByCreatedAtAsc(
            UUID riderId, RiderOfferStatus status, Instant now);

    List<RiderOffer> findTop100ByStatusAndExpiresAtLessThanEqualOrderByExpiresAtAsc(
            RiderOfferStatus status, Instant now);

    List<RiderOffer> findByOrderIdAndStatus(UUID orderId, RiderOfferStatus status);

    List<RiderOffer> findByOrderIdOrderByAttemptNumberAsc(UUID orderId);

    boolean existsByOrderIdAndRiderId(UUID orderId, UUID riderId);

    long countByOrderId(UUID orderId);

    long countByRiderIdAndStatusAndExpiresAtAfter(UUID riderId, RiderOfferStatus status, Instant now);

    @Query("""
            select count(offer) from RiderOffer offer
            where offer.riderId = :riderId and offer.status = :status
              and offer.expiresAt > :now and offer.id <> :excludedOfferId
            """)
    long countOtherLiveReservations(@Param("riderId") UUID riderId,
                                    @Param("status") RiderOfferStatus status,
                                    @Param("now") Instant now,
                                    @Param("excludedOfferId") UUID excludedOfferId);

    @Query("select offer.riderId from RiderOffer offer where offer.orderId = :orderId")
    List<UUID> findRiderIdsByOrderId(@Param("orderId") UUID orderId);
}