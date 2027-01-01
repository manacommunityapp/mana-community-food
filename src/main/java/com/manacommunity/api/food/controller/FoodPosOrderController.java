package com.manacommunity.api.food.controller;

import com.manacommunity.api.food.model.FoodOrder;
import com.manacommunity.api.food.model.FoodRestaurant;
import com.manacommunity.api.food.security.FoodAccess;
import com.manacommunity.api.food.service.FoodPosOrderService;
import com.manacommunity.api.food.service.FoodPosOrderService.CreatePosLine;
import com.manacommunity.api.food.service.FoodPosOrderService.CreatePosOrderCommand;
import com.manacommunity.common.security.TenantAccessGuard;
import com.manacommunity.common.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/food/orders")
@RequiredArgsConstructor
public class FoodPosOrderController {

    private final FoodPosOrderService posOrderService;
    private final FoodAccess foodAccess;

    public record OrderLinePayload(Long itemId, Integer quantity) {}

    public record CreateOrderPayload(
            Long restaurantId,
            Long providerId,
            String orderType,
            String tableNumber,
            String paymentMethod,
            Boolean paidNow,
            BigDecimal discountPercent,
            BigDecimal gstPercent,
            String notes,
            String deliveryInstructions,
            List<OrderLinePayload> items
    ) {}

    public record SettleOrderPayload(String paymentMethod) {}

    @PostMapping
    public ResponseEntity<FoodOrder> createOrder(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody CreateOrderPayload body) {
        Long restaurantId = body.restaurantId() != null ? body.restaurantId() : body.providerId();
        FoodRestaurant restaurant = foodAccess.visibleRestaurant(principal, restaurantId);
        List<CreatePosLine> lines = body.items() == null
                ? List.of()
                : body.items().stream().map(i -> new CreatePosLine(i.itemId(), i.quantity())).toList();
        String note = body.notes() != null ? body.notes() : body.deliveryInstructions();
        FoodOrder created = posOrderService.createOrder(
                TenantAccessGuard.userId(principal),
                restaurant,
                new CreatePosOrderCommand(
                        restaurant.getId(),
                        body.orderType(),
                        body.tableNumber(),
                        body.paymentMethod(),
                        Boolean.TRUE.equals(body.paidNow()),
                        body.discountPercent(),
                        body.gstPercent(),
                        note,
                        lines));
        return ResponseEntity.status(HttpStatus.CREATED).body(foodAccess.forViewer(principal, created));
    }

    @GetMapping("/provider")
    public ResponseEntity<Page<FoodOrder>> getProviderOrders(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long providerId,
            @RequestParam(required = false) Long restaurantId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        Long targetId = restaurantId != null ? restaurantId : providerId;
        foodAccess.managedRestaurant(principal, targetId);
        PageRequest pageable = PageRequest.of(page, Math.min(Math.max(size, 1), 100));
        return ResponseEntity.ok(posOrderService.getRestaurantOrders(targetId, status, pageable)
                .map(order -> foodAccess.forViewer(principal, order)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<FoodOrder> getOrder(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {
        foodAccess.assertOrderParticipant(principal, id);
        return ResponseEntity.ok(foodAccess.forViewer(principal, posOrderService.getOrder(id)));
    }

    @PatchMapping("/{id}/status")
    public ResponseEntity<FoodOrder> updateStatus(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestParam String status) {
        foodAccess.assertKitchenOf(principal, id);
        return ResponseEntity.ok(foodAccess.forViewer(principal, posOrderService.updateStatus(id, status)));
    }

    @PostMapping("/{id}/settle")
    public ResponseEntity<FoodOrder> settleOrder(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestBody(required = false) SettleOrderPayload body) {
        foodAccess.assertKitchenOf(principal, id);
        String method = body != null && body.paymentMethod() != null ? body.paymentMethod() : "CASH";
        return ResponseEntity.ok(foodAccess.forViewer(principal, posOrderService.settleOrder(id, method)));
    }
}
