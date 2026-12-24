package com.manacommunity.api.food.service;

import com.manacommunity.common.exception.ResourceNotFoundException;
import com.manacommunity.common.exception.UnauthorizedActionException;
import com.manacommunity.api.food.model.GroceryItem;
import com.manacommunity.api.food.model.GroceryOrder;
import com.manacommunity.api.food.model.GroceryOrderItem;
import com.manacommunity.api.food.repository.GroceryItemRepository;
import com.manacommunity.api.food.repository.GroceryOrderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class GroceryService {

    private final GroceryItemRepository itemRepository;
    private final GroceryOrderRepository orderRepository;

    public Page<GroceryItem> getItems(Long communityId, String category, int page, int size) {
        if (category != null && !category.isEmpty()) {
            return itemRepository.findByCommunityIdAndCategoryAndIsAvailableTrue(communityId, category, PageRequest.of(page, size));
        }
        return itemRepository.findByCommunityIdAndIsAvailableTrue(communityId, PageRequest.of(page, size));
    }

    public GroceryItem getItemById(Long id) {
        return itemRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Grocery item not found with id: " + id));
    }

    public List<GroceryItem> getOrganicItems(Long communityId) {
        return itemRepository.findByCommunityIdAndIsOrganicTrueAndIsAvailableTrue(communityId);
    }

    @Transactional
    public GroceryItem createItem(GroceryItem item) {
        item.setId(null);
        return itemRepository.save(item);
    }

    @Transactional
    public GroceryItem updateItem(Long id, GroceryItem updated) {
        GroceryItem item = getItemById(id);
        item.setName(updated.getName());
        item.setDescription(updated.getDescription());
        item.setCategory(updated.getCategory());
        item.setPrice(updated.getPrice());
        item.setUnit(updated.getUnit());
        item.setImageUrl(updated.getImageUrl());
        item.setIsOrganic(updated.getIsOrganic());
        item.setIsAvailable(updated.getIsAvailable());
        item.setStockQuantity(updated.getStockQuantity());
        item.setFarmerName(updated.getFarmerName());
        return itemRepository.save(item);
    }

    public Page<GroceryOrder> getUserOrders(Long userId, int page, int size) {
        return orderRepository.findByUserIdOrderByCreatedAtDesc(userId, PageRequest.of(page, size));
    }

    public GroceryOrder getOrderById(Long id) {
        return orderRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Grocery order not found with id: " + id));
    }

    @Transactional
    public GroceryOrder placeOrder(Long userId, Long communityId, GroceryOrder request) {
        if (request.getItems() == null || request.getItems().isEmpty()) {
            throw new IllegalArgumentException("At least one item is required");
        }
        // Names, units and prices come from the catalogue; the request only chooses items and quantities.
        List<GroceryOrderItem> lines = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        for (GroceryOrderItem wanted : request.getItems()) {
            if (wanted.getGroceryItemId() == null || wanted.getQuantity() == null || wanted.getQuantity() < 1) {
                throw new IllegalArgumentException("Each item needs a groceryItemId and a quantity of at least 1");
            }
            GroceryItem item = getItemById(wanted.getGroceryItemId());
            if (!communityId.equals(item.getCommunityId())) {
                throw new UnauthorizedActionException("Access denied: item belongs to another community");
            }
            if (!Boolean.TRUE.equals(item.getIsAvailable())) {
                throw new IllegalStateException(item.getName() + " is not available");
            }
            lines.add(GroceryOrderItem.builder()
                    .groceryItemId(item.getId())
                    .itemName(item.getName())
                    .quantity(wanted.getQuantity())
                    .price(item.getPrice())
                    .unit(item.getUnit())
                    .build());
            total = total.add(item.getPrice().multiply(BigDecimal.valueOf(wanted.getQuantity())));
        }
        return orderRepository.save(GroceryOrder.builder()
                .userId(userId)
                .communityId(communityId)
                .totalAmount(total)
                .deliveryAddress(request.getDeliveryAddress())
                .deliverySlot(request.getDeliverySlot())
                .items(lines)
                .build());
    }

    @Transactional
    public GroceryOrder updateOrderStatus(Long id, String status) {
        GroceryOrder order = getOrderById(id);
        order.setStatus(status);
        return orderRepository.save(order);
    }
}
