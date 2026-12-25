package com.manacommunity.api.fresh.catalog.service;

import com.manacommunity.api.fresh.catalog.model.FreshProductCatalogProfile;
import com.manacommunity.api.fresh.catalog.repository.FreshProductCatalogProfileRepository;
import com.manacommunity.api.fresh.entity.FreshProduct;
import com.manacommunity.api.fresh.repository.FreshProductRepository;
import com.manacommunity.api.vendor.commerce.model.VendorProduct;
import com.manacommunity.api.vendor.commerce.repository.VendorProductRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class FreshCatalogExpiryScheduler {

    private final FreshProductRepository freshProductRepository;
    private final FreshProductCatalogProfileRepository catalogProfileRepository;
    private final VendorProductRepository vendorProductRepository;

    @Scheduled(fixedDelay = 300_000)
    @Transactional
    public int autoDelistExpiredFreshItems() {
        int delistedCount = 0;

        List<FreshProduct> expiredProducts = freshProductRepository.findByExpiryAtBeforeAndAutoDelistedFalse(OffsetDateTime.now());
        for (FreshProduct product : expiredProducts) {
            product.setActive(false);
            product.setAutoDelisted(true);
            freshProductRepository.save(product);
            delistedCount++;
        }

        List<FreshProductCatalogProfile> expiredProfiles = catalogProfileRepository.findByExpiryAtBeforeAndAutoDelistedFalse(Instant.now());
        for (FreshProductCatalogProfile profile : expiredProfiles) {
            profile.setAutoDelisted(true);
            catalogProfileRepository.save(profile);
            VendorProduct vp = profile.getVendorProduct();
            if (vp != null && !"EXPIRED".equalsIgnoreCase(vp.getStatus())) {
                vp.setStatus("EXPIRED");
                vendorProductRepository.save(vp);
            }
            delistedCount++;
        }

        if (delistedCount > 0) {
            log.info("[FreshCatalogExpiry] Auto-delisted {} expired fresh catalog items", delistedCount);
        }
        return delistedCount;
    }
}
