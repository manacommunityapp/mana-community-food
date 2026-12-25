package com.manacommunity.api.fresh.subscription.controller;

import com.manacommunity.api.fresh.subscription.service.FreshSubscriptionService;
import com.manacommunity.common.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/fresh/subscriptions")
@RequiredArgsConstructor
public class FreshSubscriptionController {

    private final FreshSubscriptionService subscriptionService;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<Map<String, Object>>> getMySubscriptions(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(subscriptionService.getMySubscriptions(principal.getId()));
    }

    @PostMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Map<String, Object>> createSubscription(
            @RequestBody FreshSubscriptionService.CreateSubscriptionInput request,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long fallbackCommunityId = principal.getCommunityId() != null ? principal.getCommunityId() : 1L;
        return ResponseEntity.ok(subscriptionService.createSubscription(principal.getId(), fallbackCommunityId, request));
    }

    @PostMapping("/{subscriptionId}/pause")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Map<String, Object>> pauseSubscription(
            @PathVariable Long subscriptionId,
            @RequestBody(required = false) Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        LocalDate from = body != null && body.get("pauseFrom") != null ? LocalDate.parse(body.get("pauseFrom")) : null;
        LocalDate to = body != null && body.get("pauseTo") != null ? LocalDate.parse(body.get("pauseTo")) : null;
        String reason = body != null ? body.get("reason") : null;
        return ResponseEntity.ok(subscriptionService.pauseSubscription(subscriptionId, principal.getId(), from, to, reason));
    }

    @PostMapping("/{subscriptionId}/resume")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Map<String, Object>> resumeSubscription(
            @PathVariable Long subscriptionId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(subscriptionService.resumeSubscription(subscriptionId, principal.getId()));
    }

    @PostMapping("/{subscriptionId}/cancel")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Map<String, Object>> cancelSubscription(
            @PathVariable Long subscriptionId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(subscriptionService.cancelSubscription(subscriptionId, principal.getId()));
    }

    @PostMapping("/admin/run-daily")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
    public ResponseEntity<Map<String, Object>> triggerDailyGeneration(
            @RequestParam Long communityId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        int generated = subscriptionService.triggerDailyOrdersForCommunity(communityId, date);
        return ResponseEntity.ok(Map.of("communityId", communityId, "generatedOrders", generated));
    }
}
