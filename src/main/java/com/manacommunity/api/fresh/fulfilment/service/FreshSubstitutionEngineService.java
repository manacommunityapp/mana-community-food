package com.manacommunity.api.fresh.fulfilment.service;

import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.api.commerce.core.model.CommerceOrderStatus;
import com.manacommunity.api.commerce.core.repository.CommerceOrderRepository;
import com.manacommunity.api.food.entity.OrderRefund;
import com.manacommunity.api.food.entity.ProductSubstitute;
import com.manacommunity.api.food.repository.ProductSubstituteRepository;
import com.manacommunity.api.food.service.OrderRefundService;
import com.manacommunity.api.fresh.fulfilment.model.FreshFulfilmentItem;
import com.manacommunity.api.fresh.fulfilment.model.FreshSubstitutionOffer;
import com.manacommunity.api.fresh.fulfilment.model.FulfilmentItemStatus;
import com.manacommunity.api.fresh.fulfilment.repository.FreshFulfilmentItemRepository;
import com.manacommunity.api.fresh.fulfilment.repository.FreshSubstitutionOfferRepository;
import com.manacommunity.api.vendor.commerce.repository.VendorProductVariantRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class FreshSubstitutionEngineService {

    private static final int APPROVAL_WINDOW_MINUTES = 15;

    private final ProductSubstituteRepository substituteRepository;
    private final FreshSubstitutionOfferRepository offerRepository;
    private final CommerceOrderRepository orderRepository;
    private final FreshFulfilmentItemRepository fulfilmentItemRepository;
    private final VendorProductVariantRepository variantRepository;
    private final OrderRefundService refundService;

    @Transactional
    public Map<String, Object> handleUnavailableItem(Long orderId, Long fulfilmentItemId, String originalSku,
                                                     String originalName, boolean residentOptedInAutoSwap) {
        CommerceOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Order not found: " + orderId));
        FreshFulfilmentItem fItem = fulfilmentItemId != null
                ? fulfilmentItemRepository.findById(fulfilmentItemId).orElse(null)
                : null;

        ProductSubstitute rule = substituteRepository.findAll().stream()
                .filter(s -> s.isActive() && originalSku.equalsIgnoreCase(s.getOriginalSku()))
                .min(Comparator.comparingInt(ProductSubstitute::getPriority))
                .orElse(null);

        if (rule == null || rule.getSubstituteSku() == null) {
            BigDecimal refundAmt = fItem != null ? fItem.getBilledPrice() : BigDecimal.ZERO;
            if (fItem != null) {
                fItem.setStatus(FulfilmentItemStatus.CANCELLED);
                fulfilmentItemRepository.save(fItem);
            }
            var refund = refundService.initiateRefund(
                    order.getCommunity().getId(), order.getId(), "FRESH",
                    order.getBuyer().getId(), OrderRefund.RefundTrigger.OUT_OF_STOCK,
                    refundAmt, "No substitute available for " + originalSku);
            return Map.of("action", "AUTO_REFUND_NO_SUBSTITUTE", "refundId", refund.getId());
        }

        BigDecimal priceDiff = rule.getPriceAdjustment() != null ? rule.getPriceAdjustment() : BigDecimal.ZERO;
        String subSku = rule.getSubstituteSku();
        String subName = variantRepository.findBySku(subSku)
                .map(v -> v.getProduct().getName() + " (" + v.getPackSize() + ")")
                .orElse(subSku);

        boolean canSilentSwap = residentOptedInAutoSwap && rule.isAutoApprove()
                && priceDiff.compareTo(BigDecimal.ZERO) <= 0;

        FreshSubstitutionOffer.OfferStatus status = canSilentSwap
                ? FreshSubstitutionOffer.OfferStatus.AUTO_SWAPPED
                : FreshSubstitutionOffer.OfferStatus.PENDING;

        String msg = canSilentSwap
                ? originalName + " replaced with " + subName + " (same/lower price)."
                : originalName + " is unavailable. Accept " + subName
                        + (priceDiff.compareTo(BigDecimal.ZERO) > 0 ? " (+₹" + priceDiff + ")" : "")
                        + ", Cancel item, or Request Full Refund within 15 minutes.";

        FreshSubstitutionOffer offer = FreshSubstitutionOffer.builder()
                .offerRef("SUB-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                .order(order)
                .fulfilmentItem(fItem)
                .residentUser(order.getBuyer())
                .originalSku(originalSku)
                .originalName(originalName)
                .substituteSku(subSku)
                .substituteName(subName)
                .priceAdjustment(priceDiff)
                .status(status)
                .notificationMessage(msg)
                .expiresAt(Instant.now().plusSeconds(APPROVAL_WINDOW_MINUTES * 60L))
                .respondedAt(canSilentSwap ? Instant.now() : null)
                .build();
        offer = offerRepository.save(offer);

        return Map.of(
                "offerRef", offer.getOfferRef(),
                "status", offer.getStatus().name(),
                "message", msg,
                "expiresAt", offer.getExpiresAt().toString()
        );
    }

    @Transactional
    public FreshSubstitutionOffer respondToOffer(String offerRef, String decision) {
        return respondToOffer(offerRef, decision, null);
    }

    @Transactional
    public FreshSubstitutionOffer respondToOffer(String offerRef, String decision, Long callerUserId) {
        FreshSubstitutionOffer offer = offerRepository.findByOfferRef(offerRef)
                .orElseThrow(() -> new IllegalArgumentException("Substitution offer not found: " + offerRef));
        if (callerUserId != null && offer.getResidentUser() != null
                && !Objects.equals(offer.getResidentUser().getId(), callerUserId)) {
            throw new AccessDeniedException("You do not have permission to respond to substitution offer " + offerRef);
        }
        if (offer.getStatus() != FreshSubstitutionOffer.OfferStatus.PENDING) {
            throw new IllegalStateException("Offer already finalized: " + offer.getStatus());
        }

        String norm = decision != null ? decision.toUpperCase() : "CANCEL_ITEM";
        switch (norm) {
            case "ACCEPT", "ACCEPT_SUBSTITUTE" -> offer.setStatus(FreshSubstitutionOffer.OfferStatus.ACCEPTED);
            case "FULL_REFUND" -> {
                offer.setStatus(FreshSubstitutionOffer.OfferStatus.CANCELLED);
                CommerceOrder order = offer.getOrder();
                refundService.initiateRefund(
                        order.getCommunity().getId(), order.getId(), "FRESH",
                        order.getBuyer().getId(), OrderRefund.RefundTrigger.SUBSTITUTION_REJECTED,
                        order.getTotalAmount(), "Resident requested full order refund on substitution rejection");
                order.setStatus(CommerceOrderStatus.REFUNDED);
                orderRepository.save(order);
            }
            default -> {
                offer.setStatus(FreshSubstitutionOffer.OfferStatus.CANCELLED);
                cancelItemAndRefund(offer);
            }
        }
        offer.setRespondedAt(Instant.now());
        return offerRepository.save(offer);
    }

    @Scheduled(fixedDelay = 60_000)
    @Transactional
    public int expirePendingOffers() {
        List<FreshSubstitutionOffer> expired = offerRepository.findByStatusAndExpiresAtBefore(
                FreshSubstitutionOffer.OfferStatus.PENDING, Instant.now());
        int count = 0;
        for (FreshSubstitutionOffer offer : expired) {
            offer.setStatus(FreshSubstitutionOffer.OfferStatus.EXPIRED);
            offer.setRespondedAt(Instant.now());
            offerRepository.save(offer);
            cancelItemAndRefund(offer);
            count++;
        }
        return count;
    }

    public List<FreshSubstitutionOffer> getPendingOffersForUser(Long userId) {
        return offerRepository.findByResidentUserIdAndStatusOrderByCreatedAtDesc(
                userId, FreshSubstitutionOffer.OfferStatus.PENDING);
    }

    private void cancelItemAndRefund(FreshSubstitutionOffer offer) {
        BigDecimal amt = BigDecimal.ZERO;
        if (offer.getFulfilmentItem() != null) {
            FreshFulfilmentItem item = offer.getFulfilmentItem();
            item.setStatus(FulfilmentItemStatus.CANCELLED);
            fulfilmentItemRepository.save(item);
            amt = item.getBilledPrice() != null ? item.getBilledPrice() : BigDecimal.ZERO;
        }
        CommerceOrder order = offer.getOrder();
        refundService.initiateRefund(
                order.getCommunity().getId(), order.getId(), "FRESH",
                order.getBuyer().getId(), OrderRefund.RefundTrigger.SUBSTITUTION_REJECTED,
                amt, "Auto-cancelled item after substitution offer: " + offer.getOfferRef());
    }
}
