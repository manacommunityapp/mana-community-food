package com.manacommunity.api.fresh.admin.controller;

import com.manacommunity.api.fresh.vendor.dto.ApproveCapabilityRequest;
import com.manacommunity.api.fresh.vendor.dto.VendorCapabilityDto;
import com.manacommunity.api.fresh.vendor.service.FreshVendorCapabilityService;
import com.manacommunity.api.fresh.security.FreshSecurityEvaluator;
import com.manacommunity.common.user.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/fresh/admin")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
public class FreshAdminController {

    private final FreshVendorCapabilityService capabilityService;
    private final FreshSecurityEvaluator freshSecurity;
    private final com.manacommunity.api.fresh.pilot.service.FreshPilotDataSeeder pilotDataSeeder;
    private final com.manacommunity.api.fresh.vendor.service.FreshVendorDocumentService documentService;

    /** Seeding writes made-up communities, users and vendors, so it is off unless switched on. */
    @Value("${app.food.pilot-seed-enabled:false}")
    private boolean pilotSeedEnabled;

    @GetMapping("/capabilities/pending")
    public ResponseEntity<List<VendorCapabilityDto>> getPendingCapabilities(
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(capabilityService.getPendingCapabilities().stream()
                .filter(c -> freshSecurity.isVendorAdmin(principal, c.getVendorId()))
                .toList());
    }

    @GetMapping("/vendors/{vendorId}/capabilities")
    @PreAuthorize("@freshSecurity.isVendorAdmin(principal, #vendorId)")
    public ResponseEntity<List<VendorCapabilityDto>> getVendorCapabilities(
            @PathVariable Long vendorId) {
        return ResponseEntity.ok(capabilityService.getCapabilitiesByVendor(vendorId));
    }

    @PostMapping("/capabilities/{capabilityId}/review")
    @PreAuthorize("@freshSecurity.reviewsCapability(principal, #capabilityId)")
    public ResponseEntity<VendorCapabilityDto> reviewCapability(
            @PathVariable Long capabilityId,
            @Valid @RequestBody ApproveCapabilityRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long adminUserId = principal.getId();
        return ResponseEntity.ok(capabilityService.reviewCapability(capabilityId, request, adminUserId));
    }

    @PostMapping("/capabilities/{capabilityId}/suspend")
    @PreAuthorize("@freshSecurity.reviewsCapability(principal, #capabilityId)")
    public ResponseEntity<VendorCapabilityDto> suspendCapability(
            @PathVariable Long capabilityId,
            @RequestBody Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long adminUserId = principal.getId();
        String reason = body != null ? body.getOrDefault("reason", "Administrative suspension") : "Administrative suspension";
        return ResponseEntity.ok(capabilityService.suspendCapability(capabilityId, reason, adminUserId));
    }

    @GetMapping("/vendors/{vendorId}/documents")
    @PreAuthorize("@freshSecurity.isVendorAdmin(principal, #vendorId)")
    public ResponseEntity<List<com.manacommunity.api.fresh.vendor.dto.VendorDocumentDto>> getVendorDocuments(
            @PathVariable Long vendorId) {
        return ResponseEntity.ok(documentService.getVendorDocuments(vendorId));
    }

    @PostMapping("/documents/{documentId}/verify")
    @PreAuthorize("@freshSecurity.reviewsDocument(principal, #documentId)")
    public ResponseEntity<com.manacommunity.api.fresh.vendor.dto.VendorDocumentDto> verifyDocument(
            @PathVariable Long documentId,
            @RequestBody Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long adminUserId = principal.getId();
        boolean approved = body != null && Boolean.TRUE.equals(body.get("approved"));
        String rejectionReason = body != null ? (String) body.get("rejectionReason") : null;
        return ResponseEntity.ok(documentService.verifyDocument(documentId, approved, rejectionReason, adminUserId));
    }

    @PostMapping("/pilot/seed")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<Map<String, Object>> seedPilotEnvironment() {
        if (!pilotSeedEnabled) {
            throw new IllegalStateException("Pilot sample data is switched off on this server");
        }
        return ResponseEntity.ok(pilotDataSeeder.seedStage12PilotData());
    }

    @GetMapping("/pilot/metrics")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<com.manacommunity.api.fresh.pilot.dto.FreshPilotMetricsDto> getPilotMetrics() {
        return ResponseEntity.ok(pilotDataSeeder.getPilotMetrics());
    }
}

