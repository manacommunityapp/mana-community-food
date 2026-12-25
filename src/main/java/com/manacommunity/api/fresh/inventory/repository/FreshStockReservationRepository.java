package com.manacommunity.api.fresh.inventory.repository;

import com.manacommunity.api.fresh.inventory.model.FreshStockReservation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface FreshStockReservationRepository extends JpaRepository<FreshStockReservation, Long> {
    Optional<FreshStockReservation> findByReservationToken(String reservationToken);
    List<FreshStockReservation> findByOrderIdAndStatus(Long orderId, FreshStockReservation.Status status);
    List<FreshStockReservation> findByStatusAndExpiresAtBefore(FreshStockReservation.Status status, Instant before);
}
