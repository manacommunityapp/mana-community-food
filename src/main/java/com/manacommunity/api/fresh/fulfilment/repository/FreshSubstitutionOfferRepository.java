package com.manacommunity.api.fresh.fulfilment.repository;

import com.manacommunity.api.fresh.fulfilment.model.FreshSubstitutionOffer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface FreshSubstitutionOfferRepository extends JpaRepository<FreshSubstitutionOffer, Long> {
    Optional<FreshSubstitutionOffer> findByOfferRef(String offerRef);
    List<FreshSubstitutionOffer> findByResidentUserIdAndStatusOrderByCreatedAtDesc(Long userId, FreshSubstitutionOffer.OfferStatus status);
    List<FreshSubstitutionOffer> findByOrderIdOrderByCreatedAtDesc(Long orderId);
    List<FreshSubstitutionOffer> findByStatusAndExpiresAtBefore(FreshSubstitutionOffer.OfferStatus status, Instant cutoff);
}
