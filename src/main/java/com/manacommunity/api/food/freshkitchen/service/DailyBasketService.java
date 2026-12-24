package com.manacommunity.api.food.freshkitchen.service;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.fresh.security.FreshSecurityEvaluator;
import com.manacommunity.common.exception.ResourceNotFoundException;
import com.manacommunity.common.exception.UnauthorizedActionException;
import com.manacommunity.common.user.security.UserPrincipal;
import com.manacommunity.api.food.freshkitchen.dto.BasketItemRequest;
import com.manacommunity.api.food.freshkitchen.dto.DailyBasketDto;
import com.manacommunity.api.food.freshkitchen.dto.DailyBasketItemDto;
import com.manacommunity.api.food.freshkitchen.dto.DeliveryPassDto;
import com.manacommunity.api.food.freshkitchen.dto.HandoverVerifyRequest;
import com.manacommunity.api.food.freshkitchen.dto.VacationPauseRequest;
import com.manacommunity.api.food.freshkitchen.model.*;
import com.manacommunity.api.food.freshkitchen.repository.BreakfastComboRepository;
import com.manacommunity.api.food.freshkitchen.repository.DailyBasketItemRepository;
import com.manacommunity.api.food.freshkitchen.repository.DailyBasketOrderRepository;
import com.manacommunity.api.food.freshkitchen.repository.DailyBasketRepository;
import com.manacommunity.api.food.freshkitchen.repository.FreshFoodProductConfigRepository;
import com.manacommunity.common.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.common.user.model.AppUser;
import com.manacommunity.common.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class DailyBasketService {

    private final DailyBasketRepository basketRepository;
    private final DailyBasketItemRepository basketItemRepository;
    private final FreshFoodProductConfigRepository productConfigRepository;
    private final AppUserRepository userRepository;
    private final CommunityRepository communityRepository;
    private final DailyBasketOrderRepository dailyBasketOrderRepository;
    private final VendorProductionCapacityService capacityService;
    private final BreakfastComboRepository comboRepository;
    private final FreshSecurityEvaluator freshSecurity;

    private final SecureRandom secureRandom = new SecureRandom();

    @Transactional
    public DailyBasketDto getOrCreateUserBasket(Long userId, Long communityId) {
        DailyBasket basket = basketRepository.findByUserIdAndCommunityId(userId, communityId)
                .orElseGet(() -> {
                    AppUser user = userRepository.findById(userId)
                            .orElseThrow(() -> new ResourceNotFoundException("AppUser not found with id: " + userId));
                    Community community = communityRepository.findById(communityId)
                            .orElseThrow(() -> new ResourceNotFoundException("Community not found with id: " + communityId));

                    String defaultAddress = (user.getFlatNo() != null ? "Flat " + user.getFlatNo() : "")
                            + (user.getTower() != null ? ", Tower " + user.getTower() : "")
                            + (user.getBlock() != null ? ", Block " + user.getBlock() : "");
                    if (defaultAddress.isBlank()) {
                        defaultAddress = "Community Resident Doorstep";
                    }

                    DailyBasket newBasket = DailyBasket.builder()
                            .user(user)
                            .community(community)
                            .isActive(true)
                            .isPaused(false)
                            .deliverySlot("MORNING_06_00_07_00")
                            .deliveryAddress(defaultAddress)
                            .build();
                    return basketRepository.save(newBasket);
                });

        return DailyBasketDto.fromEntity(basket);
    }

    @Transactional
    public DailyBasketDto updateBasketConfig(Long userId, Long communityId, DailyBasketDto dto) {
        DailyBasket basket = basketRepository.findByUserIdAndCommunityId(userId, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("DailyBasket for user " + userId + " and community " + communityId));

        if (dto.getDeliverySlot() != null) {
            basket.setDeliverySlot(dto.getDeliverySlot());
        }
        if (dto.getDeliveryAddress() != null) {
            basket.setDeliveryAddress(dto.getDeliveryAddress());
        }
        if (dto.getNotes() != null) {
            basket.setNotes(dto.getNotes());
        }
        if (dto.getIsActive() != null) {
            basket.setIsActive(dto.getIsActive());
        }

        basket = basketRepository.save(basket);
        return DailyBasketDto.fromEntity(basket);
    }

    @Transactional
    public DailyBasketItemDto addItem(Long userId, Long communityId, BasketItemRequest request) {
        DailyBasket basket = basketRepository.findByUserIdAndCommunityId(userId, communityId)
                .orElseGet(() -> {
                    getOrCreateUserBasket(userId, communityId);
                    return basketRepository.findByUserIdAndCommunityId(userId, communityId).orElseThrow();
                });

        // Name and price come from the catalogue, never from the request: basket orders are generated as paid.
        String productName;
        BigDecimal unitPrice;
        FoodCategory category = request.getCategory() != null ? request.getCategory() : FoodCategory.BATTER;
        ExecutionMode mode = request.getExecutionMode() != null ? request.getExecutionMode() : ExecutionMode.DAILY_BASKET;
        FreshFoodProductConfig config = productConfigRepository
                .findByProductIdAndIsActiveTrue(request.getProductId()).orElse(null);
        if (config != null) {
            productName = config.getName();
            unitPrice = config.getUnitPrice();
            category = config.getCategory();
            mode = config.getExecutionMode();
        } else {
            BreakfastCombo combo = comboRepository.findByComboCodeAndIsActiveTrue(request.getProductId())
                    .orElseThrow(() -> new InvalidInputException("Product is not in the catalogue: " + request.getProductId()));
            productName = combo.getName();
            unitPrice = combo.getDiscountedPrice() != null ? combo.getDiscountedPrice() : combo.getBasePrice();
        }

        DailyBasketItem item = DailyBasketItem.builder()
                .basket(basket)
                .productId(request.getProductId())
                .productName(productName)
                .quantity(request.getQuantity() != null ? request.getQuantity() : 1)
                .unitPrice(unitPrice)
                .category(category)
                .executionMode(mode)
                .mon(request.getMon() != null ? request.getMon() : true)
                .tue(request.getTue() != null ? request.getTue() : true)
                .wed(request.getWed() != null ? request.getWed() : true)
                .thu(request.getThu() != null ? request.getThu() : true)
                .fri(request.getFri() != null ? request.getFri() : true)
                .sat(request.getSat() != null ? request.getSat() : true)
                .sun(request.getSun() != null ? request.getSun() : true)
                .specialInstructions(request.getSpecialInstructions())
                .isActive(true)
                .build();

        item.syncDaysOfWeekString();
        item = basketItemRepository.save(item);
        return DailyBasketItemDto.fromEntity(item);
    }

    @Transactional
    public DailyBasketItemDto updateItem(Long userId, Long communityId, Long itemId, BasketItemRequest request) {
        DailyBasket basket = basketRepository.findByUserIdAndCommunityId(userId, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("DailyBasket for user " + userId));

        DailyBasketItem item = basketItemRepository.findByIdAndBasketId(itemId, basket.getId())
                .orElseThrow(() -> new ResourceNotFoundException("DailyBasketItem not found with id: " + itemId));

        if (request.getQuantity() != null) {
            item.setQuantity(request.getQuantity());
        }
        if (request.getMon() != null) item.setMon(request.getMon());
        if (request.getTue() != null) item.setTue(request.getTue());
        if (request.getWed() != null) item.setWed(request.getWed());
        if (request.getThu() != null) item.setThu(request.getThu());
        if (request.getFri() != null) item.setFri(request.getFri());
        if (request.getSat() != null) item.setSat(request.getSat());
        if (request.getSun() != null) item.setSun(request.getSun());
        if (request.getSpecialInstructions() != null) item.setSpecialInstructions(request.getSpecialInstructions());

        item.syncDaysOfWeekString();
        item = basketItemRepository.save(item);
        return DailyBasketItemDto.fromEntity(item);
    }

    @Transactional
    public void removeItem(Long userId, Long communityId, Long itemId) {
        DailyBasket basket = basketRepository.findByUserIdAndCommunityId(userId, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("DailyBasket for user " + userId));

        DailyBasketItem item = basketItemRepository.findByIdAndBasketId(itemId, basket.getId())
                .orElseThrow(() -> new ResourceNotFoundException("DailyBasketItem not found with id: " + itemId));

        basketItemRepository.delete(item);
    }

    @Transactional
    public DailyBasketDto pauseBasket(Long userId, Long communityId, VacationPauseRequest request) {
        DailyBasket basket = basketRepository.findByUserIdAndCommunityId(userId, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("DailyBasket for user " + userId));

        if (request.getPauseStartDate() == null || request.getPauseEndDate() == null) {
            throw new InvalidInputException("Both pauseStartDate and pauseEndDate are required");
        }
        if (request.getPauseEndDate().isBefore(request.getPauseStartDate())) {
            throw new InvalidInputException("pauseEndDate cannot be before pauseStartDate");
        }

        basket.setIsPaused(true);
        basket.setPauseStartDate(request.getPauseStartDate());
        basket.setPauseEndDate(request.getPauseEndDate());
        basket = basketRepository.save(basket);

        log.info("Daily basket {} paused from {} to {} for user {}", basket.getId(),
                request.getPauseStartDate(), request.getPauseEndDate(), userId);
        return DailyBasketDto.fromEntity(basket);
    }

    @Transactional
    public DailyBasketDto resumeBasket(Long userId, Long communityId) {
        DailyBasket basket = basketRepository.findByUserIdAndCommunityId(userId, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("DailyBasket for user " + userId));

        basket.setIsPaused(false);
        basket.setPauseStartDate(null);
        basket.setPauseEndDate(null);
        basket = basketRepository.save(basket);

        log.info("Daily basket {} resumed for user {}", basket.getId(), userId);
        return DailyBasketDto.fromEntity(basket);
    }

    /**
     * 10:00 PM Nightly Engine:
     * Generates authoritative DailyBasketOrder rows for active baskets eligible on targetDate.
     * Uses deterministic occurrence key DB-YYYYMMDD-{basketId} to ensure idempotent once-and-only-once execution.
     */
    @Transactional
    public int generateDailyOrders(LocalDate targetDate) {
        LocalDate date = targetDate != null ? targetDate : LocalDate.now().plusDays(1);
        DayOfWeek dow = date.getDayOfWeek();
        String dateFormatted = date.format(DateTimeFormatter.BASIC_ISO_DATE);

        List<DailyBasket> baskets = basketRepository.findByIsActiveTrue();
        int ordersGenerated = 0;

        for (DailyBasket basket : baskets) {
            if (basket.isPausedOn(date)) {
                log.debug("Basket {} is paused on date {}. Skipping order generation.", basket.getId(), date);
                continue;
            }

            List<DailyBasketItem> eligibleItems = basket.getItems().stream()
                    .filter(item -> Boolean.TRUE.equals(item.getIsActive()))
                    .filter(item -> item.isActiveOnDay(dow))
                    .toList();

            if (eligibleItems.isEmpty()) {
                continue;
            }

            // Deterministic order number for idempotent duplicate protection
            String orderNum = "DB-" + dateFormatted + "-" + basket.getId();
            if (dailyBasketOrderRepository.findByOrderNumber(orderNum).isPresent()) {
                log.debug("Order {} for basket {} on {} already generated. Skipping.", orderNum, basket.getId(), date);
                continue;
            }

            BigDecimal subtotal = BigDecimal.ZERO;
            List<DailyBasketOrderItem> orderItems = new ArrayList<>();

            DailyBasketOrder order = DailyBasketOrder.builder()
                    .orderNumber(orderNum)
                    .channel("FOOD_DELIVERY")
                    .buyerId(basket.getUser().getId())
                    .buyerName(basket.getUser().getFullName())
                    .communityId(basket.getCommunity().getId())
                    .vendorId("VND-FRESH-KITCHEN")
                    .vendorName("Mana Fresh Kitchen")
                    .basketId(basket.getId())
                    .channelReferenceId(String.valueOf(basket.getId()))
                    .status("CONFIRMED")
                    .subtotalAmount(BigDecimal.ZERO)
                    .totalAmount(BigDecimal.ZERO)
                    .savingsAmount(BigDecimal.ZERO)
                    .paymentMethod("CASHFREE_SUBSCRIPTION")
                    .paymentStatus("PAID")
                    .fulfillmentType("DOORSTEP")
                    .deliveryAddress(basket.getDeliveryAddress() != null ? basket.getDeliveryAddress() : "Community Doorstep")
                    .pickupSlot(basket.getDeliverySlot())
                    .estimatedDeliveryDate(date)
                    .handoverOtp(String.format("%06d", secureRandom.nextInt(900000) + 100000))
                    .qrToken("TKN-DB-" + basket.getId() + "-" + dateFormatted + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                    .isEscrowLocked(true)
                    .build();

            for (DailyBasketItem item : eligibleItems) {
                // Check and reserve vendor production capacity
                capacityService.checkAndReserveAnyCapacity(item.getProductId(), date, item.getQuantity());

                BigDecimal unitPrice = item.getUnitPrice() != null ? item.getUnitPrice() : BigDecimal.ZERO;
                BigDecimal lineTotal = unitPrice.multiply(BigDecimal.valueOf(item.getQuantity()));
                subtotal = subtotal.add(lineTotal);

                DailyBasketOrderItem orderItem = DailyBasketOrderItem.builder()
                        .order(order)
                        .productId(item.getProductId())
                        .sku("SKU-" + item.getProductId())
                        .title(item.getProductName())
                        .unitPrice(unitPrice)
                        .quantity(item.getQuantity())
                        .totalPrice(lineTotal)
                        .build();

                orderItems.add(orderItem);
            }

            order.setSubtotalAmount(subtotal);
            order.setTotalAmount(subtotal);
            order.setItems(orderItems);

            DailyBasketOrder saved = dailyBasketOrderRepository.save(order);
            ordersGenerated++;
            log.info("Generated Daily Basket Order {} for basket {} total Rs {}", orderNum, basket.getId(), subtotal);
        }

        return ordersGenerated;
    }

    @Transactional(readOnly = true)
    public DeliveryPassDto getTodayDeliveryPass(Long userId, Long communityId, LocalDate date) {
        LocalDate queryDate = date != null ? date : LocalDate.now();
        List<DailyBasketOrder> orders = dailyBasketOrderRepository.findByBuyerIdOrderByCreatedAtDesc(userId);

        // Find today's daily basket order
        Optional<DailyBasketOrder> todayOrder = orders.stream()
                .filter(o -> o.getOrderNumber() != null && o.getOrderNumber().startsWith("DB-"))
                .filter(o -> queryDate.equals(o.getEstimatedDeliveryDate()))
                .findFirst();

        if (todayOrder.isPresent()) {
            return DeliveryPassDto.fromEntity(todayOrder.get());
        }

        // Fallback: any active (CONFIRMED/OUT_FOR_DELIVERY) order for the user
        Optional<DailyBasketOrder> activeOrder = orders.stream()
                .filter(o -> o.getOrderNumber() != null && o.getOrderNumber().startsWith("DB-"))
                .filter(o -> "CONFIRMED".equals(o.getStatus()) || "OUT_FOR_DELIVERY".equals(o.getStatus()))
                .findFirst();

        return activeOrder.map(DeliveryPassDto::fromEntity).orElse(null);
    }

    @Transactional(readOnly = true)
    public DeliveryPassDto lookupOrderByTokenOrNumber(String tokenOrNumber, UserPrincipal principal) {
        if (tokenOrNumber == null || tokenOrNumber.isBlank()) {
            throw new InvalidInputException("Order number or QR token is required for lookup");
        }

        Optional<DailyBasketOrder> orderOpt = tokenOrNumber.startsWith("TKN-")
                ? dailyBasketOrderRepository.findByQrToken(tokenOrNumber)
                : dailyBasketOrderRepository.findByOrderNumber(tokenOrNumber);

        if (orderOpt.isEmpty()) {
            orderOpt = dailyBasketOrderRepository.findByQrToken(tokenOrNumber);
            if (orderOpt.isEmpty()) {
                orderOpt = dailyBasketOrderRepository.findByOrderNumber(tokenOrNumber);
            }
        }

        DailyBasketOrder order = orderOpt.orElseThrow(() -> new ResourceNotFoundException("DailyBasketOrder not found with: " + tokenOrNumber));
        if (!principal.getId().equals(order.getBuyerId())) {
            assertDelivers(principal, order);
        }

        DeliveryPassDto dto = DeliveryPassDto.fromEntity(order);
        // Security: Never expose the handover OTP to the runner lookup endpoint.
        // The OTP is only revealed to the buyer via getTodayDeliveryPass().
        // Neither is the QR token: order numbers are predictable, and the token alone confirms a delivery.
        dto.setHandoverOtp(null);
        dto.setQrToken(null);
        return dto;
    }

    private void assertDelivers(UserPrincipal principal, DailyBasketOrder order) {
        if (!freshSecurity.deliversBasket(principal, order.getVendorId(), order.getCommunityId())) {
            throw new UnauthorizedActionException("Access denied: you do not deliver this order");
        }
    }

    @Transactional
    public DeliveryPassDto verifyDeliveryHandover(HandoverVerifyRequest request, UserPrincipal principal) {
        if ((request.getQrToken() == null || request.getQrToken().isBlank()) &&
            (request.getOrderNumber() == null || request.getOrderNumber().isBlank())) {
            throw new InvalidInputException("Either QR token or order number must be provided for delivery verification");
        }

        DailyBasketOrder order = null;
        if (request.getQrToken() != null && !request.getQrToken().isBlank()) {
            order = dailyBasketOrderRepository.findByQrToken(request.getQrToken().trim()).orElse(null);
        }
        if (order == null && request.getOrderNumber() != null && !request.getOrderNumber().isBlank()) {
            order = dailyBasketOrderRepository.findByOrderNumber(request.getOrderNumber().trim()).orElse(null);
        }

        if (order == null) {
            throw new ResourceNotFoundException("Active Delivery Order not found: " + (request.getQrToken() != null ? request.getQrToken() : request.getOrderNumber()));
        }

        assertDelivers(principal, order);
        if ("CANCELLED".equals(order.getStatus()) || "DELIVERED".equals(order.getStatus())) {
            throw new IllegalStateException("Order is already " + order.getStatus());
        }

        // Security: Delivery MUST be verified by either the correct OTP or the matching QR token.
        boolean otpMatch = request.getHandoverOtp() != null
                && !request.getHandoverOtp().isBlank()
                && order.getHandoverOtp() != null
                && order.getHandoverOtp().trim().equals(request.getHandoverOtp().trim());
        boolean qrMatch = request.getQrToken() != null
                && !request.getQrToken().isBlank()
                && order.getQrToken() != null
                && order.getQrToken().trim().equals(request.getQrToken().trim());
        if (!otpMatch && !qrMatch) {
            throw new InvalidInputException(
                    "Delivery verification failed: a valid 6-digit OTP or matching QR token must be provided.");
        }

        order.setStatus("DELIVERED");
        order.setIsEscrowLocked(false);
        order.setActualDeliveryAt(LocalDateTime.now());
        if (request.getRunnerNotes() != null && !request.getRunnerNotes().isBlank()) {
            order.setVendorNotes((order.getVendorNotes() != null ? order.getVendorNotes() + " | " : "") + request.getRunnerNotes());
        }

        DailyBasketOrder saved = dailyBasketOrderRepository.save(order);
        log.info("Morning daily basket order {} successfully DELIVERED and escrow unlocked via runner handover.", saved.getOrderNumber());

        DeliveryPassDto pass = DeliveryPassDto.fromEntity(saved);
        pass.setHandoverOtp(null);
        pass.setQrToken(null);
        return pass;
    }

    @Transactional(readOnly = true)
    public void sendNightlyCutoffReminders(LocalDate tomorrow) {
        DayOfWeek dow = tomorrow.getDayOfWeek();
        List<DailyBasket> baskets = basketRepository.findByIsActiveTrue();
        for (DailyBasket basket : baskets) {
            if (basket.isPausedOn(tomorrow) || basket.getUser() == null) {
                continue;
            }
            boolean hasItems = basket.getItems().stream()
                    .filter(item -> Boolean.TRUE.equals(item.getIsActive()))
                    .anyMatch(item -> item.isActiveOnDay(dow));
            if (hasItems) {
                log.info("Nightly basket cutoff reminder for user {} delivery slot {}", basket.getUser().getId(), basket.getDeliverySlot());
            }
        }
    }

    @Transactional
    public int dispatchMorningOrders(LocalDate today) {
        List<DailyBasketOrder> orders = dailyBasketOrderRepository.findAll().stream()
                .filter(o -> o.getOrderNumber() != null && o.getOrderNumber().startsWith("DB-"))
                .filter(o -> today.equals(o.getEstimatedDeliveryDate()))
                .filter(o -> "CONFIRMED".equals(o.getStatus()))
                .toList();

        for (DailyBasketOrder order : orders) {
            order.setStatus("OUT_FOR_DELIVERY");
            dailyBasketOrderRepository.save(order);
            log.info("Morning out for delivery order: {}", order.getOrderNumber());
        }
        return orders.size();
    }
}