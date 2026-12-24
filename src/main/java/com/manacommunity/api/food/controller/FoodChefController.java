package com.manacommunity.api.food.controller;

import com.manacommunity.common.exception.ResourceNotFoundException;
import com.manacommunity.api.food.model.FoodChefProfile;
import com.manacommunity.api.food.repository.FoodChefProfileRepository;
import com.manacommunity.common.security.TenantAccessGuard;
import com.manacommunity.common.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Objects;

@RestController
@RequestMapping("/api/food/chefs")
@RequiredArgsConstructor
public class FoodChefController {

    private final FoodChefProfileRepository chefRepository;

    @GetMapping
    public ResponseEntity<Page<FoodChefProfile>> getChefs(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(chefRepository.findByCommunityIdAndIsActiveTrue(
                TenantAccessGuard.resolveCommunityId(principal, communityId), pageable));
    }

    @GetMapping("/{userId}")
    public ResponseEntity<FoodChefProfile> getChefByUserId(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long userId) {
        FoodChefProfile profile = chefRepository.findByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Chef profile not found for user: " + userId));
        TenantAccessGuard.assertSameCommunity(principal, profile.getCommunityId());
        return ResponseEntity.ok(profile);
    }

    /** Creates or updates the caller's own profile. Verification and hygiene rating are never self-declared. */
    @PostMapping
    public ResponseEntity<FoodChefProfile> saveChefProfile(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody FoodChefProfile request) {
        Long communityId = TenantAccessGuard.ownCommunityId(principal);
        FoodChefProfile profile = chefRepository.findByCommunityIdAndUserId(communityId, principal.getId())
                .orElseGet(() -> FoodChefProfile.builder()
                        .communityId(communityId)
                        .userId(principal.getId())
                        .hygieneRating(null)
                        .build());
        if (!Objects.equals(profile.getFssaiLicenseNumber(), request.getFssaiLicenseNumber())) {
            profile.setIsVerified(false);
        }
        profile.setChefName(request.getChefName());
        profile.setKitchenName(request.getKitchenName());
        profile.setFssaiLicenseNumber(request.getFssaiLicenseNumber());
        profile.setKitchenOpenTime(request.getKitchenOpenTime());
        profile.setKitchenCloseTime(request.getKitchenCloseTime());
        profile.setDailyPortionCapacity(request.getDailyPortionCapacity());
        profile.setSpecialties(request.getSpecialties());
        profile.setBio(request.getBio());
        if (request.getIsActive() != null) {
            profile.setIsActive(request.getIsActive());
        }
        return ResponseEntity.ok(chefRepository.save(profile));
    }

    @PostMapping("/{id}/verify")
    public ResponseEntity<FoodChefProfile> verifyChef(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestParam(defaultValue = "true") Boolean verified) {
        FoodChefProfile profile = chefRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Chef profile not found: " + id));
        TenantAccessGuard.assertManagerOf(principal, profile.getCommunityId());
        profile.setIsVerified(verified);
        return ResponseEntity.ok(chefRepository.save(profile));
    }
}