package com.tomato.live.restaurant.api;

import com.tomato.live.identity.application.AuthenticatedUser;
import com.tomato.live.identity.domain.UserRole;
import com.tomato.live.identity.persistence.UserRepository;
import com.tomato.live.restaurant.domain.MenuItem;
import com.tomato.live.restaurant.persistence.MenuItemRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/restaurants/{id}/menu")
public class RestaurantMenuController {
    private final MenuItemRepository menus;
    private final UserRepository users;

    public RestaurantMenuController(MenuItemRepository menus, UserRepository users) {
        this.menus = menus;
        this.users = users;
    }

    @GetMapping
    public List<MenuItemView> list(@PathVariable UUID id) {
        return menus.findAllByRestaurantIdAndAvailableTrueOrderByNameAsc(id)
                .stream().map(MenuItemView::from).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public MenuItemView create(@PathVariable UUID id, @AuthenticationPrincipal AuthenticatedUser user,
                               @Valid @RequestBody CreateMenuItem request) {
        if (user.role() != UserRole.ADMIN && (user.role() != UserRole.RESTAURANT || !user.id().equals(id))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the restaurant or an admin may edit its menu");
        }
        users.findById(id).filter(account -> account.getRole() == UserRole.RESTAURANT)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Restaurant was not found"));
        return MenuItemView.from(menus.save(new MenuItem(id, request.name(), request.price())));
    }

    public record CreateMenuItem(@NotBlank @Size(max = 160) String name,
                                 @NotNull @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal price) {}

    public record MenuItemView(UUID id, String name, BigDecimal price) {
        static MenuItemView from(MenuItem item) {
            return new MenuItemView(item.getId(), item.getName(), item.getPrice());
        }
    }
}
