package com.manacommunity.api.fresh.inventory.repository;

import com.manacommunity.api.fresh.inventory.model.FreshReplenishmentSuggestion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface FreshReplenishmentSuggestionRepository extends JpaRepository<FreshReplenishmentSuggestion, Long> {
    List<FreshReplenishmentSuggestion> findByStatusOrderByCreatedAtDesc(String status);
}
