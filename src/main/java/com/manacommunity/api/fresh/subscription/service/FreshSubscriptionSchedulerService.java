package com.manacommunity.api.fresh.subscription.service;

import com.manacommunity.api.commerce.core.service.CommerceWalletService;
import com.manacommunity.api.fresh.entity.FreshOrder;
import com.manacommunity.api.fresh.entity.FreshOrderItem;
import com.manacommunity.api.fresh.inventory.model.FreshProductStock;
import com.manacommunity.api.fresh.inventory.repository.FreshProductStockRepository;
import com.manacommunity.api.fresh.repository.FreshOrderRepository;
import com.manacommunity.api.fresh.subscription.model.FreshSubscription;
import com.manacommunity.api.fresh.subscription.model.FreshSubscriptionItem;
import com.manacommunity.api.fresh.subscription.repository.FreshSubscriptionPauseRepository;
import com.manacommunity.api.fresh.subscription.repository.FreshSubscriptionRepository;
import com.manacommunity.api.vendor.commerce.model.VendorProduct;
import com.manacommunity.api.vendor.commerce.model.VendorProductVariant;
import com.manacommunity.api.vendor.commerce.repository.VendorProductRepository;
import com.manacommunity.common.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class FreshSubscriptionSchedulerService {

    private final FreshSubscriptionRepository subscriptionRepository;
    private final FreshSubscriptionPauseRepository pauseRepository;
    private final FreshOrderRepository orderRepository;

    @Autowired(required = false)
    private CommerceWalletService walletService;

    @Autowired(required = false)
    private AppUserRepository userRepository;

    @Autowired(required = false)
    private VendorProductRepository vendorProductRepository;

    @Autowired(required = false)
    private FreshProductStockRepository stockRepository;

    @Transactional
    public void generateDailyOrders() {
        LocalDate today = LocalDate.now();
        int todayBit = 1 << (today.getDayOfWeek().getValue() - 1);

        List<FreshSubscription> active = new ArrayList<>(subscriptionRepository
                .findByStatus(FreshSubscription.Status.ACTIVE));
        active.sort(Comparator.comparing(FreshSubscription::getId));

        Set<Long> pausedIds = pauseRepository.findPausedSubscriptionIdsForDate(today)
                .stream().collect(Collectors.toSet());

        int generated = 0;
        for (FreshSubscription sub : active) {
            if (pausedIds.contains(sub.getId())) continue;
            if ((sub.getDeliveryDaysMask() & todayBit) == 0) continue;
            if (sub.getEndDate() != null && today.isAfter(sub.getEndDate())) continue;

            if (tryGenerateAndBillOrder(sub, today)) {
                generated++;
            }
        }
        log.info("Subscription scheduler: generated {} orders for {}", generated, today);
    }

    @Transactional
    public int generateForCommunity(Long communityId, LocalDate date) {
        int dateBit = 1 << (date.getDayOfWeek().getValue() - 1);
        Set<Long> pausedIds = pauseRepository.findPausedSubscriptionIdsForDate(date)
                .stream().collect(Collectors.toSet());

        List<FreshSubscription> subs = new ArrayList<>(subscriptionRepository
                .findByCommunityIdAndStatus(communityId, FreshSubscription.Status.ACTIVE));
        subs.sort(Comparator.comparing(FreshSubscription::getId));

        int count = 0;
        for (FreshSubscription sub : subs) {
            if (pausedIds.contains(sub.getId())) continue;
            if ((sub.getDeliveryDaysMask() & dateBit) == 0) continue;
            if (sub.getEndDate() != null && date.isAfter(sub.getEndDate())) continue;

            if (tryGenerateAndBillOrder(sub, date)) {
                count++;
            }
        }
        return count;
    }

    private boolean tryGenerateAndBillOrder(FreshSubscription listed, LocalDate date) {
        FreshSubscription sub = subscriptionRepository.findByIdForUpdate(listed.getId()).orElse(null);
        if (sub == null || sub.getStatus() != FreshSubscription.Status.ACTIVE) {
            return false;
        }
        String marker = "Auto-generated from subscription #" + sub.getId() + " for " + date;
        List<FreshOrder> existing = orderRepository.findByResidentIdOrderByCreatedAtDesc(sub.getResidentId());
        if (existing != null && existing.stream().anyMatch(o -> o.getNotes() != null && o.getNotes().contains(marker))) {
            return false;
        }

        if (!hasAvailableStock(sub)) {
            log.warn("Subscription #{} skipped for {} due to insufficient stock.", sub.getId(), date);
            recordSkip(sub, date, "OUT_OF_STOCK");
            return false;
        }

        FreshOrder order = buildOrderFromSubscription(sub, date);
        if (walletService != null && userRepository != null && order.getTotalAmount() != null
                && order.getTotalAmount().compareTo(BigDecimal.ZERO) > 0) {
            try {
                var resident = userRepository.findById(sub.getResidentId()).orElse(null);
                if (resident != null) {
                    String ref = "FSUB-" + sub.getId() + "-" + date;
                    walletService.debit(resident, order.getTotalAmount(), ref,
                            "Mana Fresh Subscription #" + sub.getId() + " (" + date + ")");
                    order.setNotes(order.getNotes() + " | WalletRef: " + ref);
                }
            } catch (IllegalStateException ex) {
                log.warn("Subscription #{} skipped for {} — insufficient wallet balance: {}",
                        sub.getId(), date, ex.getMessage());
                recordSkip(sub, date, "LOW_BALANCE");
                return false;
            }
        }

        orderRepository.save(order);
        if (sub.getLastSkippedOn() != null) {
            sub.setLastSkippedOn(null);
            sub.setLastSkipReason(null);
            subscriptionRepository.save(sub);
        }
        return true;
    }

    private void recordSkip(FreshSubscription sub, LocalDate date, String reason) {
        sub.setLastSkippedOn(date);
        sub.setLastSkipReason(reason);
        subscriptionRepository.save(sub);
    }

    private boolean hasAvailableStock(FreshSubscription sub) {
        if (vendorProductRepository == null || stockRepository == null || sub.getItems() == null) {
            return true;
        }
        for (FreshSubscriptionItem si : sub.getItems()) {
            VendorProduct vp = vendorProductRepository.findById(si.getVendorProductId()).orElse(null);
            if (vp == null || vp.getVariants() == null || vp.getVariants().isEmpty()) continue;
            List<FreshProductStock> allVariantStock = new ArrayList<>();
            for (VendorProductVariant variant : vp.getVariants()) {
                List<FreshProductStock> stocks = stockRepository.findBySkuId(variant.getSku());
                if (stocks != null) allVariantStock.addAll(stocks);
            }
            if (!allVariantStock.isEmpty()) {
                BigDecimal available = allVariantStock.stream()
                        .map(FreshProductStock::getAvailableQty)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                if (available.compareTo(si.getQuantity()) < 0) return false;
            }
        }
        return true;
    }

    private FreshOrder buildOrderFromSubscription(FreshSubscription sub, LocalDate date) {
        FreshOrder order = FreshOrder.builder()
                .communityId(sub.getCommunityId())
                .residentId(sub.getResidentId())
                .status(FreshOrder.OrderStatus.CONFIRMED)
                .deliveryAddress(sub.getDeliveryAddress())
                .deliverySlot(sub.getDeliverySlot())
                .notes("Auto-generated from subscription #" + sub.getId() + " for " + date)
                .build();

        BigDecimal total = BigDecimal.ZERO;
        List<FreshOrderItem> items = new ArrayList<>();
        for (FreshSubscriptionItem si : sub.getItems()) {
            BigDecimal subtotal = si.getUnitPrice().multiply(si.getQuantity());
            FreshOrderItem item = FreshOrderItem.builder()
                    .order(order)
                    .productId(si.getVendorProductId())
                    .quantity(si.getQuantity().intValue())
                    .unitPrice(si.getUnitPrice())
                    .build();
            items.add(item);
            total = total.add(subtotal);
        }

        order.setItems(items);
        order.setTotalAmount(total);
        return order;
    }
}
