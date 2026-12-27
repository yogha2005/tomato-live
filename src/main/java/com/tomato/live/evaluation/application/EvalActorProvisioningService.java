package com.tomato.live.evaluation.application;

import com.tomato.live.evaluation.api.EvalActorToken;
import com.tomato.live.evaluation.api.EvalActorsRequest;
import com.tomato.live.evaluation.api.EvalActorsResponse;
import com.tomato.live.identity.application.AuthenticatedUser;
import com.tomato.live.identity.application.JwtService;
import com.tomato.live.identity.domain.AppUser;
import com.tomato.live.identity.domain.UserRole;
import com.tomato.live.identity.persistence.UserRepository;
import com.tomato.live.rider.api.RiderLocationRequest;
import com.tomato.live.rider.application.RiderLocationService;
import com.tomato.live.rider.domain.RiderProfile;
import com.tomato.live.rider.persistence.RiderProfileRepository;
import com.tomato.live.restaurant.domain.MenuItem;
import com.tomato.live.restaurant.persistence.MenuItemRepository;
import com.tomato.live.restaurant.domain.RestaurantLocation;
import com.tomato.live.restaurant.persistence.RestaurantLocationRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Service
public class EvalActorProvisioningService {

    private final UserRepository userRepository;
    private final RiderProfileRepository riderProfileRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RiderLocationService riderLocationService;
    private final MenuItemRepository menuItemRepository;
    private final RestaurantLocationRepository restaurantLocations;

    public EvalActorProvisioningService(UserRepository userRepository,
                                        RiderProfileRepository riderProfileRepository,
                                        PasswordEncoder passwordEncoder,
                                        JwtService jwtService,
                                        RiderLocationService riderLocationService,
                                        MenuItemRepository menuItemRepository,
                                        RestaurantLocationRepository restaurantLocations) {
        this.userRepository = userRepository;
        this.riderProfileRepository = riderProfileRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.riderLocationService = riderLocationService;
        this.menuItemRepository = menuItemRepository;
        this.restaurantLocations = restaurantLocations;
    }

    @Transactional
    public EvalActorsResponse provision(EvalActorsRequest request) {
        List<EvalActorToken> riders = new ArrayList<>(request.riders());
        for (int index = 0; index < request.riders(); index++) {
            AppUser rider = createUser(UserRole.RIDER);
            RiderProfile profile = riderProfileRepository.saveAndFlush(
                    new RiderProfile(rider.getId(), request.riderCapacity()));
            riderLocationService.updateLocation(rider.getId(), rider.getId(), UserRole.ADMIN,
                    new RiderLocationRequest(request.near().lat(), request.near().lng()));
            riders.add(EvalActorToken.rider(rider.getId(), issueToken(rider), profile.getCapacity()));
        }

        List<EvalActorToken> restaurants = new ArrayList<>(request.restaurants());
        for (int index = 0; index < request.restaurants(); index++) {
            AppUser restaurant = createUser(UserRole.RESTAURANT);
            menuItemRepository.save(new MenuItem(restaurant.getId(), "Tomato pizza", new BigDecimal("199.00")));
            restaurantLocations.save(new RestaurantLocation(restaurant.getId(),
                    request.near().lat(), request.near().lng()));
            restaurants.add(EvalActorToken.account(restaurant.getId(), issueToken(restaurant)));
        }
        List<EvalActorToken> customers = createActors(request.customers(), UserRole.CUSTOMER);
        return new EvalActorsResponse(List.copyOf(riders), List.copyOf(restaurants), customers);
    }

    private List<EvalActorToken> createActors(int count, UserRole role) {
        List<EvalActorToken> actors = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            AppUser user = createUser(role);
            actors.add(EvalActorToken.account(user.getId(), issueToken(user)));
        }
        return List.copyOf(actors);
    }

    private AppUser createUser(UserRole role) {
        String email = "eval-" + role.name().toLowerCase(java.util.Locale.ROOT) + "-"
                + UUID.randomUUID() + "@example.invalid";
        String unreturnedRandomPassword = UUID.randomUUID() + UUID.randomUUID().toString();
        return userRepository.saveAndFlush(new AppUser(email,
                passwordEncoder.encode(unreturnedRandomPassword), role));
    }

    private String issueToken(AppUser user) {
        return jwtService.issueToken(new AuthenticatedUser(user));
    }
}
