package com.manacommunity.api.fresh.security;

import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.api.commerce.core.repository.CommerceOrderItemRepository;
import com.manacommunity.api.commerce.core.repository.CommerceOrderRepository;
import com.manacommunity.api.fresh.dispatch.repository.FreshDeliveryItemRepository;
import com.manacommunity.api.fresh.dispatch.repository.FreshPurchaseOrderRepository;
import com.manacommunity.api.fresh.fulfilment.model.FreshFulfilmentGroup;
import com.manacommunity.api.fresh.fulfilment.repository.FreshFulfilmentGroupRepository;
import com.manacommunity.api.fresh.fulfilment.repository.FreshFulfilmentItemRepository;
import com.manacommunity.api.fresh.processing.repository.FreshProcessingBatchRepository;
import com.manacommunity.api.fresh.vendor.model.VendorStaffRole;
import com.manacommunity.api.fresh.vendor.repository.FreshVendorCapabilityRepository;
import com.manacommunity.api.fresh.vendor.repository.FreshVendorDocumentRepository;
import com.manacommunity.api.fresh.vendor.repository.FreshVendorStaffRepository;
import com.manacommunity.api.vendor.commerce.model.VendorProduct;
import com.manacommunity.api.vendor.commerce.repository.VendorProductRepository;
import com.manacommunity.api.vendor.repository.VmsVendorRepository;
import com.manacommunity.common.security.TenantAccessGuard;
import com.manacommunity.common.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Spring Security evaluator bean used in `@PreAuthorize` SpEL expressions
 * to enforce multi-tenant vendor data isolation and role boundaries.
 *
 * <p>Two rules run through all of it. Vendor access comes from an active {@code FreshVendorStaff}
 * record, never from the global VENDOR role, which says nothing about <em>which</em> vendor. ADMIN and
 * COMMUNITY_ADMIN are roles inside one community: they reach vendors registered there and orders
 * placed there. Only SUPER_ADMIN crosses communities.
 */
