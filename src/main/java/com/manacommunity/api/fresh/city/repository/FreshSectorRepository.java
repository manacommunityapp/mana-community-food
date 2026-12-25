package com.manacommunity.api.fresh.city.repository;

import com.manacommunity.api.fresh.city.model.FreshSector;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FreshSectorRepository extends JpaRepository<FreshSector, Long> {
    List<FreshSector> findByZoneIdAndIsActiveTrue(Long zoneId);
    List<FreshSector> findByCityIdAndIsActiveTrue(Long cityId);
    Optional<FreshSector> findByZoneIdAndCode(Long zoneId, String code);
}
