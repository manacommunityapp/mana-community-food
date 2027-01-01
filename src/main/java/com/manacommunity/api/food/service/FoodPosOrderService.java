package com.manacommunity.api.food.service;

import com.manacommunity.api.food.model.FoodOrder;
import com.manacommunity.api.food.model.FoodOrderItem;
import com.manacommunity.api.food.model.FoodRestaurant;
import com.manacommunity.api.food.model.MenuItem;
import com.manacommunity.api.food.repository.FoodOrderRepository;
import com.manacommunity.api.food.repository.MenuItemRepository;
import com.manacommunity.common.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
public class FoodPosOrderService {

    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final Set<String> VALID_STATUSES = Set.of(
            "PLACED", "CONFIRMED", "PREPARING", "READY", "OUT_FOR_DELIVERY", "DELIVERED", "CANCELLED");
    private static final Set<String> POS_PAID_METHODS = Set.of("CASH", "UPI", "CARD", "FLAT_TAB", "SPLIT", "WALLET");

    private final FoodOrderRepository orderRepository;
    private final MenuItemRepository menuItemRepository;
    private final SecureRandom random = new SecureRandom();

    public record CreatePosLine(Long itemId, Integer quantity) {}

    public record CreatePosOrderCommand(
            Long restaurantId,
            String orderType,
            String tableNumber,
            String paymentMethod,
            boolean paidNow,
            BigDecimal discountPercent,
            BigDecimal gstPercent,
            String notes,
            List<CreatePosLine> items
    ) {}

    @Transactional
    public FoodOrder createOrder(Long userId, FoodRestaurant restaurant, CreatePosOrderCommand cmd) {
        if (cmd.items() == null || cmd.items().isEmpty()) {
            throw new IllegalArgumentException("At least one menu item is required.");
        }

        List<FoodOrderItem> lines = new ArrayList<>();
        BigDecimal subtotal = BigDecimal.ZERO;

        for (CreatePosLine reqLine : cmd.items()) {
            if (reqLine.itemId() == null) {
                throw new IllegalArgumentException("Menu item ID is required.");
            }
            int qty = reqLine.quantity() != null ? reqLine.quantity() : 1;
            if (qty < 1 || qty > 100) {
                throw new IllegalArgumentException("Quantity must be between 1 and 100.");
            }
            MenuItem menu = menuItemRepository.findById(reqLine.itemId())
                    .filter(m -> m.getRestaurant() != null && Objects.equals(restaurant.getId(), m.getRestaurant().getId()))
                    .orElseThrow(() -> new ResourceNotFoundException("Menu item not found: " + reqLine.itemId()));
            if (Boolean.FALSE.equals(menu.getIsAvailable())) {
                throw new IllegalStateException("Menu item is unavailable: " + menu.getName());
            }

            BigDecimal unitPrice = menu.getPrice().setScale(2, RoundingMode.HALF_UP);
            subtotal = subtotal.add(unitPrice.multiply(BigDecimal.valueOf(qty)));
            lines.add(FoodOrderItem.builder()
                    .menuItemId(menu.getId())
                    .itemName(menu.getName())
                    .quantity(qty)
                    .price(unitPrice)
                    .build());
        }

        BigDecimal discountPct = nonNegative(cmd.discountPercent());
        BigDecimal gstPct = nonNegative(cmd.gstPercent());
        BigDecimal discountAmt = subtotal.multiply(discountPct).divide(HUNDRED, 2, RoundingMode.HALF_UP);
        BigDecimal taxable = subtotal.subtract(discountAmt).max(BigDecimal.ZERO);
        BigDecimal taxAmt = taxable.multiply(gstPct).divide(HUNDRED, 2, RoundingMode.HALF_UP);
        BigDecimal grandTotal = taxable.add(taxAmt).setScale(2, RoundingMode.HALF_UP);

        String method = normalizeMethod(cmd.paymentMethod());
        boolean settledAtCreation = cmd.paidNow() && POS_PAID_METHODS.contains(method);

        FoodOrder order = FoodOrder.builder()
                .userId(userId)
                .restaurantId(restaurant.getId())
                .communityId(restaurant.getCommunityId())
                .providerType("RESTAURANT")
                .orderType(normalizeOrderType(cmd.orderType()))
                .tableNumber(blankToNull(cmd.tableNumber()))
                .deliveryInstructions(blankToNull(cmd.notes()))
                .paymentMethod(method)
                .paymentStatus(settledAtCreation ? "PAID" : "PENDING")
                .subtotal(subtotal.setScale(2, RoundingMode.HALF_UP))
                .discountAmount(discountAmt)
                .taxAmount(taxAmt)
                .totalAmount(grandTotal)
                .status("PLACED")
                .items(lines)
                .build();

        return orderRepository.save(order);
    }

