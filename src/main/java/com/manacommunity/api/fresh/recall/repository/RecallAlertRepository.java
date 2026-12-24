package com.manacommunity.api.fresh.recall.repository;

import com.manacommunity.common.outbox.DomainEventOutboxEntity;
import org.springframework.data.repository.Repository;

import java.util.List;

/** Read-only view of the recall alerts waiting in, or sent from, the shared outbox. */
public interface RecallAlertRepository extends Repository<DomainEventOutboxEntity, Long> {

    List<DomainEventOutboxEntity> findByEventTypeAndEntityId(String eventType, String entityId);
}
