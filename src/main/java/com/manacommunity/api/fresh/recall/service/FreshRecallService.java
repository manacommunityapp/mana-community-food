package com.manacommunity.api.fresh.recall.service;

import com.manacommunity.api.exception.InvalidStateTransitionException;
import com.manacommunity.common.exception.ResourceNotFoundException;
import com.manacommunity.api.fresh.fulfilment.model.FreshFulfilmentItem;
import com.manacommunity.api.fresh.fulfilment.repository.FreshFulfilmentItemRepository;
import com.manacommunity.api.fresh.recall.dto.InitiateRecallRequest;
import com.manacommunity.api.fresh.recall.dto.ProductRecallDto;
import com.manacommunity.api.fresh.recall.dto.RecallOrderDto;
import com.manacommunity.api.fresh.recall.model.*;
import com.manacommunity.api.fresh.recall.repository.FreshProductRecallOrderRepository;
import com.manacommunity.api.fresh.recall.repository.FreshProductRecallRepository;
import com.manacommunity.api.food.freshkitchen.model.BatchStatus;
import com.manacommunity.api.food.freshkitchen.model.FoodProductionBatch;
import com.manacommunity.api.food.freshkitchen.repository.FoodProductionBatchRepository;
import com.manacommunity.common.user.model.AppUser;
import com.manacommunity.common.user.repository.AppUserRepository;
import com.manacommunity.api.vendor.commerce.model.VendorProduct;
import com.manacommunity.api.vendor.commerce.repository.VendorProductRepository;
import com.manacommunity.api.commerce.core.service.CommerceWalletService;
import com.manacommunity.common.enums.AuditAction;
import com.manacommunity.common.enums.AuditModule;
import com.manacommunity.common.outbox.DomainEventOutboxEntity;
import com.manacommunity.common.outbox.OutboxStatus;
import com.manacommunity.common.security.AuditService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class FreshRecallService {

    private final FreshProductRecallRepository recallRepository;
    private final FreshProductRecallOrderRepository recallOrderRepository;
    private final FreshFulfilmentItemRepository fulfilmentItemRepository;
    private final VendorProductRepository vendorProductRepository;
    private final FoodProductionBatchRepository batchRepository;
    private final AppUserRepository userRepository;
    private final CommerceWalletService walletService;
    private final AuditService auditService;
    private final RecallAlertService alertService;
    private final TransactionTemplate transactions;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.fresh.fulfilment.repository.FreshFulfilmentGroupRepository groupRepository;

    @Transactional
    public ProductRecallDto initiateRecall(InitiateRecallRequest req) {
        VendorProduct product = vendorProductRepository.findById(req.getVendorProductId())
                .orElseThrow(() -> new ResourceNotFoundException("VendorProduct", req.getVendorProductId()));

        FoodProductionBatch batch = null;
        Long batchId = resolveBatchId(req);
        if (batchId != null) {
            batch = batchRepository.findByIdForUpdate(batchId)
                    .orElseThrow(() -> new ResourceNotFoundException("FoodProductionBatch", batchId));
            // Guards against a mistyped number. Shared kitchen batches carry a code, not a vendor id, so they pass.
            if (product.getVendor() != null && batch.getVendorId().matches("\\d+")
                    && !batch.getVendorId().equals(String.valueOf(product.getVendor().getId()))) {
                throw new IllegalArgumentException("Batch " + batch.getBatchNumber() + " (" + batch.getProductName()
                        + ") was not made by the vendor of " + product.getName());
            }
            // A second recall would refund and alert the same buyers again.
            recallRepository.findByBatchId(batch.getId()).stream()
                    .filter(r -> r.getStatus() != RecallStatus.CANCELLED)
                    .findFirst()
                    .ifPresent(r -> {
                        throw new IllegalStateException("This batch is already recalled as " + r.getRecallReference());
                    });
            batch.setBatchStatus(BatchStatus.QUARANTINED);
            batchRepository.save(batch);
            log.warn("Batch {} automatically QUARANTINED due to product recall initiation", batch.getBatchNumber());
        }

        AppUser initiator = userRepository.findById(req.getInitiatedByUserId())
                .orElseThrow(() -> new ResourceNotFoundException("AppUser", req.getInitiatedByUserId()));

        String ref = "RCL-" + LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMM"))
                + "-" + UUID.randomUUID().toString().substring(0, 5).toUpperCase();

        FreshProductRecall recall = FreshProductRecall.builder()
                .recallReference(ref)
                .vendorProduct(product)
                .batch(batch)
                .severity(req.getSeverity())
                .reason(req.getReason())
                .detailedRootCause(req.getDetailedRootCause())
                .initiatedByUser(initiator)
                .status(RecallStatus.INITIATED)
                .build();

        FreshProductRecall savedRecall = recallRepository.save(recall);

        // Find affected fulfilment items
        List<FreshFulfilmentItem> affectedItems;
        if (batch != null) {
            affectedItems = fulfilmentItemRepository.findByBatchId(batch.getId());
        } else {
            affectedItems = Collections.emptyList();
        }

        List<FreshProductRecallOrder> recallOrders = new ArrayList<>();
        BigDecimal totalUnits = BigDecimal.ZERO;
        BigDecimal totalRefund = BigDecimal.ZERO;
        Set<Long> uniqueCustomers = new HashSet<>();

        for (FreshFulfilmentItem item : affectedItems) {
            BigDecimal qty = item.getPickedQuantity() != null ? item.getPickedQuantity() : item.getRequestedQuantity();
            BigDecimal refund = item.getBilledPrice();

            totalUnits = totalUnits.add(qty);
            totalRefund = totalRefund.add(refund);
            if (item.getFulfilmentGroup().getOrder().getBuyer() != null) {
                uniqueCustomers.add(item.getFulfilmentGroup().getOrder().getBuyer().getId());
            }

            FreshProductRecallOrder ro = FreshProductRecallOrder.builder()
                    .recall(savedRecall)
                    .order(item.getFulfilmentGroup().getOrder())
                    .customer(item.getFulfilmentGroup().getOrder().getBuyer())
                    .fulfilmentItem(item)
                    .quantity(qty)
                    .refundAmount(refund)
                    .customerNotified(false)
                    .refundProcessed(false)
                    .build();
            // Emergency In-Flight Recall Containment:
            // Immediately halt and cancel any active/in-transit group containing the recalled batch
            if (item.getFulfilmentGroup() != null) {
                var group = item.getFulfilmentGroup();
                if (group.getStatus() == com.manacommunity.api.fresh.fulfilment.model.FulfilmentGroupStatus.PICKED
                        || group.getStatus() == com.manacommunity.api.fresh.fulfilment.model.FulfilmentGroupStatus.PACKED
                        || group.getStatus() == com.manacommunity.api.fresh.fulfilment.model.FulfilmentGroupStatus.DISPATCHED
                        || group.getStatus() == com.manacommunity.api.fresh.fulfilment.model.FulfilmentGroupStatus.CREATED) {
                    log.warn("EMERGENCY RECALL HALT: Cancelling active group {} due to recall {}",
                            group.getGroupReference(), ref);
                    group.setStatus(com.manacommunity.api.fresh.fulfilment.model.FulfilmentGroupStatus.CANCELLED);
                    group.setHandoverOtp(null);
                    group.setQrCodeToken(null);
                    if (groupRepository != null) {
                        groupRepository.save(group);
                    }
                }
            }

            recallOrders.add(ro);
        }

        if (!recallOrders.isEmpty()) {
            recallOrderRepository.saveAll(recallOrders);
        }

        savedRecall.getAffectedOrders().addAll(recallOrders);
        savedRecall.setAffectedOrdersCount(recallOrders.size());
        savedRecall.setAffectedCustomersCount(uniqueCustomers.size());
        savedRecall.setTotalUnitsRecalled(totalUnits);
        savedRecall.setTotalRefundAmount(totalRefund);
        recallRepository.save(savedRecall);
        alertService.queueAlerts(savedRecall, recallOrders);

        if (auditService != null) {
            auditService.record(AuditAction.FRESH_RECALL_INITIATED, AuditModule.FRESH_COMMERCE,
                    "FreshProductRecall", ref, null, req.getSeverity() + ":" + req.getReason());
        }

        log.info("Initiated product recall {}: affected {} orders, {} customers, total refund ₹{}",
                ref, recallOrders.size(), uniqueCustomers.size(), totalRefund);

        return toDto(savedRecall);
    }

    private Long resolveBatchId(InitiateRecallRequest req) {
        if (req.getBatchNumber() == null || req.getBatchNumber().isBlank()) {
            return req.getBatchId();
        }
        String number = req.getBatchNumber().trim();
        Long id = batchRepository.findByBatchNumber(number)
                .orElseThrow(() -> new ResourceNotFoundException("No batch with the number " + number + " was found"))
                .getId();
        if (req.getBatchId() != null && !req.getBatchId().equals(id)) {
            throw new IllegalArgumentException("The batch id and batch number are for different batches");
        }
        return id;
    }

    /**
     * Refunds every buyer still owed money. Each refund commits on its own: one that fails stays unprocessed,
     * keeps the recall open and holds nobody else up. Calling this again retries only what is still owed.
     */
    public ProductRecallDto processRecallRefunds(Long recallId) {
        List<Long> owed = transactions.execute(tx -> {
            if (!recallRepository.existsById(recallId)) {
                throw new ResourceNotFoundException("FreshProductRecall", recallId);
            }
            return recallOrderRepository.findIdsAwaitingRefund(recallId);
        });

        for (Long recallOrderId : owed) {
            try {
                transactions.executeWithoutResult(tx -> refundRecallOrder(recallOrderId));
            } catch (RuntimeException ex) {
                log.error("Refund for recall order {} failed and is still owed", recallOrderId, ex);
            }
        }

        return transactions.execute(tx -> closeWhenAllRefunded(recallId));
    }

    private void refundRecallOrder(Long recallOrderId) {
        // Claiming the row and crediting the wallet commit or roll back together, so nobody is paid twice.
        if (recallOrderRepository.claimRefund(recallOrderId) == 0) {
            return;
        }
        FreshProductRecallOrder order = recallOrderRepository.findById(recallOrderId).orElseThrow();
        if (order.getRefundAmount().compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        String refundRef = "RECALL-" + order.getRecall().getRecallReference() + "-" + order.getId();
        walletService.getOrCreateWallet(order.getCustomer());
        walletService.refund(order.getCustomer(), order.getRefundAmount(), refundRef);
        order.setWalletTransactionRef("TXN-" + refundRef);
        log.info("Credited recall refund ₹{} to user {} for recall {}", order.getRefundAmount(),
                order.getCustomer().getId(), order.getRecall().getRecallReference());
    }

    private ProductRecallDto closeWhenAllRefunded(Long recallId) {
        FreshProductRecall recall = recallRepository.findById(recallId)
                .orElseThrow(() -> new ResourceNotFoundException("FreshProductRecall", recallId));
        int pending = recallOrderRepository.findIdsAwaitingRefund(recallId).size();
        if (pending > 0) {
            log.warn("Recall {} stays open: {} refunds still owed", recall.getRecallReference(), pending);
        } else if (recall.getStatus() != RecallStatus.COMPLETED) {
            String previous = recall.getStatus().name();
            recall.setStatus(RecallStatus.COMPLETED);
            auditService.record(AuditAction.FRESH_RECALL_REFUNDED, AuditModule.FRESH_COMMERCE,
                    "FreshProductRecall", recall.getRecallReference(), previous, RecallStatus.COMPLETED.name());
        }
        return toDto(recall);
    }

    @Transactional(readOnly = true)
    public List<ProductRecallDto> getAllRecalls() {
        return recallRepository.findAll().stream()
                .map(this::toDto)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public ProductRecallDto getRecallById(Long recallId) {
        FreshProductRecall recall = recallRepository.findById(recallId)
                .orElseThrow(() -> new ResourceNotFoundException("FreshProductRecall", recallId));
        return toDto(recall);
    }

    public ProductRecallDto toDto(FreshProductRecall r) {
        List<DomainEventOutboxEntity> alerts = alertService.alertsFor(r.getId());
        // The outbox knows whether the notification service really took an alert.
        Map<Long, DomainEventOutboxEntity> sent = alerts.stream()
                .filter(a -> a.getStatus() == OutboxStatus.SENT)
                .collect(Collectors.toMap(DomainEventOutboxEntity::getTargetUserId, a -> a));
        List<RecallOrderDto> orderDtos = r.getAffectedOrders() != null
                ? r.getAffectedOrders().stream().map(ro -> toOrderDto(ro, sent.get(ro.getCustomer().getId()))).collect(Collectors.toList())
                : Collections.emptyList();

        return ProductRecallDto.builder()
                .id(r.getId())
                .recallReference(r.getRecallReference())
                .batchId(r.getBatch() != null ? r.getBatch().getId() : null)
                .batchNumber(r.getBatch() != null ? r.getBatch().getBatchNumber() : null)
                .vendorProductId(r.getVendorProduct() != null ? r.getVendorProduct().getId() : null)
                .productName(r.getVendorProduct() != null ? r.getVendorProduct().getName() : null)
                .severity(r.getSeverity())
                .reason(r.getReason())
                .detailedRootCause(r.getDetailedRootCause())
                .initiatedByUserId(r.getInitiatedByUser() != null ? r.getInitiatedByUser().getId() : null)
                .initiatedByUserName(r.getInitiatedByUser() != null ? r.getInitiatedByUser().getFullName() : null)
                .initiatedAt(r.getInitiatedAt())
                .status(r.getStatus())
                .affectedOrdersCount(r.getAffectedOrdersCount())
                .affectedCustomersCount(r.getAffectedCustomersCount())
                .totalUnitsRecalled(r.getTotalUnitsRecalled())
                .totalRefundAmount(r.getTotalRefundAmount())
                .refundsPending((int) orderDtos.stream().filter(o -> !Boolean.TRUE.equals(o.getRefundProcessed())).count())
                .alertsQueued(alerts.size())
                .alertsSent(sent.size())
                .affectedOrders(orderDtos)
                .createdAt(r.getCreatedAt())
                .build();
    }

    private RecallOrderDto toOrderDto(FreshProductRecallOrder ro, DomainEventOutboxEntity sentAlert) {
        return RecallOrderDto.builder()
                .id(ro.getId())
                .recallId(ro.getRecall().getId())
                .orderId(ro.getOrder().getId())
                .orderNumber(ro.getOrder().getOrderNumber())
                .customerId(ro.getCustomer() != null ? ro.getCustomer().getId() : null)
                .customerName(ro.getCustomer() != null ? ro.getCustomer().getFullName() : null)
                .fulfilmentItemId(ro.getFulfilmentItem() != null ? ro.getFulfilmentItem().getId() : null)
                .quantity(ro.getQuantity())
                .refundAmount(ro.getRefundAmount())
                .customerNotified(sentAlert != null)
                .refundProcessed(ro.getRefundProcessed())
                .walletTransactionRef(ro.getWalletTransactionRef())
                .notificationSentAt(sentAlert != null ? sentAlert.getSentAt() : null)
                .createdAt(ro.getCreatedAt())
                .build();
    }
}
