package com.manacommunity.api.fresh.vendor.service;

import com.manacommunity.api.fresh.catalog.model.*;
import com.manacommunity.api.fresh.catalog.repository.FreshProductCatalogProfileRepository;
import com.manacommunity.api.fresh.catalog.repository.FreshProductPricingRepository;
import com.manacommunity.api.fresh.vendor.model.FreshVendorCapabilityType;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.vendor.commerce.model.*;
import com.manacommunity.api.vendor.commerce.repository.*;
import com.manacommunity.api.vendor.entity.VmsVendor;
import com.manacommunity.api.vendor.repository.VmsVendorRepository;
import com.manacommunity.common.model.Community;
import com.manacommunity.common.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
@Slf4j
public class FreshCatalogOnboardingService {

    private static final Pattern WHATSAPP_LISTING_PATTERN = Pattern.compile(
            "([A-Za-z][A-Za-z0-9 &/\\-]{1,60}?)\\s*(?:₹|Rs\\.?|INR)?\\s*(\\d+(?:\\.\\d{1,2})?)\\s*(?:/\\s*(kg|g|L|pack|pc|piece|dozen))?(?:\\s+(\\d+)\\s*(?:qty|kg|packs|units)?)?",
            Pattern.CASE_INSENSITIVE
    );

    private final VmsVendorRepository vendorRepository;
    private final VmsVendorCommerceProfileRepository commerceProfileRepository;
    private final VendorProductRepository vendorProductRepository;
    private final VendorProductVariantRepository variantRepository;
    private final VendorProductInventoryRepository inventoryRepository;
    private final FreshProductCatalogProfileRepository catalogProfileRepository;
    private final FreshProductPricingRepository pricingRepository;
    private final CommunityRepository communityRepository;

    @Transactional
    public VmsVendorCommerceProfile saveVendorBankDetails(Long vendorId, String accountNumber, String ifsc,
                                                          String accountHolder, String bankName) {
        VmsVendor vendor = vendorRepository.findById(vendorId)
                .orElseThrow(() -> new IllegalArgumentException("Vendor not found: " + vendorId));
        VmsVendorCommerceProfile profile = commerceProfileRepository.findByVendorId(vendorId)
                .orElseGet(() -> VmsVendorCommerceProfile.builder().vendor(vendor).build());
        profile.setBankAccountNumber(accountNumber);
        profile.setBankIfsc(ifsc);
        profile.setBankAccountHolder(accountHolder);
        profile.setBankName(bankName);
        return commerceProfileRepository.save(profile);
    }

    @Transactional
    public List<Map<String, Object>> importCatalogCsv(Long vendorId, Long communityId, String csvContent, AppUser actor) {
        VmsVendor vendor = vendorRepository.findById(vendorId)
                .orElseThrow(() -> new IllegalArgumentException("Vendor not found: " + vendorId));
        Community community = communityRepository.findById(communityId)
                .orElseThrow(() -> new IllegalArgumentException("Community not found: " + communityId));
        AppUser owner = actor != null ? actor : vendor.getUser();

        List<Map<String, Object>> imported = new ArrayList<>();
        String[] lines = csvContent.split("\\r?\\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty() || (i == 0 && line.toLowerCase().startsWith("name,"))) continue;
            String[] cols = line.split(",");
            if (cols.length < 6) continue;

            String name = cols[0].trim();
            String category = cols[1].trim().isEmpty() ? "Fresh Produce" : cols[1].trim();
            FreshCategory freshCat = parseEnum(cols[2].trim(), FreshCategory.class, FreshCategory.VEGETABLES);
            String sku = cols[3].trim().isEmpty() ? "FRS-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase() : cols[3].trim();
            String packSize = cols[4].trim().isEmpty() ? "1 kg" : cols[4].trim();
            BigDecimal sellingPrice = new BigDecimal(cols[5].trim());
            BigDecimal costPrice = cols.length > 6 && !cols[6].trim().isEmpty() ? new BigDecimal(cols[6].trim()) : sellingPrice;
            FreshPricingMode pricingMode = cols.length > 7 ? parseEnum(cols[7].trim(), FreshPricingMode.class, FreshPricingMode.PER_KG) : FreshPricingMode.PER_KG;
            BusinessModel businessModel = cols.length > 8 ? parseEnum(cols[8].trim(), BusinessModel.class, BusinessModel.MARKETPLACE) : BusinessModel.MARKETPLACE;
            int expiryHours = cols.length > 9 && !cols[9].trim().isEmpty() ? Integer.parseInt(cols[9].trim()) : 48;

            imported.add(createListing(vendor, owner, community, name, category, freshCat, sku, packSize,
                    sellingPrice, costPrice, pricingMode, businessModel, expiryHours, null));
        }
        return imported;
    }

