package com.manacommunity.api.food.service;

import com.manacommunity.api.food.entity.OrderRefund;
import com.manacommunity.api.food.entity.OrderRefund.RefundStatus;
import com.manacommunity.api.food.entity.OrderRefund.RefundTrigger;
import com.manacommunity.api.food.repository.OrderRefundRepository;
import com.manacommunity.api.commerce.core.repository.CommerceWalletRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Service
@RequiredArgsConstructor
public class OrderRefundService {

    private static final BigDecimal AUTO_APPROVE_LIMIT = new BigDecimal("500.00");
    private static final BigDecimal INSTANT_WALLET_THRESHOLD = new BigDecimal("200.00");

    private final OrderRefundRepository refundRepo;

    @Autowired(required = false)
    private CommerceWalletRepository walletRepository;

    @Transactional
    public OrderRefund initiateRefund(Long communityId, Long orderId, String orderType,
            Long userId, RefundTrigger trigger, BigDecimal amount, String itemDetails) {
        return initiateRefund(communityId, orderId, orderType, userId, trigger, amount, itemDetails, null);
    }

    @Transactional
    public OrderRefund initiateRefund(Long communityId, Long orderId, String orderType,
            Long userId, RefundTrigger trigger, BigDecimal amount, String itemDetails, String photoEvidenceUrl) {
        if (trigger == RefundTrigger.QUALITY_ISSUE && (photoEvidenceUrl == null || photoEvidenceUrl.isBlank())) {
            throw new IllegalArgumentException("Photo evidence URL is required for quality issue refunds.");
        }
        boolean instantWallet = amount != null && amount.compareTo(INSTANT_WALLET_THRESHOLD) < 0;
        String channel = instantWallet ? "WALLET_INSTANT" : "BANK_TRANSFER_3_5_DAYS";
        int slaDays = instantWallet ? 0 : 4;

        OrderRefund refund = OrderRefund.builder()
            .communityId(communityId).orderId(orderId).orderType(orderType)
            .userId(userId).triggerType(trigger).amount(amount).itemDetails(itemDetails)
            .photoEvidenceUrl(photoEvidenceUrl)
            .refundChannel(channel)
            .slaDays(slaDays)
            .status(RefundStatus.INITIATED).autoApproved(false).createdAt(Instant.now()).build();
        if (instantWallet || ((trigger == RefundTrigger.OUT_OF_STOCK || trigger == RefundTrigger.SUBSTITUTION_REJECTED)
                && amount != null && amount.compareTo(AUTO_APPROVE_LIMIT) <= 0)) {
            refund.setAutoApproved(true);
            refund.setStatus(instantWallet ? RefundStatus.PROCESSED : RefundStatus.APPROVED);
            refund.setReviewedAt(Instant.now());
            if (instantWallet) {
                refund.setProcessedAt(Instant.now());
                creditWalletIfPresent(userId, communityId, amount);
            }
        }
        return refundRepo.save(refund);
    }

    private void creditWalletIfPresent(Long userId, Long communityId, BigDecimal amount) {
        if (walletRepository == null || userId == null || communityId == null || amount == null) return;
        try {
            walletRepository.findByUserIdAndCommunityId(userId, communityId).ifPresent(w -> {
                w.setBalance(w.getBalance().add(amount));
                walletRepository.save(w);
            });
        } catch (Exception ignored) {}
    }

    @Transactional
    public OrderRefund processRefund(Long refundId, Long adminId, boolean approve, String notes) {
        OrderRefund refund = refundRepo.findById(refundId).orElseThrow();
        refund.setReviewedBy(adminId);
        refund.setReviewedAt(Instant.now());
        refund.setNotes(notes);
        refund.setStatus(approve ? RefundStatus.APPROVED : RefundStatus.REJECTED);
        if (approve) refund.setProcessedAt(Instant.now());
        return refundRepo.save(refund);
    }

    public List<OrderRefund> getPending(Long communityId) {
        return refundRepo.findByCommunityIdAndStatus(communityId, RefundStatus.INITIATED);
    }
}
