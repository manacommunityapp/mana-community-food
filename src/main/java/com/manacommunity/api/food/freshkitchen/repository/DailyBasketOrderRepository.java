package com.manacommunity.api.food.freshkitchen.repository;

import com.manacommunity.api.food.freshkitchen.model.DailyBasketOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface DailyBasketOrderRepository extends JpaRepository<DailyBasketOrder, Long> {

    Optional<DailyBasketOrder> findByOrderNumber(String orderNumber);

    Optional<DailyBasketOrder> findByQrToken(String qrToken);

    List<DailyBasketOrder> findByBuyerIdOrderByCreatedAtDesc(Long buyerId);

    List<DailyBasketOrder> findByCommunityIdAndStatus(Long communityId, String status);

    @Query("select distinct o from DailyBasketOrder o join o.items i where i.productId = :productId "
            + "and o.status <> 'CANCELLED' and o.estimatedDeliveryDate between :from and :to")
    List<DailyBasketOrder> findWithProductDeliveredBetween(@Param("productId") String productId,
                                                           @Param("from") LocalDate from, @Param("to") LocalDate to);
}