@Slf4j
@Component("freshSecurity")
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FreshSecurityEvaluator {

    /** Vendor code on daily basket orders, which are all cooked by one shared kitchen. */
    private static final String SHARED_KITCHEN = "VND-FRESH-KITCHEN";

    private final FreshVendorStaffRepository staffRepository;
    private final VmsVendorRepository vendorRepository;
    private final VendorProductRepository productRepository;
    private final FreshVendorCapabilityRepository capabilityRepository;
    private final FreshVendorDocumentRepository documentRepository;
    private final FreshProcessingBatchRepository processingBatchRepository;
    private final FreshPurchaseOrderRepository purchaseOrderRepository;
    private final FreshDeliveryItemRepository deliveryItemRepository;
    private final FreshFulfilmentGroupRepository groupRepository;
    private final FreshFulfilmentItemRepository fulfilmentItemRepository;
    private final com.manacommunity.api.fresh.weight.repository.FreshWeightAdjustmentLogRepository weightLogRepository;
    private final CommerceOrderRepository orderRepository;
    private final CommerceOrderItemRepository orderItemRepository;

    @Value("${app.food.fresh-kitchen-vendor-id:}")
    private Long sharedKitchenVendorId;

    // ── vendors ──────────────────────────────────────────────────────────────

    /** Active staff of the vendor, or an admin of the community the vendor is registered in. */
    public boolean isVendorStaff(UserPrincipal principal, Long vendorId) {
        return isActiveStaff(principal, vendorId) || isVendorAdmin(principal, vendorId);
    }

    /** Active staff holding one of the roles, or an admin of the community the vendor is registered in. */
    public boolean hasVendorRole(UserPrincipal principal, Long vendorId, String... roleNames) {
        return holdsRole(principal, vendorId, roleNames) || isVendorAdmin(principal, vendorId);
    }

    /** An admin of the community the vendor is registered in. */
    public boolean isVendorAdmin(UserPrincipal principal, Long vendorId) {
        if (principal == null || vendorId == null) {
            return false;
        }
        return TenantAccessGuard.isSuperAdmin(principal) || vendorRepository.findById(vendorId)
                .map(vendor -> vendor.getCommunity() != null
                        && isCommunityAdmin(principal, vendor.getCommunity().getId()))
                .orElse(false);
    }

    public boolean reviewsCapability(UserPrincipal principal, Long capabilityId) {
        return TenantAccessGuard.isSuperAdmin(principal) || capabilityRepository.findById(capabilityId)
                .map(c -> isVendorAdmin(principal, c.getVendor().getId())).orElse(false);
    }

    public boolean reviewsDocument(UserPrincipal principal, Long documentId) {
        return TenantAccessGuard.isSuperAdmin(principal) || documentRepository.findById(documentId)
                .map(d -> isVendorAdmin(principal, d.getVendor().getId())).orElse(false);
    }

    public boolean isCommunityAdmin(UserPrincipal principal, Long communityId) {
        if (principal == null) {
            return false;
        }
        return TenantAccessGuard.isSuperAdmin(principal)
                || (communityId != null && communityId.equals(principal.getCommunityId())
                && (hasRole(principal, "ADMIN") || hasRole(principal, "COMMUNITY_ADMIN")));
    }

    // ── what a vendor makes ──────────────────────────────────────────────────

    /** Staff of the product's vendor; with role names, only staff holding one of them. */
    public boolean managesProduct(UserPrincipal principal, Long productId, String... roleNames) {
        if (principal == null || productId == null) {
            return false;
        }
        if (TenantAccessGuard.isSuperAdmin(principal)) {
            return true;
        }
        VendorProduct product = productRepository.findById(productId).orElse(null);
        if (product == null) {
            return false;
        }
        if (product.getVendor() != null) {
            return worksFor(principal, product.getVendor().getId(), roleNames);
        }
        return (product.getVendorUser() != null && principal.getId().equals(product.getVendorUser().getId()))
                || (product.getCommunity() != null && isCommunityAdmin(principal, product.getCommunity().getId()));
    }

    /** Commission and price approval: an admin of the community the vendor is registered in, never vendor staff. */
    public boolean managesPlatformTerms(UserPrincipal principal, Long productId) {
        return TenantAccessGuard.isSuperAdmin(principal) || (productId != null && productRepository.findById(productId)
                .map(p -> p.getVendor() != null
                        ? isVendorAdmin(principal, p.getVendor().getId())
                        : p.getCommunity() != null && isCommunityAdmin(principal, p.getCommunity().getId()))
                .orElse(false));
    }

    /** Keeps the rows whose product the caller manages. */
    public <T> List<T> onlyManagedProducts(UserPrincipal principal, Collection<T> rows, Function<T, Long> productId) {
        Map<Long, Boolean> known = new HashMap<>();
        return rows.stream()
                .filter(row -> known.computeIfAbsent(productId.apply(row), id -> managesProduct(principal, id)))
                .toList();
    }

    public boolean handlesProcessingBatch(UserPrincipal principal, Long batchId, String... roleNames) {
        return TenantAccessGuard.isSuperAdmin(principal) || processingBatchRepository.findById(batchId)
                .map(b -> worksFor(principal, b.getVendor().getId(), roleNames)).orElse(false);
    }

    public boolean handlesPurchaseOrder(UserPrincipal principal, Long purchaseOrderId, String... roleNames) {
        return TenantAccessGuard.isSuperAdmin(principal) || purchaseOrderRepository.findById(purchaseOrderId)
                .map(po -> worksFor(principal, po.getVendor().getId(), roleNames)).orElse(false);
    }

    /** Fresh kitchen records name their vendor by code: a vendor id, or the shared kitchen's code. */
    public boolean operatesKitchen(UserPrincipal principal, String vendorCode) {
        Long vendorId = kitchenVendorId(vendorCode);
        return vendorId != null ? isVendorStaff(principal, vendorId) : TenantAccessGuard.isSuperAdmin(principal);
    }

    // ── orders ───────────────────────────────────────────────────────────────

    /** An admin of the order's community, or staff of a vendor supplying part of it. */
    public boolean handlesOrder(UserPrincipal principal, Long orderId) {
        if (principal == null || orderId == null) {
            return false;
        }
        CommerceOrder order = orderRepository.findById(orderId).orElse(null);
        if (order == null) {
            return TenantAccessGuard.isSuperAdmin(principal);
        }
        return isCommunityAdmin(principal, communityOf(order))
                || isActiveStaff(principal, kitchenVendorId(order.getVendorId()))
                || orderItemRepository.findByOrderId(orderId).stream()
                        .map(item -> numeric(item.getProductId()))
                        .anyMatch(productId -> productId != null && productRepository.findById(productId)
                                .map(p -> p.getVendor() != null && isActiveStaff(principal, p.getVendor().getId()))
                                .orElse(false));
    }

    public boolean isBuyer(UserPrincipal principal, Long orderId) {
        return principal != null && orderId != null && orderRepository.findById(orderId)
                .map(order -> isBuyer(principal, order)).orElse(false);
    }

    /** An admin of the order's community, or staff of the vendor packing this group. */
    public boolean handlesGroup(UserPrincipal principal, Long groupId) {
        return principal != null && groupId != null && groupRepository.findById(groupId)
                .map(group -> handles(principal, group))
                .orElseGet(() -> TenantAccessGuard.isSuperAdmin(principal));
    }

    /** Those handling the group, its buyer, and delivery partners of the order's community. */
    public boolean seesGroup(UserPrincipal principal, Long groupId) {
        if (handlesGroup(principal, groupId)) {
            return true;
        }
        return principal != null && groupRepository.findById(groupId)
                .map(FreshFulfilmentGroup::getOrder)
                .map(order -> isBuyer(principal, order) || isDeliveryPartnerIn(principal, communityOf(order)))
                .orElse(false);
    }

    public boolean handlesFulfilmentItem(UserPrincipal principal, Long itemId) {
        return principal != null && itemId != null && fulfilmentItemRepository.findById(itemId)
                .map(item -> handles(principal, item.getFulfilmentGroup()))
                .orElseGet(() -> TenantAccessGuard.isSuperAdmin(principal));
    }

    public boolean handlesWeightAdjustment(UserPrincipal principal, Long adjustmentId) {
        return principal != null && adjustmentId != null && weightLogRepository.findById(adjustmentId)
                .map(entry -> handles(principal, entry.getFulfilmentItem().getFulfilmentGroup()))
                .orElseGet(() -> TenantAccessGuard.isSuperAdmin(principal));
    }

    /** The assigned runner, an admin of the community, or staff of a vendor on the order. */
    public boolean deliversItem(UserPrincipal principal, Long deliveryItemId) {
        return principal != null && deliveryItemRepository.findById(deliveryItemId)
                .map(item -> {
                    var batch = item.getDeliveryBatch();
                    return isCommunityAdmin(principal, batch.getCommunity().getId())
                            || (batch.getAssignedRunner() != null
                            && principal.getId().equals(batch.getAssignedRunner().getId()))
                            || handlesOrder(principal, item.getCommerceOrderId());
                })
                .orElseGet(() -> TenantAccessGuard.isSuperAdmin(principal));
    }

    /** Who may hand a daily basket order over: kitchen staff, the community's admins and its delivery partners. */
    public boolean deliversBasket(UserPrincipal principal, String vendorCode, Long communityId) {
        return isCommunityAdmin(principal, communityId)
                || isActiveStaff(principal, kitchenVendorId(vendorCode))
                || isDeliveryPartnerIn(principal, communityId);
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    private boolean handles(UserPrincipal principal, FreshFulfilmentGroup group) {
        CommerceOrder order = group.getOrder();
        Long vendorId = group.getVendor() != null ? group.getVendor().getId() : kitchenVendorId(order.getVendorId());
        return isActiveStaff(principal, vendorId) || isCommunityAdmin(principal, communityOf(order));
    }

    private boolean worksFor(UserPrincipal principal, Long vendorId, String... roleNames) {
        return roleNames == null || roleNames.length == 0
                ? isVendorStaff(principal, vendorId)
                : hasVendorRole(principal, vendorId, roleNames);
    }

    private boolean isActiveStaff(UserPrincipal principal, Long vendorId) {
        return principal != null && vendorId != null
                && staffRepository.existsByVendorIdAndUserIdAndIsActiveTrue(vendorId, principal.getId());
    }

    private boolean holdsRole(UserPrincipal principal, Long vendorId, String... roleNames) {
        if (principal == null || vendorId == null || roleNames == null) {
            return false;
        }
        for (String roleName : roleNames) {
            try {
                VendorStaffRole role = VendorStaffRole.valueOf(roleName);
                if (staffRepository.existsByVendorIdAndUserIdAndVendorRoleAndIsActiveTrue(vendorId, principal.getId(), role)) {
                    return true;
                }
            } catch (IllegalArgumentException ignored) {
                log.warn("Unknown VendorStaffRole requested: {}", roleName);
            }
        }
        return false;
    }

    private Long kitchenVendorId(String vendorCode) {
        return SHARED_KITCHEN.equals(vendorCode) ? sharedKitchenVendorId : numeric(vendorCode);
    }

    private static Long numeric(String value) {
        try {
            return value == null ? null : Long.valueOf(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Long communityOf(CommerceOrder order) {
        return order.getCommunity() != null ? order.getCommunity().getId() : null;
    }

    private static boolean isBuyer(UserPrincipal principal, CommerceOrder order) {
        return order.getBuyer() != null && principal.getId().equals(order.getBuyer().getId());
    }

    private static boolean isDeliveryPartnerIn(UserPrincipal principal, Long communityId) {
        return principal != null && communityId != null && communityId.equals(principal.getCommunityId())
                && hasRole(principal, "DELIVERY_PARTNER");
    }

    private static boolean hasRole(UserPrincipal principal, String role) {
        return principal.getAuthorities().stream().anyMatch(a -> ("ROLE_" + role).equals(a.getAuthority()));
    }
}
