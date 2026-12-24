package com.manacommunity.api.fresh.catalog.controller;

import com.manacommunity.api.fresh.catalog.dto.*;
import com.manacommunity.api.fresh.catalog.service.FreshCatalogService;
import com.manacommunity.api.fresh.security.FreshSecurityEvaluator;
import com.manacommunity.common.exception.UnauthorizedActionException;
import com.manacommunity.common.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/fresh/catalog")
@RequiredArgsConstructor
public class FreshCatalogController {

    private final FreshCatalogService catalogService;
    private final FreshSecurityEvaluator freshSecurity;

    // --- Full catalog read for a product ---
    @GetMapping("/products/{productId}")
    @PreAuthorize("@freshSecurity.managesProduct(principal, #productId)")
    public ResponseEntity<FreshProductCatalogDto> getCatalog(@PathVariable Long productId) {
        return ResponseEntity.ok(catalogService.getCatalog(productId));
    }

    // --- Catalog profile (shelf life, origin, certifications) ---
    @PostMapping("/products/profile")
    @PreAuthorize("@freshSecurity.managesProduct(principal, #request.vendorProductId, 'VENDOR_OWNER', 'VENDOR_MANAGER', 'CATALOGUE_MANAGER')")
    public ResponseEntity<FreshProductCatalogDto> saveProfile(@RequestBody FreshCatalogProfileRequest request) {
        return ResponseEntity.ok(catalogService.saveOrUpdateProfile(request));
    }

    // --- Dynamic attributes ---
    @PutMapping("/products/{productId}/attributes")
    @PreAuthorize("@freshSecurity.managesProduct(principal, #productId, 'VENDOR_OWNER', 'VENDOR_MANAGER', 'CATALOGUE_MANAGER')")
    public ResponseEntity<List<FreshProductAttributeDto>> saveAttributes(
            @PathVariable Long productId,
            @RequestBody FreshProductAttributeRequest request) {
        return ResponseEntity.ok(catalogService.saveAttributes(productId, request));
    }

    @GetMapping("/products/{productId}/attributes")
    @PreAuthorize("@freshSecurity.managesProduct(principal, #productId)")
    public ResponseEntity<List<FreshProductAttributeDto>> getAttributes(@PathVariable Long productId) {
        return ResponseEntity.ok(catalogService.getAttributes(productId));
    }

    // --- Nutrition ---
    @PutMapping("/products/nutrition")
    @PreAuthorize("@freshSecurity.managesProduct(principal, #dto.vendorProductId, 'VENDOR_OWNER', 'VENDOR_MANAGER', 'CATALOGUE_MANAGER')")
    public ResponseEntity<FreshProductNutritionDto> saveNutrition(@RequestBody FreshProductNutritionDto dto) {
        return ResponseEntity.ok(catalogService.saveOrUpdateNutrition(dto));
    }

    // --- Allergens ---
    @PutMapping("/products/{productId}/allergens")
    @PreAuthorize("@freshSecurity.managesProduct(principal, #productId, 'VENDOR_OWNER', 'VENDOR_MANAGER', 'CATALOGUE_MANAGER')")
    public ResponseEntity<List<FreshProductAllergenDto>> saveAllergens(
            @PathVariable Long productId,
            @RequestBody List<FreshProductAllergenDto> dtos) {
        return ResponseEntity.ok(catalogService.saveAllergens(productId, dtos));
    }

    // --- Pricing Simulator ---
    @PostMapping("/products/pricing/simulate")
    @PreAuthorize("@freshSecurity.managesProduct(principal, #request.vendorProductId, 'VENDOR_OWNER', 'VENDOR_MANAGER', 'CATALOGUE_MANAGER')")
    public ResponseEntity<FreshProductPricingDto> simulatePricing(
            @RequestBody PricingSimulatorRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        // The platform's commission is not the vendor's to set.
        if (!freshSecurity.managesPlatformTerms(principal, request.getVendorProductId())) {
            request.setManaCommissionPct(null);
        }
        return ResponseEntity.ok(catalogService.simulateAndSavePricing(request));
    }

    @GetMapping("/products/{productId}/pricing/active")
    @PreAuthorize("@freshSecurity.managesProduct(principal, #productId)")
    public ResponseEntity<FreshProductPricingDto> getActivePricing(@PathVariable Long productId) {
        return ResponseEntity.ok(catalogService.getActivePricing(productId));
    }

    // --- Admin: Pricing Approval ---
    @GetMapping("/admin/pricing/pending")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
    public ResponseEntity<List<FreshProductPricingDto>> getPendingPricingApprovals(
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(catalogService.getPendingAdminApproval().stream()
                .filter(p -> freshSecurity.managesPlatformTerms(principal, p.getVendorProductId()))
                .toList());
    }

    @PostMapping("/admin/pricing/{pricingId}/approve")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
    public ResponseEntity<FreshProductPricingDto> approvePricing(
            @PathVariable Long pricingId,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (!freshSecurity.managesPlatformTerms(principal, catalogService.getPricing(pricingId).getVendorProductId())) {
            throw new UnauthorizedActionException("Access denied: vendor belongs to another community");
        }
        return ResponseEntity.ok(catalogService.approvePricing(pricingId, principal.getId()));
    }
}