    @Transactional(readOnly = true)
    public Page<FoodOrder> getRestaurantOrders(Long restaurantId, String status, Pageable pageable) {
        if (status != null && !status.isBlank()) {
            return orderRepository.findByRestaurantIdAndStatusOrderByCreatedAtDesc(
                    restaurantId, status.trim().toUpperCase(Locale.ROOT), pageable);
        }
        return orderRepository.findByRestaurantIdOrderByCreatedAtDesc(restaurantId, pageable);
    }

    @Transactional(readOnly = true)
    public FoodOrder getOrder(Long orderId) {
        return orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("FoodOrder not found: " + orderId));
    }

    @Transactional
    public FoodOrder updateStatus(Long orderId, String status) {
        String normalized = status == null ? "" : status.trim().toUpperCase(Locale.ROOT);
        if (!VALID_STATUSES.contains(normalized)) {
            throw new IllegalArgumentException("Unsupported order status: " + status);
        }
        FoodOrder order = getOrder(orderId);
        order.setStatus(normalized);
        LocalDateTime now = LocalDateTime.now();
        switch (normalized) {
            case "PREPARING" -> {
                if (order.getPrepStartedAt() == null) order.setPrepStartedAt(now);
            }
            case "READY" -> {
                order.setReadyAt(now);
                if (order.getDeliveryOtp() == null) {
                    order.setDeliveryOtp(String.format("%06d", 100000 + random.nextInt(900000)));
                }
            }
            case "DELIVERED" -> order.setDeliveredAt(now);
            case "CANCELLED" -> order.setCancelledAt(now);
            default -> {}
        }
        return orderRepository.save(order);
    }

    @Transactional
    public FoodOrder settleOrder(Long orderId, String paymentMethod) {
        String method = normalizeMethod(paymentMethod);
        if (!POS_PAID_METHODS.contains(method)) {
            throw new IllegalArgumentException("Payment method must be CASH, UPI, CARD, FLAT_TAB, SPLIT, or WALLET");
        }
        FoodOrder order = getOrder(orderId);
        if ("CANCELLED".equalsIgnoreCase(order.getStatus())) {
            throw new IllegalStateException("Cancelled orders cannot be settled.");
        }
        order.setPaymentMethod(method);
        order.setPaymentStatus("PAID");
        return orderRepository.save(order);
    }

    private static BigDecimal nonNegative(BigDecimal val) {
        if (val == null || val.compareTo(BigDecimal.ZERO) < 0) return BigDecimal.ZERO;
        return val.min(HUNDRED);
    }

    private static String normalizeOrderType(String orderType) {
        if (orderType == null || orderType.isBlank()) return "DINE_IN";
        String up = orderType.trim().toUpperCase(Locale.ROOT);
        return switch (up) {
            case "DINE_IN", "TAKEAWAY", "DELIVERY" -> up;
            default -> throw new IllegalArgumentException("Unsupported orderType: " + orderType);
        };
    }

    private static String normalizeMethod(String method) {
        if (method == null || method.isBlank()) return "PENDING";
        return method.trim().toUpperCase(Locale.ROOT);
    }

    private static String blankToNull(String val) {
        return val == null || val.isBlank() ? null : val.trim();
    }
}
