package com.manacommunity.api.food.service;

import com.manacommunity.api.food.model.FoodOrder;
import com.manacommunity.api.food.model.FoodRestaurant;
import com.manacommunity.api.food.model.MenuItem;
import com.manacommunity.api.food.repository.FoodOrderRepository;
import com.manacommunity.api.food.repository.MenuItemRepository;
import com.manacommunity.api.food.service.FoodPosOrderService.CreatePosLine;
import com.manacommunity.api.food.service.FoodPosOrderService.CreatePosOrderCommand;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("FoodPosOrderService unit tests")
class FoodPosOrderServiceTest {

    @Mock private FoodOrderRepository orderRepository;
    @Mock private MenuItemRepository menuItemRepository;
    @InjectMocks private FoodPosOrderService service;

    @Test
    @DisplayName("createOrder prices items from menu with discount and GST and does not auto-mark COD paid")
    void createOrder_serverPricesWithDiscountAndGst() {
        FoodRestaurant restaurant = FoodRestaurant.builder().id(9L).communityId(2L).name("Club Bistro").build();
        MenuItem dosa = MenuItem.builder().id(51L).name("Masala Dosa").price(new BigDecimal("120.00")).isAvailable(true).restaurant(restaurant).build();

        when(menuItemRepository.findById(51L)).thenReturn(Optional.of(dosa));
        when(orderRepository.save(any(FoodOrder.class))).thenAnswer(inv -> inv.getArgument(0));

        FoodOrder created = service.createOrder(77L, restaurant, new CreatePosOrderCommand(
                9L, "DINE_IN", "T4", "COD", false,
                new BigDecimal("10"), new BigDecimal("5"), "No onion",
                List.of(new CreatePosLine(51L, 2))));

        assertThat(created.getSubtotal()).isEqualByComparingTo("240.00");
        assertThat(created.getDiscountAmount()).isEqualByComparingTo("24.00");
        assertThat(created.getTaxAmount()).isEqualByComparingTo("10.80");
        assertThat(created.getTotalAmount()).isEqualByComparingTo("226.80");
        assertThat(created.getTableNumber()).isEqualTo("T4");
        assertThat(created.getOrderType()).isEqualTo("DINE_IN");
        assertThat(created.getPaymentStatus()).isEqualTo("PENDING");
    }

    @Test
    @DisplayName("updateStatus does not auto-mark COD as PAID; settleOrder marks PAID explicitly")
    void updateStatus_vs_settleOrder() {
        FoodOrder order = FoodOrder.builder()
                .id(12L)
                .restaurantId(9L)
                .userId(77L)
                .paymentMethod("COD")
                .paymentStatus("PENDING")
                .status("PLACED")
                .totalAmount(new BigDecimal("200.00"))
                .build();

        when(orderRepository.findById(12L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any(FoodOrder.class))).thenAnswer(inv -> inv.getArgument(0));

        FoodOrder delivered = service.updateStatus(12L, "DELIVERED");
        assertThat(delivered.getStatus()).isEqualTo("DELIVERED");
        assertThat(delivered.getPaymentStatus()).isEqualTo("PENDING");

        FoodOrder settled = service.settleOrder(12L, "UPI");
        assertThat(settled.getPaymentMethod()).isEqualTo("UPI");
        assertThat(settled.getPaymentStatus()).isEqualTo("PAID");

        assertThatThrownBy(() -> service.settleOrder(12L, "CRYPTO"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
