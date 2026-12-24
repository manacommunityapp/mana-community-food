package com.manacommunity.api.fresh.recall.repository;

import com.manacommunity.api.fresh.recall.model.FreshProductRecallOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public interface FreshProductRecallOrderRepository extends JpaRepository<FreshProductRecallOrder, Long> {

    List<FreshProductRecallOrder> findByRecallId(Long recallId);

    @Query("select o.id from FreshProductRecallOrder o where o.recall.id = :recallId and o.refundProcessed = false order by o.id")
    List<Long> findIdsAwaitingRefund(@Param("recallId") Long recallId);

    /** Returns 0 when the refund was already made, also when two requests arrive at the same moment. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update FreshProductRecallOrder o set o.refundProcessed = true, o.customerNotified = true, "
            + "o.notificationSentAt = :now where o.id = :id and o.refundProcessed = false")
    int claimRefund(@Param("id") Long id, @Param("now") Instant now);

    List<FreshProductRecallOrder> findByCustomerId(Long customerId);

    List<FreshProductRecallOrder> findByOrderId(Long orderId);
}
