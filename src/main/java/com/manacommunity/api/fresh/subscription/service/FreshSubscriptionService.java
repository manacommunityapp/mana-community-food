package com.manacommunity.api.fresh.subscription.service;

import com.manacommunity.api.fresh.catalog.model.FreshProductPricing;
import com.manacommunity.api.fresh.catalog.repository.FreshProductPricingRepository;
import com.manacommunity.api.fresh.subscription.model.FreshSubscription;
import com.manacommunity.api.fresh.subscription.model.FreshSubscriptionItem;
import com.manacommunity.api.fresh.subscription.model.FreshSubscriptionPause;
import com.manacommunity.api.fresh.subscription.repository.FreshSubscriptionPauseRepository;
import com.manacommunity.api.fresh.subscription.repository.FreshSubscriptionRepository;
import com.manacommunity.api.vendor.commerce.model.VendorProduct;
import com.manacommunity.api.vendor.commerce.model.VendorProductVariant;
import com.manacommunity.api.vendor.commerce.repository.VendorProductRepository;
import com.manacommunity.api.vendor.commerce.repository.VendorProductVariantRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

@Service
@RequiredArgsConstructor
public class FreshSubscriptionService {

    private final FreshSubscriptionRepository subscriptionRepository;
    private final FreshSubscriptionPauseRepository pauseRepository;
    private final VendorProductRepository vendorProductRepository;
    private final VendorProductVariantRepository variantRepository;
    private final FreshProductPricingRepository pricingRepository;

    @Autowired(required = false)
    private FreshSubscriptionSchedulerService schedulerService;

    public record SubscriptionItemInput(Long vendorProductId, String skuId, BigDecimal quantity, String unitOfMeasure) {}

    public record CreateSubscriptionInput(
            Long communityId,
            Integer deliveryDaysMask,
            String deliverySlot,
            String deliveryAddress,
            LocalDate startDate,
            LocalDate endDate,
            List<SubscriptionItemInput> items
    ) {}

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getMySubscriptions(Long residentId) {
        return subscriptionRepository.findByResidentIdOrderByCreatedAtDesc(residentId)
                .stream()
                .map(this::toDtoMap)
                .toList();
    }

    @Transactional
    public Map<String, Object> createSubscription(Long residentId, Long fallbackCommunityId, CreateSubscriptionInput input) {
        if (input == null || input.items() == null || input.items().isEmpty()) {
            throw new IllegalArgumentException("Subscription must include at least one item.");
        }
        if (input.deliveryAddress() == null || input.deliveryAddress().isBlank()) {
            throw new IllegalArgumentException("Delivery address is required.");
        }
        int mask = (input.deliveryDaysMask() != null && input.deliveryDaysMask() > 0)
                ? input.deliveryDaysMask()
                : 127;
        Long communityId = input.communityId() != null ? input.communityId() : fallbackCommunityId;

        FreshSubscription sub = FreshSubscription.builder()
                .communityId(communityId)
                .residentId(residentId)
                .status(FreshSubscription.Status.ACTIVE)
                .startDate(input.startDate() != null ? input.startDate() : LocalDate.now().plusDays(1))
                .endDate(input.endDate())
                .deliveryDaysMask(mask)
                .deliverySlot(input.deliverySlot() != null && !input.deliverySlot().isBlank() ? input.deliverySlot() : "06:00_08:00")
                .deliveryAddress(input.deliveryAddress().trim())
                .build();

        BigDecimal dailyTotal = BigDecimal.ZERO;
        Long inferredVendorId = null;

        for (SubscriptionItemInput itemIn : input.items()) {
            if (itemIn.quantity() == null || itemIn.quantity().compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException("Subscription item quantity must be positive.");
            }
            VendorProduct vp = null;
            VendorProductVariant variant = null;
            if (itemIn.skuId() != null && !itemIn.skuId().isBlank()) {
                variant = variantRepository.findBySku(itemIn.skuId())
                        .orElseThrow(() -> new IllegalArgumentException("Unknown SKU: " + itemIn.skuId()));
                vp = variant.getProduct();
            } else if (itemIn.vendorProductId() != null) {
                vp = vendorProductRepository.findById(itemIn.vendorProductId())
                        .orElseThrow(() -> new IllegalArgumentException("Product not found: " + itemIn.vendorProductId()));
                if (vp.getVariants() != null && !vp.getVariants().isEmpty()) {
                    variant = vp.getVariants().get(0);
                }
            } else {
                throw new IllegalArgumentException("Each subscription item requires vendorProductId or skuId.");
            }

            if (inferredVendorId == null && vp.getVendor() != null) {
                inferredVendorId = vp.getVendor().getId();
            }

            BigDecimal authoritativePrice = pricingRepository.findActiveByProductId(vp.getId())
                    .map(FreshProductPricing::getResidentSellingPrice)
                    .orElse(variant != null && variant.getDefaultCommunityPrice() != null
                            ? variant.getDefaultCommunityPrice()
                            : BigDecimal.ZERO);

            String uom = itemIn.unitOfMeasure() != null && !itemIn.unitOfMeasure().isBlank()
                    ? itemIn.unitOfMeasure()
                    : (variant != null && variant.getUnitOfMeasure() != null ? variant.getUnitOfMeasure() : "PACK");

            FreshSubscriptionItem subItem = FreshSubscriptionItem.builder()
                    .subscription(sub)
                    .vendorProductId(vp.getId())
                    .quantity(itemIn.quantity())
                    .unitOfMeasure(uom)
                    .unitPrice(authoritativePrice)
                    .build();
            sub.getItems().add(subItem);
            dailyTotal = dailyTotal.add(authoritativePrice.multiply(itemIn.quantity()));
        }

        sub.setVendorId(inferredVendorId);
        sub.setDailyTotalAmount(dailyTotal);
        FreshSubscription saved = subscriptionRepository.save(sub);
        return toDtoMap(saved);
    }

