package com.manacommunity.api.fresh.weight.service;

import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.api.exception.InvalidStateTransitionException;
import com.manacommunity.common.exception.ResourceNotFoundException;
import com.manacommunity.api.fresh.fulfilment.model.FreshFulfilmentItem;
import com.manacommunity.api.fresh.fulfilment.model.FulfilmentGroupStatus;
import com.manacommunity.api.fresh.fulfilment.repository.FreshFulfilmentItemRepository;
import com.manacommunity.api.fresh.weight.dto.RecordWeightRequest;
import com.manacommunity.api.fresh.weight.dto.WeightAdjustmentDto;
import com.manacommunity.api.fresh.weight.model.FreshWeightAdjustmentLog;
import com.manacommunity.api.fresh.weight.model.WeightAdjustmentStatus;
import com.manacommunity.api.fresh.weight.repository.FreshWeightAdjustmentLogRepository;
import com.manacommunity.common.user.model.AppUser;
import com.manacommunity.common.user.repository.AppUserRepository;
import com.manacommunity.api.commerce.core.service.CommerceWalletService;
import com.manacommunity.common.enums.AuditAction;
import com.manacommunity.common.enums.AuditModule;
import com.manacommunity.common.security.AuditService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class FreshWeightAdjustmentService {

    private final FreshFulfilmentItemRepository itemRepository;
    private final FreshWeightAdjustmentLogRepository weightLogRepository;
    private final AppUserRepository userRepository;
    private final CommerceWalletService walletService;
    private final AuditService auditService;
    private final TransactionTemplate transactions;

    private static final BigDecimal DEFAULT_MAX_TOLERANCE_PCT = new BigDecimal("15.00");

    /**
     * Records the weight first and refunds second, each in its own transaction. A failed refund does not lose
     * the weight: it stays visible as pending and can be retried.
     */
    public WeightAdjustmentDto recordActualWeight(RecordWeightRequest req) {
        WeightAdjustmentDto recorded = transactions.execute(tx -> recordWeight(req));
        if (!Boolean.TRUE.equals(recorded.getIsRefundPending())) {
            return recorded;
        }
        try {
            return retryRefund(recorded.getId());
        } catch (RuntimeException ex) {
            log.error("Refund for weight adjustment {} failed and is still owed", recorded.getAdjustmentReference(), ex);
            return recorded;
        }
    }

    /** Credits a refund that is still owed; does nothing when it was already paid. */
    public WeightAdjustmentDto retryRefund(Long adjustmentId) {
        return transactions.execute(tx -> {
            // Claiming the row and crediting the wallet commit or roll back together, so nobody is paid twice.
            boolean claimed = weightLogRepository.claimRefund(adjustmentId) > 0;
            FreshWeightAdjustmentLog entry = weightLogRepository.findById(adjustmentId)
                    .orElseThrow(() -> new ResourceNotFoundException("FreshWeightAdjustmentLog", adjustmentId));
            if (claimed) {
                walletService.getOrCreateWallet(entry.getCustomer());
                walletService.refund(entry.getCustomer(), entry.getRefundOrChargeAmount(), entry.getAdjustmentReference());
                log.info("Credited wallet ₹{} to user {} for weight adjustment {}", entry.getRefundOrChargeAmount(),
                        entry.getCustomer().getId(), entry.getAdjustmentReference());
            }
            return toDto(entry);
        });
    }

    @Transactional(readOnly = true)
    public List<WeightAdjustmentDto> getPendingRefunds() {
        return weightLogRepository.findPendingRefunds().stream()
                .map(this::toDto)
                .collect(Collectors.toList());
    }

    private WeightAdjustmentDto recordWeight(RecordWeightRequest req) {
        FreshFulfilmentItem item = itemRepository.findById(req.getFulfilmentItemId())
                .orElseThrow(() -> new ResourceNotFoundException("FreshFulfilmentItem", req.getFulfilmentItemId()));

        FulfilmentGroupStatus groupStatus = item.getFulfilmentGroup() != null ? item.getFulfilmentGroup().getStatus() : null;
        if (groupStatus == FulfilmentGroupStatus.DELIVERED || groupStatus == FulfilmentGroupStatus.CANCELLED) {
            throw new InvalidStateTransitionException("FreshFulfilmentItem", groupStatus.name(), "WEIGHT_ADJUSTED");
        }

        // Each adjustment moves the buyer's money and scales the already adjusted price, so it happens once.
        boolean alreadySettled = weightLogRepository.findByFulfilmentItemId(item.getId()).stream()
                .anyMatch(l -> l.getAdjustmentStatus() == WeightAdjustmentStatus.CHARGED_TO_WALLET
                        || l.getAdjustmentStatus() == WeightAdjustmentStatus.REFUNDED_TO_WALLET);
        if (alreadySettled) {
            throw new IllegalStateException("The weight of this item has already been settled");
        }

        CommerceOrder order = item.getFulfilmentGroup().getOrder();
        AppUser customer = order.getBuyer();
        AppUser weighedBy = req.getWeighedByUserId() != null
                ? userRepository.findById(req.getWeighedByUserId()).orElse(null)
                : null;

        BigDecimal requestedG = resolveRequestedWeightG(item);
        BigDecimal actualG = req.getActualWeightG();
        BigDecimal diffG = actualG.subtract(requestedG);

        BigDecimal diffPct = BigDecimal.ZERO;
        if (requestedG.compareTo(BigDecimal.ZERO) > 0) {
            diffPct = diffG.divide(requestedG, 4, RoundingMode.HALF_UP)
                    .multiply(BigDecimal.valueOf(100))
                    .setScale(2, RoundingMode.HALF_UP);
        }

        BigDecimal originalAmount = item.getBilledPrice();
        BigDecimal priceRatio = requestedG.compareTo(BigDecimal.ZERO) > 0
                ? actualG.divide(requestedG, 4, RoundingMode.HALF_UP)
                : BigDecimal.ONE;

        BigDecimal adjustedAmount = originalAmount.multiply(priceRatio).setScale(2, RoundingMode.HALF_UP);
        BigDecimal refundOrCharge = adjustedAmount.subtract(originalAmount).abs();

        WeightAdjustmentStatus status;
        if (diffPct.abs().compareTo(DEFAULT_MAX_TOLERANCE_PCT) > 0) {
            status = WeightAdjustmentStatus.PENDING_CUSTOMER_APPROVAL;
            log.warn("Item {} weight deviation {}% exceeds tolerance limit {}%",
                    item.getId(), diffPct, DEFAULT_MAX_TOLERANCE_PCT);
        } else if (diffG.compareTo(BigDecimal.ZERO) < 0) {
            status = WeightAdjustmentStatus.REFUNDED_TO_WALLET;
        } else if (diffG.compareTo(BigDecimal.ZERO) > 0) {
            status = WeightAdjustmentStatus.CHARGED_TO_WALLET;
        } else {
            status = WeightAdjustmentStatus.AUTO_ADJUSTED;
        }

        item.setIsWeightAdjusted(true);
        if ("KG".equalsIgnoreCase(item.getUnitOfMeasure())) {
            item.setPickedQuantity(actualG.divide(BigDecimal.valueOf(1000), 3, RoundingMode.HALF_UP));
        } else {
            item.setPickedQuantity(actualG);
        }

        if (status != WeightAdjustmentStatus.PENDING_CUSTOMER_APPROVAL) {
            item.setBilledPrice(adjustedAmount);
        }
        itemRepository.save(item);

        String ref = "WADJ-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String walletTxnRef = null;
        boolean isSurchargePending = false;
        BigDecimal pendingSurcharge = BigDecimal.ZERO;

        if (status == WeightAdjustmentStatus.CHARGED_TO_WALLET && customer != null && refundOrCharge.compareTo(BigDecimal.ZERO) > 0 && walletService != null) {
            try {
                walletService.getOrCreateWallet(customer);
                String prodName = item.getVendorProduct() != null ? item.getVendorProduct().getName() : ("Item #" + item.getId());
                walletService.debit(customer, refundOrCharge, ref, "Weight variation adjustment: " + prodName);
                walletTxnRef = "TXN-" + ref;
                log.info("Debited wallet ₹{} from user {} for overweight item {}", refundOrCharge, customer.getId(), item.getId());
            } catch (Exception ex) {
                log.warn("Wallet debit failed for weight adjustment {} (insufficient funds): {}. Flagging pending surcharge.", ref, ex.getMessage());
                isSurchargePending = true;
                pendingSurcharge = refundOrCharge;
            }
        }

        FreshWeightAdjustmentLog logEntry = FreshWeightAdjustmentLog.builder()
                .adjustmentReference(ref)
                .fulfilmentItem(item)
                .order(order)
                .customer(customer)
                .requestedWeightG(requestedG)
                .actualWeightG(actualG)
                .weightDifferenceG(diffG)
                .weightDifferencePct(diffPct)
                .maxTolerancePct(DEFAULT_MAX_TOLERANCE_PCT)
                .originalAmount(originalAmount)
                .adjustedAmount(adjustedAmount)
                .refundOrChargeAmount(refundOrCharge)
                .adjustmentStatus(status)
                .reason(req.getReason())
                .weighedByUser(weighedBy)
                .walletTransactionRef(walletTxnRef)
                .isSurchargePending(isSurchargePending)
                .pendingSurchargeAmount(pendingSurcharge)
                .build();

        FreshWeightAdjustmentLog saved = weightLogRepository.save(logEntry);
        if (auditService != null) {
            auditService.record(AuditAction.FRESH_WEIGHT_ADJUSTED, AuditModule.FRESH_COMMERCE,
                    "FreshWeightAdjustmentLog", ref, originalAmount.toString(), adjustedAmount.toString());
        }

        log.info("Recorded weight adjustment {} for item {}: {}g -> {}g (Diff: {}%, Status: {}, WalletTxn: {})",
                ref, item.getId(), requestedG, actualG, diffPct, status, walletTxnRef);

        return toDto(saved);
    }

    @Transactional(readOnly = true)
    public List<WeightAdjustmentDto> getAdjustmentsByOrder(Long orderId) {
        return weightLogRepository.findByOrderId(orderId).stream()
                .map(this::toDto)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<WeightAdjustmentDto> getAdjustmentsByItem(Long itemId) {
        return weightLogRepository.findByFulfilmentItemId(itemId).stream()
                .map(this::toDto)
                .collect(Collectors.toList());
    }

    private BigDecimal resolveRequestedWeightG(FreshFulfilmentItem item) {
        if ("KG".equalsIgnoreCase(item.getUnitOfMeasure())) {
            return item.getRequestedQuantity().multiply(BigDecimal.valueOf(1000));
        }
        return item.getRequestedQuantity();
    }

    public WeightAdjustmentDto toDto(FreshWeightAdjustmentLog entry) {
        return WeightAdjustmentDto.builder()
                .id(entry.getId())
                .adjustmentReference(entry.getAdjustmentReference())
                .fulfilmentItemId(entry.getFulfilmentItem().getId())
                .orderId(entry.getOrder().getId())
                .orderNumber(entry.getOrder().getOrderNumber())
                .customerId(entry.getCustomer() != null ? entry.getCustomer().getId() : null)
                .customerName(entry.getCustomer() != null ? entry.getCustomer().getFullName() : null)
                .requestedWeightG(entry.getRequestedWeightG())
                .actualWeightG(entry.getActualWeightG())
                .weightDifferenceG(entry.getWeightDifferenceG())
                .weightDifferencePct(entry.getWeightDifferencePct())
                .maxTolerancePct(entry.getMaxTolerancePct())
                .originalAmount(entry.getOriginalAmount())
                .adjustedAmount(entry.getAdjustedAmount())
                .refundOrChargeAmount(entry.getRefundOrChargeAmount())
                .adjustmentStatus(entry.getAdjustmentStatus())
                .reason(entry.getReason())
                .walletTransactionRef(entry.getWalletTransactionRef())
                .isRefundPending(entry.getAdjustmentStatus() == WeightAdjustmentStatus.REFUNDED_TO_WALLET
                        && entry.getWalletTransactionRef() == null
                        && entry.getRefundOrChargeAmount().compareTo(BigDecimal.ZERO) > 0)
                .isSurchargePending(entry.getIsSurchargePending())
                .pendingSurchargeAmount(entry.getPendingSurchargeAmount())
                .weighedAt(entry.getWeighedAt())
                .build();
    }
}
