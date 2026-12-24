package com.manacommunity.api.food.freshkitchen.controller;

import com.manacommunity.api.food.freshkitchen.dto.BatchReleaseRequest;
import com.manacommunity.api.food.freshkitchen.dto.ProductionBatchDto;
import com.manacommunity.api.food.freshkitchen.dto.VendorCapacityDto;
import com.manacommunity.api.food.freshkitchen.dto.VendorDailyManifestDto;
import com.manacommunity.api.food.freshkitchen.service.FreshKitchenService;
import com.manacommunity.api.food.freshkitchen.service.VendorProductionCapacityService;
import com.manacommunity.api.fresh.security.FreshSecurityEvaluator;
import com.manacommunity.common.exception.UnauthorizedActionException;
import com.manacommunity.common.user.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping({"/api/v1/vendor", "/api/vendor", "/vendor"})
@RequiredArgsConstructor
public class VendorProductionController {

    private final VendorProductionCapacityService capacityService;
    private final FreshKitchenService freshKitchenService;
    private final FreshSecurityEvaluator freshSecurity;

    @GetMapping("/production-capacity")
    public ResponseEntity<List<VendorCapacityDto>> getCapacity(
            @RequestParam(required = false) String vendorId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (vendorId != null && !vendorId.isBlank()) {
            if (!freshSecurity.operatesKitchen(principal, vendorId)) {
                throw new UnauthorizedActionException("Access denied: you do not work for this vendor");
            }
            return ResponseEntity.ok(capacityService.getCapacityForVendor(vendorId, date));
        }
        return ResponseEntity.ok(capacityService.getCapacityForDate(date).stream()
                .filter(capacity -> freshSecurity.operatesKitchen(principal, capacity.getVendorId()))
                .toList());
    }

    @RequestMapping(value = "/production-capacity", method = {RequestMethod.POST, RequestMethod.PUT})
    @PreAuthorize("@freshSecurity.operatesKitchen(principal, #request.vendorId)")
    public ResponseEntity<VendorCapacityDto> setCapacity(
            @Valid @RequestBody VendorCapacityDto request) {
        return ResponseEntity.ok(capacityService.setOrUpdateCapacity(request));
    }

    @GetMapping("/production-manifest")
    @PreAuthorize("@freshSecurity.operatesKitchen(principal, #vendorId)")
    public ResponseEntity<VendorDailyManifestDto> getManifest(
            @RequestParam String vendorId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ResponseEntity.ok(capacityService.getVendorDailyManifest(vendorId, date));
    }

    @GetMapping(value = "/production-manifest/export", produces = "text/csv")
    @PreAuthorize("@freshSecurity.operatesKitchen(principal, #vendorId)")
    public ResponseEntity<String> exportManifestCsv(
            @RequestParam String vendorId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        String csv = capacityService.exportVendorDailyManifestCsv(vendorId, date);
        LocalDate queryDate = date != null ? date : LocalDate.now();
        String filename = "manifest-" + vendorId.replaceAll("[^A-Za-z0-9_-]", "_") + "-" + queryDate + ".csv";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .body(csv);
    }

    @PostMapping("/batches")
    @PreAuthorize("@freshSecurity.operatesKitchen(principal, #request.vendorId)")
    public ResponseEntity<ProductionBatchDto> createBatch(
            @Valid @RequestBody ProductionBatchDto request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(freshKitchenService.createProductionBatch(request));
    }

    @PostMapping("/batches/{batchNumber}/release")
    @PreAuthorize("@freshSecurity.operatesKitchen(principal, @freshKitchenService.getBatchVendorCode(#batchNumber))")
    public ResponseEntity<ProductionBatchDto> releaseBatch(
            @PathVariable String batchNumber,
            @Valid @RequestBody BatchReleaseRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        request.setReleasedBy(principal.getUser().getFullName());
        return ResponseEntity.ok(freshKitchenService.releaseBatch(batchNumber, request));
    }
}
