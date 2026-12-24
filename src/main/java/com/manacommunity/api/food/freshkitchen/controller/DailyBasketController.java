package com.manacommunity.api.food.freshkitchen.controller;

import com.manacommunity.api.food.freshkitchen.dto.*;
import com.manacommunity.api.food.freshkitchen.service.DailyBasketService;
import com.manacommunity.common.security.TenantAccessGuard;
import com.manacommunity.common.user.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping({"/api/v1/daily-basket", "/api/daily-basket", "/daily-basket"})
@RequiredArgsConstructor
public class DailyBasketController {

    private final DailyBasketService dailyBasketService;

    @GetMapping
    public ResponseEntity<DailyBasketDto> getMyBasket(@AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = TenantAccessGuard.ownCommunityId(principal);
        return ResponseEntity.ok(dailyBasketService.getOrCreateUserBasket(principal.getId(), communityId));
    }

    @PutMapping
    public ResponseEntity<DailyBasketDto> updateBasketConfig(
            @RequestBody DailyBasketDto dto,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = TenantAccessGuard.ownCommunityId(principal);
        return ResponseEntity.ok(dailyBasketService.updateBasketConfig(principal.getId(), communityId, dto));
    }

    @PostMapping("/items")
    public ResponseEntity<DailyBasketItemDto> addItem(
            @Valid @RequestBody BasketItemRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = TenantAccessGuard.ownCommunityId(principal);
        return ResponseEntity.ok(dailyBasketService.addItem(principal.getId(), communityId, request));
    }

    @PutMapping("/items/{itemId}")
    public ResponseEntity<DailyBasketItemDto> updateItem(
            @PathVariable Long itemId,
            @Valid @RequestBody BasketItemRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = TenantAccessGuard.ownCommunityId(principal);
        return ResponseEntity.ok(dailyBasketService.updateItem(principal.getId(), communityId, itemId, request));
    }

    @DeleteMapping("/items/{itemId}")
    public ResponseEntity<Void> removeItem(
            @PathVariable Long itemId,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = TenantAccessGuard.ownCommunityId(principal);
        dailyBasketService.removeItem(principal.getId(), communityId, itemId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/pause")
    public ResponseEntity<DailyBasketDto> pauseBasket(
            @Valid @RequestBody VacationPauseRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = TenantAccessGuard.ownCommunityId(principal);
        return ResponseEntity.ok(dailyBasketService.pauseBasket(principal.getId(), communityId, request));
    }

    @PostMapping("/resume")
    public ResponseEntity<DailyBasketDto> resumeBasket(@AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = TenantAccessGuard.ownCommunityId(principal);
        return ResponseEntity.ok(dailyBasketService.resumeBasket(principal.getId(), communityId));
    }

    @GetMapping("/today-pass")
    public ResponseEntity<DeliveryPassDto> getTodayPass(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = TenantAccessGuard.ownCommunityId(principal);
        DeliveryPassDto pass = dailyBasketService.getTodayDeliveryPass(principal.getId(), communityId, date);
        return pass != null ? ResponseEntity.ok(pass) : ResponseEntity.noContent().build();
    }

    @GetMapping("/orders/lookup")
    public ResponseEntity<DeliveryPassDto> lookupOrder(
            @RequestParam(name = "query", required = false) String query,
            @RequestParam(name = "tokenOrNumber", required = false) String tokenOrNumber,
            @AuthenticationPrincipal UserPrincipal principal) {
        String lookupKey = (query != null && !query.isBlank()) ? query : tokenOrNumber;
        if (lookupKey == null || lookupKey.isBlank()) {
            throw new com.manacommunity.api.exception.InvalidInputException("Order number or QR token is required for lookup.");
        }
        return ResponseEntity.ok(dailyBasketService.lookupOrderByTokenOrNumber(lookupKey, principal));
    }

    @PostMapping("/handover/verify")
    public ResponseEntity<DeliveryPassDto> verifyHandover(
            @Valid @RequestBody HandoverVerifyRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(dailyBasketService.verifyDeliveryHandover(request, principal));
    }
}
