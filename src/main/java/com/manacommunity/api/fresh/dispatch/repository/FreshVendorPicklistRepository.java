package com.manacommunity.api.fresh.dispatch.repository;

import com.manacommunity.api.fresh.dispatch.model.FreshVendorPicklist;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface FreshVendorPicklistRepository extends JpaRepository<FreshVendorPicklist, Long> {
    Optional<FreshVendorPicklist> findByVendorIdAndManifestDate(Long vendorId, LocalDate manifestDate);
    List<FreshVendorPicklist> findByManifestDateOrderByVendorIdAsc(LocalDate manifestDate);
}
