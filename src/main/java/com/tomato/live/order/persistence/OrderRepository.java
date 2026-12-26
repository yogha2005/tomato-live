package com.tomato.live.order.persistence;

import com.tomato.live.order.domain.CustomerOrder;
import com.tomato.live.order.domain.OrderStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<CustomerOrder, UUID> {

	long countByAssignedRiderIdAndStatusIn(UUID riderId, Collection<OrderStatus> statuses);

    List<CustomerOrder> findByAssignedRiderIdAndStatusIn(UUID riderId, Collection<OrderStatus> statuses);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select customerOrder from CustomerOrder customerOrder where customerOrder.id = :id")
	Optional<CustomerOrder> findByIdForUpdate(@Param("id") UUID id);
}