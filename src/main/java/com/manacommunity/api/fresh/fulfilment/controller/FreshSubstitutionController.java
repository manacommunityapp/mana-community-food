package com.manacommunity.api.fresh.fulfilment.controller;

import com.manacommunity.api.fresh.fulfilment.model.FreshSubstitutionOffer;
import com.manacommunity.api.fresh.fulfilment.service.FreshSubstitutionEngineService;
import com.manacommunity.common.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/fresh/substitutions")
@RequiredArgsConstructor
public class FreshSubstitutionController {

    private final FreshSubstitutionEngineService substitutionService;

    @PostMapping("/evaluate")
    @PreAuthorize("hasAnyRole('VENDOR', 'ADMIN', 'SUPER_ADMIN')")
    public ResponseEntity<Map<String, Object>> evaluate(@RequestBody Map<String, Object> body) {
        return ResponseEntity.ok(substitutionService.handleUnavailableItem(
                Long.valueOf(body.get("orderId").toString()),
                body.get("fulfilmentItemId") != null ? Long.valueOf(body.get("fulfilmentItemId").toString()) : null,
                (String) body.get("originalSku"),
                (String) body.get("originalName"),
                Boolean.TRUE.equals(body.get("residentOptedInAutoSwap"))
        ));
    }

    @GetMapping("/my-pending")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<FreshSubstitutionOffer>> myPending(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(substitutionService.getPendingOffersForUser(principal.getId()));
    }

    @PostMapping("/{offerRef}/respond")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<FreshSubstitutionOffer> respond(
            @PathVariable String offerRef,
            @RequestBody Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(substitutionService.respondToOffer(
                offerRef, body.get("decision"), principal.getId()));
    }
}