    @Transactional
    public Map<String, Object> pauseSubscription(Long subscriptionId, Long residentId, LocalDate from, LocalDate to, String reason) {
        FreshSubscription sub = requireOwnedSubscription(subscriptionId, residentId);
        if (sub.getStatus() == FreshSubscription.Status.CANCELLED) {
            throw new IllegalStateException("Cannot pause a cancelled subscription.");
        }
        LocalDate pauseFrom = from != null ? from : LocalDate.now().plusDays(1);
        LocalDate pauseTo = to != null ? to : pauseFrom.plusDays(6);
        if (pauseTo.isBefore(pauseFrom)) {
            throw new IllegalArgumentException("pauseTo cannot be before pauseFrom.");
        }

        FreshSubscriptionPause pause = FreshSubscriptionPause.builder()
                .subscription(sub)
                .pauseFrom(pauseFrom)
                .pauseTo(pauseTo)
                .reason(reason != null ? reason : "Resident vacation pause")
                .build();
        pauseRepository.save(pause);
        sub.getPauses().add(pause);
        sub.setStatus(FreshSubscription.Status.PAUSED);
        return toDtoMap(subscriptionRepository.save(sub));
    }

    @Transactional
    public Map<String, Object> resumeSubscription(Long subscriptionId, Long residentId) {
        FreshSubscription sub = requireOwnedSubscription(subscriptionId, residentId);
        if (sub.getStatus() == FreshSubscription.Status.CANCELLED) {
            throw new IllegalStateException("Cannot resume a cancelled subscription.");
        }
        sub.setStatus(FreshSubscription.Status.ACTIVE);
        return toDtoMap(subscriptionRepository.save(sub));
    }

    @Transactional
    public Map<String, Object> cancelSubscription(Long subscriptionId, Long residentId) {
        FreshSubscription sub = requireOwnedSubscription(subscriptionId, residentId);
        sub.setStatus(FreshSubscription.Status.CANCELLED);
        sub.setEndDate(LocalDate.now());
        return toDtoMap(subscriptionRepository.save(sub));
    }

    @Transactional
    public int triggerDailyOrdersForCommunity(Long communityId, LocalDate date) {
        if (schedulerService == null) {
            throw new IllegalStateException("FreshSubscriptionSchedulerService is not configured.");
        }
        return schedulerService.generateForCommunity(communityId, date != null ? date : LocalDate.now());
    }

    private FreshSubscription requireOwnedSubscription(Long subscriptionId, Long residentId) {
        FreshSubscription sub = subscriptionRepository.findById(subscriptionId)
                .orElseThrow(() -> new IllegalArgumentException("Subscription not found: " + subscriptionId));
        if (!Objects.equals(sub.getResidentId(), residentId)) {
            throw new AccessDeniedException("You do not own subscription " + subscriptionId);
        }
        return sub;
    }

    private Map<String, Object> toDtoMap(FreshSubscription sub) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", sub.getId());
        m.put("communityId", sub.getCommunityId());
        m.put("residentId", sub.getResidentId());
        m.put("vendorId", sub.getVendorId());
        m.put("status", sub.getStatus().name());
        m.put("startDate", sub.getStartDate() != null ? sub.getStartDate().toString() : null);
        m.put("endDate", sub.getEndDate() != null ? sub.getEndDate().toString() : null);
        m.put("deliveryDaysMask", sub.getDeliveryDaysMask());
        m.put("deliverySlot", sub.getDeliverySlot());
        m.put("deliveryAddress", sub.getDeliveryAddress());
        m.put("dailyTotalAmount", sub.getDailyTotalAmount());
        m.put("lastSkippedOn", sub.getLastSkippedOn() != null ? sub.getLastSkippedOn().toString() : null);
        m.put("lastSkipReason", sub.getLastSkipReason());

        List<Map<String, Object>> itemList = new ArrayList<>();
        for (FreshSubscriptionItem it : sub.getItems()) {
            Map<String, Object> im = new LinkedHashMap<>();
            im.put("id", it.getId());
            im.put("vendorProductId", it.getVendorProductId());
            vendorProductRepository.findById(it.getVendorProductId())
                    .ifPresent(vp -> im.put("productName", vp.getName()));
            im.put("quantity", it.getQuantity());
            im.put("unitOfMeasure", it.getUnitOfMeasure());
            im.put("unitPrice", it.getUnitPrice());
            itemList.add(im);
        }
        m.put("items", itemList);

        List<Map<String, Object>> pauseList = new ArrayList<>();
        for (FreshSubscriptionPause p : sub.getPauses()) {
            Map<String, Object> pm = new LinkedHashMap<>();
            pm.put("id", p.getId());
            pm.put("pauseFrom", p.getPauseFrom().toString());
            pm.put("pauseTo", p.getPauseTo().toString());
            pm.put("reason", p.getReason());
            pauseList.add(pm);
        }
        m.put("pauses", pauseList);
        return m;
    }
}