    @Transactional
    public List<Map<String, Object>> ingestWhatsAppPhotoListing(Long vendorId, Long communityId, String caption,
                                                                 String photoUrl, AppUser actor) {
        VmsVendor vendor = vendorRepository.findById(vendorId)
                .orElseThrow(() -> new IllegalArgumentException("Vendor not found: " + vendorId));
        Community community = communityRepository.findById(communityId)
                .orElseThrow(() -> new IllegalArgumentException("Community not found: " + communityId));
        AppUser owner = actor != null ? actor : vendor.getUser();

        List<Map<String, Object>> created = new ArrayList<>();
        if (caption == null || caption.isBlank()) return created;

        for (String segment : caption.split("\\r?\\n|;")) {
            Matcher m = WHATSAPP_LISTING_PATTERN.matcher(segment.trim());
            if (m.find()) {
                String name = m.group(1).trim();
                BigDecimal price = new BigDecimal(m.group(2));
                String unit = m.group(3) != null ? m.group(3) : "kg";
                String sku = "WA-" + vendorId + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
                FreshPricingMode mode = switch (unit.toLowerCase()) {
                    case "pc", "piece", "dozen" -> FreshPricingMode.PER_PIECE;
                    case "pack" -> FreshPricingMode.PER_PACK;
                    default -> FreshPricingMode.PER_KG;
                };
                created.add(createListing(vendor, owner, community, name, "Fresh Produce",
                        FreshCategory.VEGETABLES, sku, "1 " + unit, price, price, mode,
                        BusinessModel.MARKETPLACE, 24, photoUrl));
            }
        }
        return created;
    }

    private Map<String, Object> createListing(VmsVendor vendor, AppUser owner, Community community, String name,
                                              String category, FreshCategory freshCat, String sku, String packSize,
                                              BigDecimal sellingPrice, BigDecimal costPrice, FreshPricingMode pricingMode,
                                              BusinessModel businessModel, int expiryHours, String imageUrl) {
        VendorProduct product = VendorProduct.builder()
                .community(community)
                .vendor(vendor)
                .vendorUser(owner)
                .name(name)
                .category(category)
                .imageUrl(imageUrl)
                .status("ACTIVE")
                .build();
        product = vendorProductRepository.save(product);

        VendorProductVariant variant = VendorProductVariant.builder()
                .product(product)
                .variantName(packSize)
                .sku(sku)
                .packSize(packSize)
                .mrp(sellingPrice)
                .vendorCost(costPrice)
                .defaultCommunityPrice(sellingPrice)
                .build();
        variant = variantRepository.save(variant);

        VendorProductInventory inv = VendorProductInventory.builder()
                .variant(variant)
                .availableQty(100)
                .reservedQty(0)
                .committedQty(0)
                .build();
        inventoryRepository.save(inv);

        FreshProductCatalogProfile profile = FreshProductCatalogProfile.builder()
                .vendorProduct(product)
                .capabilityType(FreshVendorCapabilityType.VEGETABLE_SUPPLIER)
                .freshCategory(freshCat)
                .pricingMode(pricingMode)
                .businessModel(businessModel)
                .expiryAt(Instant.now().plusSeconds((long) expiryHours * 3600))
                .shelfLifeHours(expiryHours)
                .orderUnit(packSize)
                .build();
        catalogProfileRepository.save(profile);

        FreshProductPricing pricing = FreshProductPricing.builder()
                .vendorProduct(product)
                .effectiveFrom(LocalDate.now())
                .vendorCostPrice(costPrice)
                .residentSellingPrice(sellingPrice)
                .isActive(true)
                .adminApproved(true)
                .createdByVendor(vendor)
                .build();
        pricingRepository.save(pricing);

        Map<String, Object> row = new LinkedHashMap<>();
        row.put("vendorProductId", product.getId());
        row.put("name", product.getName());
        row.put("sku", variant.getSku());
        row.put("price", sellingPrice);
        row.put("freshCategory", freshCat.name());
        row.put("pricingMode", pricingMode.name());
        row.put("businessModel", businessModel.name());
        return row;
    }

    private <E extends Enum<E>> E parseEnum(String val, Class<E> cls, E fallback) {
        if (val == null || val.isBlank()) return fallback;
        try {
            return Enum.valueOf(cls, val.toUpperCase());
        } catch (IllegalArgumentException ex) {
            return fallback;
        }
    }
}
