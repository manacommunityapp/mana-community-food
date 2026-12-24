package com.manacommunity.api.food.security;

import com.manacommunity.api.food.model.FoodOrder;
import com.manacommunity.api.food.model.FoodRestaurant;
import com.manacommunity.api.food.model.MenuItem;
import com.manacommunity.api.food.repository.FoodOrderRepository;
import com.manacommunity.api.food.repository.FoodRestaurantRepository;
import com.manacommunity.api.food.repository.MenuItemRepository;
import com.manacommunity.common.exception.ResourceNotFoundException;
import com.manacommunity.common.exception.UnauthorizedActionException;
import com.manacommunity.common.security.TenantAccessGuard;
import com.manacommunity.common.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

/** Who may see or run a restaurant, its menu and its orders. */
@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FoodAccess {

    private final FoodRestaurantRepository restaurantRepository;
    private final MenuItemRepository menuItemRepository;
    private final FoodOrderRepository orderRepository;

    /** A restaurant the caller may look at: approved ones in their community, or one they run. */
    public FoodRestaurant visibleRestaurant(UserPrincipal principal, Long restaurantId) {
        FoodRestaurant restaurant = findRestaurant(restaurantId);
        if (!runs(principal, restaurant)) {
            TenantAccessGuard.assertSameCommunity(principal, restaurant.getCommunityId());
            if (!isOpenToResidents(restaurant)) {
                throw restaurantNotFound(restaurantId);
            }
        }
        return restaurant;
    }

    /** A restaurant the caller owns, or that belongs to the community they manage. */
    public FoodRestaurant managedRestaurant(UserPrincipal principal, Long restaurantId) {
        FoodRestaurant restaurant = findRestaurant(restaurantId);
        if (!runs(principal, restaurant)) {
            throw new UnauthorizedActionException("Access denied: only the restaurant owner or a community admin can do this");
        }
        return restaurant;
    }

    /** A menu item that can be ordered now, so its name and price come from the menu and not the request. */
    public MenuItem orderableMenuItem(UserPrincipal principal, Long restaurantId, Long menuItemId) {
        FoodRestaurant restaurant = visibleRestaurant(principal, restaurantId);
        MenuItem item = menuItemRepository.findById(menuItemId)
                .filter(i -> i.getRestaurant() != null && restaurantId.equals(i.getRestaurant().getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Menu item not found with id: " + menuItemId));
        if (!isOpenToResidents(restaurant) || Boolean.FALSE.equals(item.getIsAvailable())) {
            throw new IllegalStateException("This item is not available to order");
        }
        return item;
    }

    /** An order the caller's kitchen has to prepare or deliver. */
    public void assertKitchenOf(UserPrincipal principal, Long orderId) {
        managedRestaurant(principal, findOrder(orderId).getRestaurantId());
    }

    /** The buyer, or the kitchen that prepares the order. */
    public void assertOrderParticipant(UserPrincipal principal, Long orderId) {
        FoodOrder order = findOrder(orderId);
        if (!TenantAccessGuard.userId(principal).equals(order.getUserId())) {
            managedRestaurant(principal, order.getRestaurantId());
        }
    }

    /** The delivery OTP proves the buyer received the food, so only the buyer may see it. */
    public FoodOrder forViewer(UserPrincipal principal, FoodOrder order) {
        if (TenantAccessGuard.userId(principal).equals(order.getUserId())) {
            return order;
        }
        FoodOrder copy = new FoodOrder();
        BeanUtils.copyProperties(order, copy);
        copy.setDeliveryOtp(null);
        return copy;
    }

    private boolean runs(UserPrincipal principal, FoodRestaurant restaurant) {
        return Objects.equals(TenantAccessGuard.userId(principal), restaurant.getOwnerId())
                || TenantAccessGuard.isManagerOf(principal, restaurant.getCommunityId());
    }

    private boolean isOpenToResidents(FoodRestaurant restaurant) {
        return !Boolean.FALSE.equals(restaurant.getActive()) && "APPROVED".equals(restaurant.getStatus());
    }

    private FoodRestaurant findRestaurant(Long id) {
        if (id == null) {
            throw new IllegalArgumentException("restaurantId is required");
        }
        return restaurantRepository.findById(id).orElseThrow(() -> restaurantNotFound(id));
    }

    private FoodOrder findOrder(Long id) {
        return orderRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("FoodOrder not found: " + id));
    }

    private ResourceNotFoundException restaurantNotFound(Long id) {
        return new ResourceNotFoundException("Restaurant not found with id: " + id);
    }
}
