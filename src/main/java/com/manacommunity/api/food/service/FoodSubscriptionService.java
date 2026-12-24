package com.manacommunity.api.food.service;

import com.manacommunity.common.exception.ResourceNotFoundException;
import com.manacommunity.common.exception.UnauthorizedActionException;
import com.manacommunity.api.food.model.FoodSubscription;
import com.manacommunity.api.food.model.SubscriptionPlan;
import com.manacommunity.api.food.repository.FoodSubscriptionRepository;
import com.manacommunity.api.food.repository.SubscriptionPlanRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class FoodSubscriptionService {

    private final SubscriptionPlanRepository planRepository;
    private final FoodSubscriptionRepository subscriptionRepository;

    public List<SubscriptionPlan> getPlans(Long restaurantId) {
        return planRepository.findByRestaurantIdAndActiveTrue(restaurantId);
    }

    public List<SubscriptionPlan> getCommunityPlans(Long communityId) {
        return planRepository.findActiveByCommunityId(communityId);
    }

    public SubscriptionPlan getPlanById(Long id) {
        return planRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Subscription plan not found with id: " + id));
    }

    @Transactional
    public SubscriptionPlan createPlan(SubscriptionPlan plan) {
        plan.setId(null);
        return planRepository.save(plan);
    }

    @Transactional
    public FoodSubscription subscribe(Long userId, Long planId) {
        SubscriptionPlan plan = getPlanById(planId);
        if (!Boolean.TRUE.equals(plan.getActive())) {
            throw new IllegalStateException("This plan is no longer offered");
        }
        FoodSubscription subscription = FoodSubscription.builder()
                .userId(userId)
                .planId(plan.getId())
                .status("ACTIVE")
                .build();
        return subscriptionRepository.save(subscription);
    }

    public List<FoodSubscription> getMySubscriptions(Long userId) {
        return subscriptionRepository.findByUserId(userId);
    }

    @Transactional
    public FoodSubscription updateSubscriptionStatus(Long userId, Long id, String status) {
        FoodSubscription subscription = subscriptionRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Subscription not found with id: " + id));
        if (!userId.equals(subscription.getUserId())) {
            throw new UnauthorizedActionException("Access denied: this is not your subscription");
        }
        if ("CANCELLED".equals(subscription.getStatus()) && !"CANCELLED".equals(status)) {
            throw new IllegalStateException("A cancelled subscription cannot be changed");
        }
        subscription.setStatus(status);
        return subscriptionRepository.save(subscription);
    }
}

