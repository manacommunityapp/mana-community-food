package com.manacommunity.api.food.controller;

import com.manacommunity.api.food.model.FoodRecipe;
import com.manacommunity.api.food.model.RecipeComment;
import com.manacommunity.api.food.service.FoodRecipeService;
import com.manacommunity.common.security.TenantAccessGuard;
import com.manacommunity.common.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/food/recipes")
@RequiredArgsConstructor
public class FoodRecipeController {

    private final FoodRecipeService recipeService;

    @GetMapping
    public ResponseEntity<Page<FoodRecipe>> getRecipes(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        Long communityId = TenantAccessGuard.ownCommunityId(principal);
        return ResponseEntity.ok(recipeService.getRecipes(page, size, communityId));
    }

    @GetMapping("/{id}")
    public ResponseEntity<FoodRecipe> getRecipeById(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {
        FoodRecipe recipe = recipeService.getRecipeById(id);
        TenantAccessGuard.assertSameCommunity(principal, recipe.getCommunityId());
        return ResponseEntity.ok(recipe);
    }

    @PostMapping
    public ResponseEntity<FoodRecipe> createRecipe(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody FoodRecipe recipe) {
        recipe.setCommunityId(TenantAccessGuard.ownCommunityId(principal));
        return ResponseEntity.ok(recipeService.createRecipe(principal.getId(), recipe));
    }

    @PostMapping("/{recipeId}/comments")
    public ResponseEntity<RecipeComment> addComment(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long recipeId,
            @RequestBody Map<String, String> body) {
        TenantAccessGuard.assertSameCommunity(principal, recipeService.getRecipeById(recipeId).getCommunityId());
        String text = body.get("text");
        return ResponseEntity.ok(recipeService.addComment(recipeId, principal.getId(), text));
    }
}

