package com.manacommunity.api.fresh.dispatch.service;

import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.api.commerce.core.model.CommerceOrderStatus;
import com.manacommunity.api.commerce.core.repository.CommerceOrderRepository;
import com.manacommunity.api.food.entity.OrderRefund;
import com.manacommunity.api.food.service.OrderRefundService;
import com.manacommunity.api.fresh.dispatch.model.FreshDeliveryAttemptLog;
import com.manacommunity.api.fresh.dispatch.repository.FreshDeliveryAttemptLogRepository;
import com.manacommunity.api.fresh.fulfilment.model.FreshFulfilmentGroup;
import com.manacommunity.api.fresh.fulfilment.model.FreshFulfilmentItem;
import com.manacommunity.api.fresh.fulfilment.model.FulfilmentGroupStatus;
import com.manacommunity.api.fresh.fulfilment.model.FulfilmentItemStatus;
import com.manacommunity.api.fresh.fulfilment.repository.FreshFulfilmentGroupRepository;
import com.manacommunity.api.fresh.fulfilment.repository.FreshFulfilmentItemRepository;
import com.manacommunity.api.fresh.fulfilment.service.FreshOrderOutcome;
import com.manacommunity.api.fresh.security.FreshFulfilmentAccess;
import com.manacommunity.common.exception.ResourceNotFoundException;
import com.manacommunity.common.user.security.UserPrincipal;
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
public class FreshDeliveryLifecycleService {

    private static final int MIN_CALL_ATTEMPTS = 2;
    private static final int MIN_DOOR_WAIT_MINUTES = 15;

    private final CommerceOrderRepository orderRepository;
    private final FreshFulfilmentGroupRepository groupRepository;
    private final FreshFulfilmentItemRepository itemRepository;
    private final FreshDeliveryAttemptLogRepository attemptLogRepository;
    private final OrderRefundService refundService;
    private final FreshFulfilmentAccess access;

    private static final Set<CommerceOrderStatus> FINISHED = EnumSet.of(CommerceOrderStatus.DELIVERED,
            CommerceOrderStatus.COMPLETED, CommerceOrderStatus.PARTIAL, CommerceOrderStatus.CANCELLED, CommerceOrderStatus.REFUNDED);

    @Transactional
    public Map<String, Object> processPartialFulfilment(Long orderId, List<Long> unavailableFulfilmentItemIds) {
        CommerceOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Order not found: " + orderId));
        Set<Long> unavailSet = new HashSet<>(unavailableFulfilmentItemIds != null ? unavailableFulfilmentItemIds : List.of());

        List<FreshFulfilmentGroup> groups = groupRepository.findByOrderId(orderId);
        BigDecimal refundedTotal = BigDecimal.ZERO;
        int deliveredCount = 0;

        for (FreshFulfilmentGroup group : groups) {
            for (FreshFulfilmentItem item : group.getItems()) {
                if (unavailSet.contains(item.getId())) {
                    item.setStatus(FulfilmentItemStatus.OUT_OF_STOCK);
                    itemRepository.save(item);
                    BigDecimal amt = item.getBilledPrice() != null ? item.getBilledPrice() : BigDecimal.ZERO;
                    refundedTotal = refundedTotal.add(amt);
                } else if (item.getStatus() != FulfilmentItemStatus.CANCELLED
                        && item.getStatus() != FulfilmentItemStatus.OUT_OF_STOCK) {
                    item.setStatus(FulfilmentItemStatus.PACKED);
                    itemRepository.save(item);
                    deliveredCount++;
                }
            }
            group.setStatus(FulfilmentGroupStatus.DELIVERED);
            group.setDeliveredAt(Instant.now());
            groupRepository.save(group);
        }

        if (refundedTotal.compareTo(BigDecimal.ZERO) > 0) {
            refundService.initiateRefund(
                    order.getCommunity().getId(), order.getId(), "FRESH",
                    order.getBuyer().getId(), OrderRefund.RefundTrigger.OUT_OF_STOCK,
                    refundedTotal, "Partial order auto-refund for unavailable items");
        }

        order.setStatus(deliveredCount > 0 ? CommerceOrderStatus.PARTIAL : CommerceOrderStatus.REFUNDED);
        orderRepository.save(order);

        return Map.of(
                "orderId", orderId,
                "status", order.getStatus().name(),
                "deliveredItemsCount", deliveredCount,
                "refundedAmount", refundedTotal
        );
    }

