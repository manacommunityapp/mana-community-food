package com.manacommunity.api.fresh.vendor.repository;

import com.manacommunity.api.fresh.vendor.model.FreshVendorServiceZone;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FreshVendorServiceZoneRepository extends JpaRepository<FreshVendorServiceZone, Long> {
    List<FreshVendorServiceZone> findByVendorIdAndIsActiveTrue(Long vendorId);
    List<FreshVendorServiceZone> findByServiceZoneIdAndIsActiveTrue(Long serviceZoneId);
    Optional<FreshVendorServiceZone> findByVendorIdAndServiceZoneId(Long vendorId, Long serviceZoneId);
}
