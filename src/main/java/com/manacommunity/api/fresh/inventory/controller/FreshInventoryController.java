package com.manacommunity.api.fresh.inventory.controller;

import com.manacommunity.api.fresh.inventory.dto.*;
import com.manacommunity.api.fresh.inventory.model.WastageCategory;
import com.manacommunity.api.fresh.inventory.service.FreshStockLedgerService;
import com.manacommunity.api.fresh.security.FreshSecurityEvaluator;
import com.manacommunity.common.user.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/fresh/inventory")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()") // lists are narrowed to the caller's own vendors' products
public class FreshInventoryController {

    private final FreshStockLedgerService stockLedgerService;
    private final FreshSecurityEvaluator freshSecurity;

    @PostMapping("/movement")
    @PreAuthorize("@freshSecurity.managesProduct(principal, #req.vendorProductId)")
    public ResponseEntity<StockMovementDto> recordStockMovement(
            @Valid @RequestBody RecordStockMovementRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (principal != null && principal.getId() != null) {
            req.setCreatedByUserId(principal.getId());
        }
        return ResponseEntity.ok(stockLedgerService.recordStockMovement(req));
    }

    @GetMapping("/movements/product/{productId}")
    @PreAuthorize("@freshSecurity.managesProduct(principal, #productId)")
    public ResponseEntity<List<StockMovementDto>> getMovementsByProduct(@PathVariable Long productId) {
        return ResponseEntity.ok(stockLedgerService.getMovementsByProduct(productId));
    }

    @GetMapping("/movements/batch/{batchId}")
    public ResponseEntity<List<StockMovementDto>> getMovementsByBatch(
            @PathVariable Long batchId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(freshSecurity.onlyManagedProducts(principal,
                stockLedgerService.getMovementsByBatch(batchId), StockMovementDto::getVendorProductId));
    }

    @PostMapping("/wastage")
    @PreAuthorize("@freshSecurity.managesProduct(principal, #req.vendorProductId)")
    public ResponseEntity<ProductWastageDto> recordWastage(
            @Valid @RequestBody RecordWastageRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (principal != null && principal.getId() != null) {
            req.setRecordedByUserId(principal.getId());
        }
        return ResponseEntity.ok(stockLedgerService.recordWastage(req));
    }

    @GetMapping("/wastage")
    public ResponseEntity<List<ProductWastageDto>> getAllWastages(
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(freshSecurity.onlyManagedProducts(principal,
                stockLedgerService.getAllWastages(), ProductWastageDto::getVendorProductId));
    }

    @GetMapping("/wastage/product/{productId}")
    @PreAuthorize("@freshSecurity.managesProduct(principal, #productId)")
    public ResponseEntity<List<ProductWastageDto>> getWastagesByProduct(@PathVariable Long productId) {
        return ResponseEntity.ok(stockLedgerService.getWastagesByProduct(productId));
    }

    @GetMapping("/wastage/category/{category}")
    public ResponseEntity<List<ProductWastageDto>> getWastagesByCategory(
            @PathVariable WastageCategory category,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(freshSecurity.onlyManagedProducts(principal,
                stockLedgerService.getWastagesByCategory(category), ProductWastageDto::getVendorProductId));
    }
}
