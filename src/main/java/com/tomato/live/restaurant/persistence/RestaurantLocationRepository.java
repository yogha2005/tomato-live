package com.tomato.live.restaurant.persistence;

import com.tomato.live.restaurant.domain.RestaurantLocation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface RestaurantLocationRepository extends JpaRepository<RestaurantLocation, UUID> {}
