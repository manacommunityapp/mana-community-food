package com.manacommunity.api.food.freshkitchen.repository;

import com.manacommunity.api.food.freshkitchen.model.DailyBasketOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface DailyBasketOrderRepository extends JpaRepository<DailyBasketOrder, Long> {

    Optional<DailyBasketOrder> findByOrderNumber(String orderNumber);

    Optional<DailyBasketOrder> findByQrToken(String qrToken);

    List<DailyBasketOrder> findByBuyerIdOrderByCreatedAtDesc(Long buyerId);

    List<DailyBasketOrder> findByCommunityIdAndStatus(Long communityId, String status);
}