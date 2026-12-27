package com.tomato.live.restaurant.persistence;

import com.tomato.live.restaurant.domain.MenuItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface MenuItemRepository extends JpaRepository<MenuItem, UUID> {

    List<MenuItem> findAllByRestaurantIdAndIdInAndAvailableTrue(UUID restaurantId, Collection<UUID> ids);

    List<MenuItem> findAllByRestaurantIdAndAvailableTrueOrderByNameAsc(UUID restaurantId);
}