    @Transactional
    public Map<String, Object> markDeliveryFailed(UserPrincipal principal, Long orderId, Long fulfilmentGroupId, boolean isPerishable,
                                                  int callAttempts, int doorWaitMinutes, String reason) {
        CommerceOrder order = requireOrder(orderId);
        if (!access.isAdminFor(principal, order)) {
            FreshFulfilmentGroup group = fulfilmentGroupId == null ? null : groupRepository.findById(fulfilmentGroupId).orElse(null);
            if (group == null || group.getOrder() == null || !orderId.equals(group.getOrder().getId())) {
                throw new AccessDeniedException("Choose the delivery that failed.");
            }
            access.requireCanManage(principal, group);
        }
        return toAttemptMap(markDeliveryFailed(orderId, fulfilmentGroupId, isPerishable, callAttempts, doorWaitMinutes, reason));
    }

    @Transactional(readOnly = true)
    public void requireAdminFor(UserPrincipal principal, Long orderId) {
        if (!access.isAdminFor(principal, requireOrder(orderId))) {
            throw new AccessDeniedException("Only an admin can close a partly delivered order.");
        }
    }

    @Transactional(readOnly = true)
    public void requireCanSeeAttempts(UserPrincipal principal, Long orderId) {
        CommerceOrder order = requireOrder(orderId);
        if (!access.isAdminFor(principal, order) && !access.isBuyer(principal, order)
                && groupRepository.findByOrderId(orderId).stream().noneMatch(g -> access.isStaffOf(principal, g))) {
            throw new AccessDeniedException("Access denied to order " + orderId);
        }
    }

