package com.manacommunity.api.fresh.weight.repository;

import com.manacommunity.api.fresh.weight.model.FreshWeightAdjustmentLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface FreshWeightAdjustmentLogRepository extends JpaRepository<FreshWeightAdjustmentLog, Long> {

    List<FreshWeightAdjustmentLog> findByOrderId(Long orderId);

    List<FreshWeightAdjustmentLog> findByFulfilmentItemId(Long fulfilmentItemId);

    @Query("select l from FreshWeightAdjustmentLog l where l.walletTransactionRef is null and l.refundOrChargeAmount > 0 "
            + "and l.adjustmentStatus = com.manacommunity.api.fresh.weight.model.WeightAdjustmentStatus.REFUNDED_TO_WALLET order by l.id")
    List<FreshWeightAdjustmentLog> findPendingRefunds();

    /** Returns 0 when the refund was already made or none is owed, also when two requests arrive at the same moment. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update FreshWeightAdjustmentLog l set l.walletTransactionRef = concat('TXN-', l.adjustmentReference) "
            + "where l.id = :id and l.walletTransactionRef is null and l.refundOrChargeAmount > 0 "
            + "and l.adjustmentStatus = com.manacommunity.api.fresh.weight.model.WeightAdjustmentStatus.REFUNDED_TO_WALLET")
    int claimRefund(@Param("id") Long id);

    List<FreshWeightAdjustmentLog> findByCustomerId(Long customerId);

    Optional<FreshWeightAdjustmentLog> findByAdjustmentReference(String adjustmentReference);
}
