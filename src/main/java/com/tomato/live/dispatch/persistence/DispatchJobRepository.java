package com.tomato.live.dispatch.persistence;

import com.tomato.live.dispatch.domain.DispatchJob;
import com.tomato.live.dispatch.domain.DispatchJobStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.time.Instant;

public interface DispatchJobRepository extends JpaRepository<DispatchJob, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select job from DispatchJob job where job.orderId = :orderId")
    Optional<DispatchJob> findByOrderIdForUpdate(@Param("orderId") UUID orderId);

    List<DispatchJob> findTop100ByStatusAndActiveOfferIdIsNullOrderByUpdatedAtAsc(
            DispatchJobStatus status);

    List<DispatchJob> findTop100ByStatusAndLastErrorAndUpdatedAtBeforeOrderByUpdatedAtAsc(
            DispatchJobStatus status, String lastError, Instant before);
}
