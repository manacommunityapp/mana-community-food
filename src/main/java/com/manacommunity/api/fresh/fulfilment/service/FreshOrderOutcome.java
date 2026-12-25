package com.manacommunity.api.fresh.fulfilment.service;

import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.api.commerce.core.model.CommerceOrderStatus;
import com.manacommunity.api.fresh.fulfilment.model.FreshFulfilmentGroup;
import com.manacommunity.api.fresh.fulfilment.model.FulfilmentGroupStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public final class FreshOrderOutcome {

    private FreshOrderOutcome() {}

    public static boolean isPaid(CommerceOrder order) {
        return "PAID".equalsIgnoreCase(order.getPaymentStatus());
    }

    public static BigDecimal refundFor(CommerceOrder order, FreshFulfilmentGroup failed, List<FreshFulfilmentGroup> all) {
        if (!isPaid(order)) {
            return BigDecimal.ZERO;
        }
        boolean shared = failed != null && all.stream().anyMatch(g -> !g.getId().equals(failed.getId()));
        BigDecimal amount = shared ? failed.getSubtotalAmount() : order.getTotalAmount();
        return amount == null ? BigDecimal.ZERO : amount;
    }

    public static boolean settle(CommerceOrder order, List<FreshFulfilmentGroup> groups, CommerceOrderStatus nothingArrived) {
        if (groups.isEmpty() || groups.stream().anyMatch(g -> g.getStatus() != FulfilmentGroupStatus.DELIVERED
                && g.getStatus() != FulfilmentGroupStatus.CANCELLED)) {
            return false;
        }
        long delivered = groups.stream().filter(g -> g.getStatus() == FulfilmentGroupStatus.DELIVERED).count();
        CommerceOrderStatus next = delivered == groups.size() ? CommerceOrderStatus.DELIVERED
                : delivered > 0 ? CommerceOrderStatus.PARTIAL : nothingArrived;
        if (order.getStatus() == next) {
            return false;
        }
        order.setStatus(next);
        if (delivered > 0 && order.getActualDeliveryAt() == null) {
            order.setActualDeliveryAt(LocalDateTime.now());
        }
        return true;
    }
}
