package com.manacommunity.api.fresh.vendor.controller;

import com.manacommunity.api.fresh.vendor.service.FreshCatalogOnboardingService;
import com.manacommunity.common.user.model.AppUser;
import com.manacommunity.common.user.repository.AppUserRepository;
import com.manacommunity.common.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/fresh/vendor")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('VENDOR', 'ADMIN', 'SUPER_ADMIN')")
public class FreshVendorCatalogOnboardingController {

    private final FreshCatalogOnboardingService onboardingService;
    private final AppUserRepository userRepository;

    @PostMapping("/bank-details")
    public ResponseEntity<Map<String, Object>> saveBankDetails(@RequestBody Map<String, Object> body) {
        Long vendorId = Long.valueOf(body.get("vendorId").toString());
        var profile = onboardingService.saveVendorBankDetails(
                vendorId,
                (String) body.get("bankAccountNumber"),
                (String) body.get("bankIfsc"),
                (String) body.get("bankAccountHolder"),
                (String) body.get("bankName"));
        return ResponseEntity.ok(Map.of(
                "vendorId", vendorId,
                "bankName", profile.getBankName() != null ? profile.getBankName() : "",
                "bankIfsc", profile.getBankIfsc() != null ? profile.getBankIfsc() : ""
        ));
    }

    @PostMapping("/catalog/import-csv")
    public ResponseEntity<List<Map<String, Object>>> importCsv(
            @RequestParam Long vendorId,
            @RequestParam(required = false) Long communityId,
            @RequestParam(value = "file", required = false) MultipartFile file,
            @RequestBody(required = false) Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) throws Exception {
        String csv = file != null
                ? new String(file.getBytes(), StandardCharsets.UTF_8)
                : (body != null ? body.getOrDefault("csvContent", "") : "");
        Long cid = communityId != null ? communityId : (principal != null && principal.getCommunityId() != null ? principal.getCommunityId() : 1L);
        AppUser actor = principal != null ? userRepository.findById(principal.getId()).orElse(null) : null;
        return ResponseEntity.ok(onboardingService.importCatalogCsv(vendorId, cid, csv, actor));
    }

    @PostMapping("/catalog/whatsapp-listing")
    public ResponseEntity<List<Map<String, Object>>> whatsappPhotoToListing(
            @RequestBody Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long vendorId = Long.valueOf(body.get("vendorId").toString());
        Long cid = body.get("communityId") != null ? Long.valueOf(body.get("communityId").toString())
                : (principal != null && principal.getCommunityId() != null ? principal.getCommunityId() : 1L);
        AppUser actor = principal != null ? userRepository.findById(principal.getId()).orElse(null) : null;
        return ResponseEntity.ok(onboardingService.ingestWhatsAppPhotoListing(
                vendorId, cid, (String) body.get("caption"), (String) body.get("photoUrl"), actor));
    }
}
