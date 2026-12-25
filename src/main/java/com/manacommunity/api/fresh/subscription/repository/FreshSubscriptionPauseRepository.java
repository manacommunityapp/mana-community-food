package com.manacommunity.api.fresh.subscription.repository;

import com.manacommunity.api.fresh.subscription.model.FreshSubscriptionPause;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;

@Repository
public interface FreshSubscriptionPauseRepository extends JpaRepository<FreshSubscriptionPause, Long> {

    @Query("SELECT p FROM FreshSubscriptionPause p WHERE p.subscription.id = :subId " +
           "AND :date BETWEEN p.pauseFrom AND p.pauseTo")
    List<FreshSubscriptionPause> findActivePausesForDate(
            @Param("subId") Long subscriptionId,
            @Param("date") LocalDate date);

    @Query("SELECT p.subscription.id FROM FreshSubscriptionPause p WHERE :date BETWEEN p.pauseFrom AND p.pauseTo")
    List<Long> findPausedSubscriptionIdsForDate(@Param("date") LocalDate date);
}
