package com.manacommunity.api.fresh.dispatch.repository;

import com.manacommunity.api.fresh.dispatch.model.FreshDeliveryAttemptLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface FreshDeliveryAttemptLogRepository extends JpaRepository<FreshDeliveryAttemptLog, Long> {
    Optional<FreshDeliveryAttemptLog> findTopByOrderIdOrderByCreatedAtDesc(Long orderId);
    List<FreshDeliveryAttemptLog> findByOrderIdOrderByCreatedAtDesc(Long orderId);
    List<FreshDeliveryAttemptLog> findAllByOrderByCreatedAtDesc();
    List<FreshDeliveryAttemptLog> findByStatusAndFailedAtBefore(FreshDeliveryAttemptLog.AttemptStatus status, Instant cutoff);
}
