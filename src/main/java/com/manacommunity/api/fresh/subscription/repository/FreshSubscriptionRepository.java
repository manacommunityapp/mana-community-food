package com.manacommunity.api.fresh.subscription.repository;

import com.manacommunity.api.fresh.subscription.model.FreshSubscription;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface FreshSubscriptionRepository extends JpaRepository<FreshSubscription, Long> {

    List<FreshSubscription> findByCommunityIdAndStatus(Long communityId, FreshSubscription.Status status);

    List<FreshSubscription> findByResidentIdAndStatus(Long residentId, FreshSubscription.Status status);

    List<FreshSubscription> findByResidentIdOrderByCreatedAtDesc(Long residentId);

    List<FreshSubscription> findByStatus(FreshSubscription.Status status);

    List<FreshSubscription> findByStatusAndEndDateIsNullOrEndDateGreaterThanEqual(
            FreshSubscription.Status status, LocalDate date);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from FreshSubscription s where s.id = :id")
    Optional<FreshSubscription> findByIdForUpdate(@Param("id") Long id);
}
