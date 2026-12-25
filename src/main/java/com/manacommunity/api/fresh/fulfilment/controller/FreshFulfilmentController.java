package com.manacommunity.api.fresh.fulfilment.controller;

import com.manacommunity.api.fresh.fulfilment.dto.FulfilmentGroupDto;
import com.manacommunity.api.fresh.fulfilment.dto.FulfilmentItemDto;
import com.manacommunity.api.fresh.fulfilment.dto.RecordItemBatchRequest;
import com.manacommunity.api.fresh.fulfilment.dto.UpdateFulfilmentGroupStatusRequest;
import com.manacommunity.api.fresh.fulfilment.dto.VerifyHandoverRequest;
import com.manacommunity.api.fresh.fulfilment.service.FreshFulfilmentGroupService;
import com.manacommunity.common.user.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/fresh/fulfilment")
@RequiredArgsConstructor
public class FreshFulfilmentController {

    private final FreshFulfilmentGroupService fulfilmentGroupService;

    @PostMapping("/orders/{orderId}/split")
    @PreAuthorize("@freshSecurity.handlesOrder(principal, #orderId)")
    public ResponseEntity<List<FulfilmentGroupDto>> splitOrder(
            @PathVariable Long orderId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(fulfilmentGroupService.splitOrderIntoFulfilmentGroups(orderId, principal));
    }

    @GetMapping("/orders/{orderId}/groups")
    @PreAuthorize("@freshSecurity.handlesOrder(principal, #orderId) or @freshSecurity.isBuyer(principal, #orderId)")
    public ResponseEntity<List<FulfilmentGroupDto>> getGroupsByOrder(
            @PathVariable Long orderId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(fulfilmentGroupService.getFulfilmentGroupsByOrder(orderId, principal));
    }

    @GetMapping("/groups/{groupId}")
    @PreAuthorize("@freshSecurity.seesGroup(principal, #groupId)")
    public ResponseEntity<FulfilmentGroupDto> getGroupById(
            @PathVariable Long groupId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(fulfilmentGroupService.getFulfilmentGroupById(groupId, principal));
    }

    @GetMapping("/vendors/{vendorId}/groups")
    @PreAuthorize("@freshSecurity.isVendorStaff(#principal, #vendorId)")
    public ResponseEntity<List<FulfilmentGroupDto>> getGroupsByVendor(
            @PathVariable Long vendorId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(fulfilmentGroupService.getFulfilmentGroupsByVendor(vendorId, principal));
    }

    @GetMapping("/my-deliveries")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<com.manacommunity.api.fresh.fulfilment.dto.VendorDeliveryDto>> getMyDeliveries(
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(fulfilmentGroupService.getMyDeliveries(principal));
    }

    @PostMapping("/groups/{groupId}/status")
    @PreAuthorize("@freshSecurity.handlesGroup(principal, #groupId)")
    public ResponseEntity<FulfilmentGroupDto> updateStatus(
            @PathVariable Long groupId,
            @Valid @RequestBody UpdateFulfilmentGroupStatusRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(fulfilmentGroupService.updateStatus(groupId, req, principal));
    }

    @PostMapping("/items/{itemId}/batch")
    @PreAuthorize("@freshSecurity.handlesFulfilmentItem(principal, #itemId)")
    public ResponseEntity<FulfilmentItemDto> recordItemBatch(
            @PathVariable Long itemId,
            @Valid @RequestBody RecordItemBatchRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(fulfilmentGroupService.recordItemBatch(itemId, req.getBatchNumber(), principal));
    }

    @PostMapping("/groups/{groupId}/verify-handover")
    @PreAuthorize("@freshSecurity.seesGroup(principal, #groupId)")
    public ResponseEntity<FulfilmentGroupDto> verifyHandover(
            @PathVariable Long groupId,
            @Valid @RequestBody VerifyHandoverRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(fulfilmentGroupService.verifyHandover(groupId, req, principal));
    }
}
