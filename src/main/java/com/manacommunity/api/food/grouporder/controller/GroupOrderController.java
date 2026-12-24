package com.manacommunity.api.food.grouporder.controller;

import com.manacommunity.api.food.grouporder.dto.*;
import com.manacommunity.api.food.grouporder.entity.*;
import com.manacommunity.api.food.grouporder.service.GroupOrderService;
import com.manacommunity.common.dto.ApiResponse;
import com.manacommunity.common.security.TenantAccessGuard;
import com.manacommunity.common.user.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/group-orders")
@RequiredArgsConstructor
public class GroupOrderController {

    private final GroupOrderService groupOrderService;

    @GetMapping
    public ResponseEntity<ApiResponse<Page<GroupOrder>>> listOrders(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String status,
            @PageableDefault(size = 20) Pageable pageable) {
        Page<GroupOrder> page = groupOrderService.getOpenOrders(
                TenantAccessGuard.ownCommunityId(principal), category, status, pageable);
        return ResponseEntity.ok(ApiResponse.success(page));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<GroupOrder>> create(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody CreateGroupOrderRequest req) {
        GroupOrder created = groupOrderService.createGroupOrder(
                TenantAccessGuard.ownCommunityId(principal), principal.getId(), req);
        return ResponseEntity.ok(ApiResponse.success("Group order created", created));
    }

    @GetMapping("/my-joined")
    public ResponseEntity<ApiResponse<List<GroupOrderContribution>>> myJoined(
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(ApiResponse.success(groupOrderService.getMyJoined(principal.getId())));
    }

    @GetMapping("/my-organised")
    public ResponseEntity<ApiResponse<List<GroupOrder>>> myOrganised(
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(ApiResponse.success(groupOrderService.getMyOrganised(principal.getId())));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<GroupOrder>> getOrder(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(ApiResponse.success(groupOrderService.getOrder(id, principal)));
    }

    @GetMapping("/{id}/updates")
    public ResponseEntity<ApiResponse<List<GroupOrderUpdate>>> getUpdates(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(ApiResponse.success(groupOrderService.getUpdates(id, principal)));
    }

    @PostMapping("/{id}/join")
    public ResponseEntity<ApiResponse<GroupOrderContribution>> join(
            @PathVariable Long id,
            @Valid @RequestBody JoinGroupOrderRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        GroupOrderContribution contribution = groupOrderService.joinGroupOrder(id, principal, req.getQuantity());
        return ResponseEntity.ok(ApiResponse.success("Joined group order", contribution));
    }

    @PostMapping("/{id}/leave")
    public ResponseEntity<ApiResponse<Void>> leave(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        groupOrderService.leaveGroupOrder(id, principal);
        return ResponseEntity.ok(ApiResponse.success("Left group order", null));
    }

    @PostMapping("/{id}/close")
    public ResponseEntity<ApiResponse<GroupOrder>> close(
            @PathVariable Long id,
            @Valid @RequestBody CloseGroupOrderRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        GroupOrder order = groupOrderService.closeAndOrder(id, principal, req);
        return ResponseEntity.ok(ApiResponse.success("Order placed with vendor", order));
    }

    @PostMapping("/{id}/cancel")
    public ResponseEntity<ApiResponse<Void>> cancel(
            @PathVariable Long id,
            @Valid @RequestBody CancelGroupOrderRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        groupOrderService.cancel(id, principal, req.getReason());
        return ResponseEntity.ok(ApiResponse.success("Order cancelled", null));
    }

    @PostMapping("/{id}/updates")
    public ResponseEntity<ApiResponse<GroupOrderUpdate>> postUpdate(
            @PathVariable Long id,
            @Valid @RequestBody PostUpdateRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        GroupOrderUpdate update = groupOrderService.postUpdate(id, principal, req);
        return ResponseEntity.ok(ApiResponse.success("Update posted", update));
    }

    @PostMapping("/{id}/confirm-collection")
    public ResponseEntity<ApiResponse<Void>> confirmCollection(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        groupOrderService.confirmCollection(id, principal);
        return ResponseEntity.ok(ApiResponse.success("Collection confirmed", null));
    }
}