    private CommerceOrder requireOrder(Long orderId) {
        return orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("CommerceOrder", orderId));
    }

    @Transactional
    public FreshDeliveryAttemptLog markDeliveryFailed(Long orderId, Long fulfilmentGroupId, boolean isPerishable,
                                                      int callAttempts, int doorWaitMinutes, String reason) {
        if (!isPerishable && (callAttempts < MIN_CALL_ATTEMPTS || doorWaitMinutes < MIN_DOOR_WAIT_MINUTES)) {
            throw new IllegalStateException(
                    "Non-perishable delivery failure requires at least 2 call attempts and 15 minutes door wait.");
        }
        CommerceOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Order not found: " + orderId));
        FreshFulfilmentGroup group = fulfilmentGroupId != null
                ? groupRepository.findById(fulfilmentGroupId).orElse(null)
                : null;
        if (FINISHED.contains(order.getStatus()) || (group != null && group.getStatus() == FulfilmentGroupStatus.DELIVERED)) {
            throw new IllegalStateException("This order is already " + order.getStatus().name().toLowerCase().replace('_', ' ') + ".");
        }
        if (group != null && (group.getStatus() == FulfilmentGroupStatus.CANCELLED
                || attemptLogRepository.findByOrderIdOrderByCreatedAtDesc(orderId).stream().anyMatch(a -> isOpenFailure(a, group)))) {
            throw new IllegalStateException("This delivery has already been reported as failed.");
        }
        List<FreshFulfilmentGroup> groups = groupRepository.findByOrderId(orderId);
        boolean onlyDelivery = group == null || groups.stream().allMatch(g -> g.getId().equals(group.getId()));
        if (onlyDelivery) {
            order.setStatus(CommerceOrderStatus.DELIVERY_FAILED);
            orderRepository.save(order);
        }

        Instant now = Instant.now();
        boolean immediateRefund = isPerishable;
        FreshDeliveryAttemptLog logEntry = FreshDeliveryAttemptLog.builder()
                .order(order)
                .fulfilmentGroup(group)
                .isPerishable(isPerishable)
                .callAttempts(callAttempts)
                .doorWaitMinutes(doorWaitMinutes)
                .status(immediateRefund
                        ? (FreshOrderOutcome.isPaid(order) ? FreshDeliveryAttemptLog.AttemptStatus.REFUNDED : FreshDeliveryAttemptLog.AttemptStatus.DELIVERY_FAILED)
                        : FreshDeliveryAttemptLog.AttemptStatus.RETRY_SCHEDULED)
                .failureReason(reason)
                .failedAt(now)
                .nextRetryAt(immediateRefund ? null : now.plusSeconds(12 * 3600L))
                .autoRefundTriggered(immediateRefund)
                .build();

        if (immediateRefund) {
            payBack(order, group, groups, OrderRefund.RefundTrigger.CANCELLED_BY_VENDOR,
                    "Perishable single-attempt failed delivery immediate refund: " + reason);
        }
        return attemptLogRepository.save(logEntry);
    }

    private static boolean isOpenFailure(FreshDeliveryAttemptLog attempt, FreshFulfilmentGroup group) {
        return attempt.getFulfilmentGroup() != null && group.getId().equals(attempt.getFulfilmentGroup().getId())
                && (attempt.getStatus() == FreshDeliveryAttemptLog.AttemptStatus.RETRY_SCHEDULED
                || attempt.getStatus() == FreshDeliveryAttemptLog.AttemptStatus.REFUNDED);
    }

    private void payBack(CommerceOrder order, FreshFulfilmentGroup group, List<FreshFulfilmentGroup> groups,
                         OrderRefund.RefundTrigger trigger, String why) {
        BigDecimal amount = FreshOrderOutcome.refundFor(order, group, groups);
        if (amount.signum() > 0) {
            refundService.initiateRefund(order.getCommunity().getId(), order.getId(), "FRESH",
                    order.getBuyer().getId(), trigger, amount, why);
        }
        if (group == null) {
            groups.forEach(g -> { if (g.getStatus() != FulfilmentGroupStatus.DELIVERED) g.setStatus(FulfilmentGroupStatus.CANCELLED); });
        } else {
            group.setStatus(FulfilmentGroupStatus.CANCELLED);
        }
        groupRepository.saveAll(groups.isEmpty() || group == null ? groups : List.of(group));
        CommerceOrderStatus nothingArrived = FreshOrderOutcome.isPaid(order) ? CommerceOrderStatus.REFUNDED : CommerceOrderStatus.CANCELLED;
        if (groups.isEmpty()) {
            order.setStatus(nothingArrived);
        } else {
            FreshOrderOutcome.settle(order, groups, nothingArrived);
        }
        orderRepository.save(order);
    }

    @Scheduled(fixedDelay = 600_000)
    @Transactional
    public int refundFailedDeliveriesAfter24Hours() {
        Instant cutoff = Instant.now().minusSeconds(24 * 3600L);
        List<FreshDeliveryAttemptLog> overdue = attemptLogRepository.findByStatusAndFailedAtBefore(
                FreshDeliveryAttemptLog.AttemptStatus.RETRY_SCHEDULED, cutoff);
        int count = 0;
        for (FreshDeliveryAttemptLog entry : overdue) {
            if (Boolean.TRUE.equals(entry.getAutoRefundTriggered())) continue;
            CommerceOrder order = entry.getOrder();
            FreshFulfilmentGroup group = entry.getFulfilmentGroup();
            entry.setAutoRefundTriggered(true);
            if (group != null && group.getStatus() == FulfilmentGroupStatus.DELIVERED) {
                entry.setStatus(FreshDeliveryAttemptLog.AttemptStatus.DELIVERED);
                attemptLogRepository.save(entry);
                continue;
            }
            payBack(order, group, groupRepository.findByOrderId(order.getId()), OrderRefund.RefundTrigger.LATE_DELIVERY,
                    "Auto-refund after 24h unresolved failed delivery");
            entry.setStatus(FreshDeliveryAttemptLog.AttemptStatus.REFUNDED);
            attemptLogRepository.save(entry);
            count++;
        }
        return count;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getAttemptsForOrder(Long orderId) {
        return attemptLogRepository.findByOrderIdOrderByCreatedAtDesc(orderId)
                .stream()
                .map(this::toAttemptMap)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getAttemptLogsFor(UserPrincipal principal) {
        return attemptLogRepository.findAllByOrderByCreatedAtDesc().stream()
                .filter(entry -> access.isAdminFor(principal, entry.getOrder()))
                .map(this::toAttemptMap)
                .toList();
    }

    private Map<String, Object> toAttemptMap(FreshDeliveryAttemptLog entry) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", entry.getId());
        m.put("orderId", entry.getOrder() != null ? entry.getOrder().getId() : null);
        m.put("orderNumber", entry.getOrder() != null ? entry.getOrder().getOrderNumber() : null);
        m.put("fulfilmentGroupId", entry.getFulfilmentGroup() != null ? entry.getFulfilmentGroup().getId() : null);
        m.put("isPerishable", entry.getIsPerishable());
        m.put("callAttempts", entry.getCallAttempts());
        m.put("doorWaitMinutes", entry.getDoorWaitMinutes());
        m.put("status", entry.getStatus() != null ? entry.getStatus().name() : null);
        m.put("failureReason", entry.getFailureReason());
        m.put("failedAt", entry.getFailedAt() != null ? entry.getFailedAt().toString() : null);
        m.put("nextRetryAt", entry.getNextRetryAt() != null ? entry.getNextRetryAt().toString() : null);
        m.put("autoRefundTriggered", entry.getAutoRefundTriggered());
        return m;
    }
}
