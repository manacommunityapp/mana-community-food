package com.manacommunity.api.fresh.weight.controller;

import com.manacommunity.api.fresh.weight.dto.RecordWeightRequest;
import com.manacommunity.api.fresh.weight.dto.WeightAdjustmentDto;
import com.manacommunity.api.fresh.weight.service.FreshWeightAdjustmentService;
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
@RequestMapping("/api/v1/fresh/weight")
@RequiredArgsConstructor
@PreAuthorize("denyAll()") // every endpoint names its own rule
public class FreshWeightController {

    private final FreshWeightAdjustmentService weightAdjustmentService;
    private final FreshSecurityEvaluator freshSecurity;

    @PostMapping("/adjust")
    @PreAuthorize("@freshSecurity.handlesFulfilmentItem(principal, #req.fulfilmentItemId)")
    public ResponseEntity<WeightAdjustmentDto> recordActualWeight(
            @Valid @RequestBody RecordWeightRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (principal != null && principal.getId() != null) {
            req.setWeighedByUserId(principal.getId());
        }
        return ResponseEntity.ok(weightAdjustmentService.recordActualWeight(req));
    }

    @GetMapping("/refunds/pending")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<WeightAdjustmentDto>> getPendingRefunds(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(weightAdjustmentService.getPendingRefunds().stream()
                .filter(a -> freshSecurity.handlesFulfilmentItem(principal, a.getFulfilmentItemId()))
                .toList());
    }

    @PostMapping("/adjustments/{adjustmentId}/retry-refund")
    @PreAuthorize("@freshSecurity.handlesWeightAdjustment(principal, #adjustmentId)")
    public ResponseEntity<WeightAdjustmentDto> retryRefund(@PathVariable Long adjustmentId) {
        return ResponseEntity.ok(weightAdjustmentService.retryRefund(adjustmentId));
    }

    @GetMapping("/order/{orderId}")
    @PreAuthorize("@freshSecurity.handlesOrder(principal, #orderId) or @freshSecurity.isBuyer(principal, #orderId)")
    public ResponseEntity<List<WeightAdjustmentDto>> getAdjustmentsByOrder(
            @PathVariable Long orderId,
            @AuthenticationPrincipal UserPrincipal principal) {
        boolean buyer = freshSecurity.isBuyer(principal, orderId);
        return ResponseEntity.ok(weightAdjustmentService.getAdjustmentsByOrder(orderId).stream()
                .filter(a -> buyer || freshSecurity.handlesFulfilmentItem(principal, a.getFulfilmentItemId()))
                .toList());
    }

    @GetMapping("/item/{itemId}")
    @PreAuthorize("@freshSecurity.handlesFulfilmentItem(principal, #itemId)")
    public ResponseEntity<List<WeightAdjustmentDto>> getAdjustmentsByItem(@PathVariable Long itemId) {
        return ResponseEntity.ok(weightAdjustmentService.getAdjustmentsByItem(itemId));
    }
}
