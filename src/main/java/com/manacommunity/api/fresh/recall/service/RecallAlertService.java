package com.manacommunity.api.fresh.recall.service;

import com.manacommunity.api.food.freshkitchen.model.DailyBasketOrder;
import com.manacommunity.api.food.freshkitchen.model.FoodProductionBatch;
import com.manacommunity.api.food.freshkitchen.repository.DailyBasketOrderRepository;
import com.manacommunity.api.fresh.fulfilment.model.FreshFulfilmentItem;
import com.manacommunity.api.fresh.fulfilment.repository.FreshFulfilmentItemRepository;
import com.manacommunity.api.fresh.recall.model.FreshProductRecall;
import com.manacommunity.api.fresh.recall.model.FreshProductRecallOrder;
import com.manacommunity.api.fresh.recall.model.RecallSeverity;
import com.manacommunity.api.fresh.recall.repository.RecallAlertRepository;
import com.manacommunity.common.event.DomainEventMessage;
import com.manacommunity.common.outbox.DomainEventOutboxEntity;
import com.manacommunity.common.outbox.DomainEventOutboxService;
import com.manacommunity.common.user.model.AppUser;
import com.manacommunity.common.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Warns buyers about a recalled product. Buyers whose items are recorded as coming from the batch are told about
 * their refund. Buyers who only may have received it are warned as well, because staying silent is the worse
 * mistake, but a refund is not promised to them.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RecallAlertService {

    private static final String EVENT_TYPE = "FRESH_PRODUCT_RECALLED";
    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
    /** Attempts back off to one an hour, so this rides out an outage of about two days. */
    private static final int MAX_ATTEMPTS = 50;

    private final FreshFulfilmentItemRepository fulfilmentItemRepository;
    private final DailyBasketOrderRepository basketOrderRepository;
    private final AppUserRepository userRepository;
    private final DomainEventOutboxService outbox;
    private final RecallAlertRepository alertRepository;

    @Value("${app.food.recall-lookback-days:30}")
    private int lookbackDays = 30;

    /** Queues one alert per buyer in the caller's transaction, so a recall is never saved without its alerts. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void queueAlerts(FreshProductRecall recall, List<FreshProductRecallOrder> confirmed) {
        Map<Long, BigDecimal> refunds = new LinkedHashMap<>();
        Map<Long, Long> communityByBuyer = new LinkedHashMap<>();
        for (FreshProductRecallOrder order : confirmed) {
            Long buyerId = order.getCustomer().getId();
            refunds.merge(buyerId, order.getRefundAmount(), BigDecimal::add);
            communityByBuyer.putIfAbsent(buyerId, order.getOrder().getCommunity().getId());
        }
        addPossibleBuyers(recall, communityByBuyer);

        for (AppUser buyer : userRepository.findAllById(communityByBuyer.keySet())) {
            outbox.enqueue(alert(recall, buyer, communityByBuyer.get(buyer.getId()), refunds.get(buyer.getId())), MAX_ATTEMPTS);
        }
        log.warn("Recall {}: queued alerts for {} buyers, {} of them confirmed", recall.getRecallReference(),
                communityByBuyer.size(), refunds.size());
    }

    @Transactional(readOnly = true)
    public List<DomainEventOutboxEntity> alertsFor(Long recallId) {
        return alertRepository.findByEventTypeAndEntityId(EVENT_TYPE, String.valueOf(recallId));
    }

    private void addPossibleBuyers(FreshProductRecall recall, Map<Long, Long> communityByBuyer) {
        FoodProductionBatch batch = recall.getBatch();
        Instant now = Instant.now();
        Instant producedAt = batch != null ? batch.getProductionDate().atStartOfDay(INDIA).toInstant() : Instant.EPOCH;
        // Orders can be placed before the batch is made, so the window opens earlier than the production date.
        Instant orderedFrom = (batch != null ? producedAt : now).minus(lookbackDays, ChronoUnit.DAYS);
        Instant orderedTo = batch != null ? batch.getExpiryDateTime().atZone(INDIA).toInstant() : now;

        for (FreshFulfilmentItem item : fulfilmentItemRepository.findPossiblyAffected(
                recall.getVendorProduct().getId(), batch == null, orderedFrom, orderedTo, producedAt)) {
            var order = item.getFulfilmentGroup().getOrder();
            communityByBuyer.putIfAbsent(order.getBuyer().getId(), order.getCommunity().getId());
        }
        if (batch != null) {
            for (DailyBasketOrder order : basketOrderRepository.findWithProductDeliveredBetween(
                    batch.getProductId(), batch.getProductionDate(), batch.getExpiryDateTime().toLocalDate())) {
                communityByBuyer.putIfAbsent(order.getBuyerId(), order.getCommunityId());
            }
        }
    }

    private DomainEventMessage alert(FreshProductRecall recall, AppUser buyer, Long communityId, BigDecimal refund) {
        String product = recall.getVendorProduct().getName();
        String batch = recall.getBatch() != null ? " from batch " + recall.getBatch().getBatchNumber() : "";
        StringBuilder text = new StringBuilder();
        if (refund != null) {
            text.append("Do not eat the ").append(product).append(" you received").append(batch).append('.');
        } else {
            text.append("You may have received ").append(product).append(batch)
                    .append(", which has been recalled. Do not eat it unless you are sure yours is not affected.");
        }
        text.append(" Reason: ").append(recall.getReason());
        if (refund != null && refund.signum() > 0) {
            text.append(". Rs ").append(refund.toPlainString()).append(" will be refunded to your wallet");
        }

        DomainEventMessage message = DomainEventMessage.create(EVENT_TYPE, communityId, buyer.getId(), "FRESH_RECALL",
                String.valueOf(recall.getId()), "Food safety recall: " + product, text.toString(), "mana-community-food");
        message.setEventId("RECALL-" + recall.getRecallReference() + "-" + buyer.getId());
        message.setActionUrl("/orders");
        // URGENT goes out whatever the buyer's notification settings, and also by SMS when a phone number is given.
        if (recall.getSeverity() == RecallSeverity.MINOR) {
            message.setPriority("HIGH");
        } else {
            message.setPriority("URGENT");
            if (buyer.getPhone() != null && !buyer.getPhone().isBlank()) {
                message.setMetadata(Map.of("phone", buyer.getPhone()));
            }
        }
        return message;
    }
}
