package com.manacommunity.api.food.repository;

import com.manacommunity.api.food.model.SubscriptionPlan;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import org.springframework.data.jpa.repository.Query;

import java.util.List;

@Repository
public interface SubscriptionPlanRepository extends JpaRepository<SubscriptionPlan, Long> {
    @Query("""
            SELECT p FROM SubscriptionPlan p WHERE p.active = true AND p.restaurantId IN (
                SELECT r.id FROM FoodRestaurant r
                WHERE r.communityId = :communityId AND r.status = 'APPROVED' AND r.active = true)
            """)
    List<SubscriptionPlan> findActiveByCommunityId(Long communityId);
    List<SubscriptionPlan> findByRestaurantIdAndActiveTrue(Long restaurantId);
}
