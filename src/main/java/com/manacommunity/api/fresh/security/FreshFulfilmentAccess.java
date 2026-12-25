package com.manacommunity.api.fresh.security;

import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.api.fresh.fulfilment.model.FreshFulfilmentGroup;
import com.manacommunity.api.fresh.vendor.model.FreshVendorStaff;
import com.manacommunity.api.fresh.vendor.repository.FreshVendorStaffRepository;
import com.manacommunity.common.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;
import java.util.Set;

@Component
@RequiredArgsConstructor
public class FreshFulfilmentAccess {

    private static final Set<String> SOCIETY_ADMINS = Set.of("ROLE_ADMIN", "ROLE_COMMUNITY_ADMIN");

    private final FreshVendorStaffRepository staffRepository;

    public boolean isPlatformAdmin(UserPrincipal user) {
        return hasAny(user, Set.of("ROLE_SUPER_ADMIN"));
    }

    public boolean isAdminFor(UserPrincipal user, CommerceOrder order) {
        return isPlatformAdmin(user) || (hasAny(user, SOCIETY_ADMINS) && order != null && order.getCommunity() != null
                && Objects.equals(order.getCommunity().getId(), user.getCommunityId()));
    }

    public boolean isBuyer(UserPrincipal user, CommerceOrder order) {
        return user != null && user.getId() != null && order != null && order.getBuyer() != null
                && user.getId().equals(order.getBuyer().getId());
    }

    public Set<Long> vendorIds(UserPrincipal user) {
        if (user == null || user.getId() == null) return Set.of();
        List<FreshVendorStaff> jobs = staffRepository.findByUserIdAndIsActiveTrue(user.getId());
        return jobs.stream().map(job -> job.getVendor().getId()).collect(java.util.stream.Collectors.toSet());
    }

    public boolean isStaffOf(UserPrincipal user, FreshFulfilmentGroup group) {
        return user != null && user.getId() != null && group.getVendor() != null
                && staffRepository.existsByVendorIdAndUserIdAndIsActiveTrue(group.getVendor().getId(), user.getId());
    }

    public void requireCanManage(UserPrincipal user, FreshFulfilmentGroup group) {
        if (!isAdminFor(user, group.getOrder()) && !isStaffOf(user, group)) {
            throw new AccessDeniedException("This delivery belongs to another vendor.");
        }
    }

    private static boolean hasAny(UserPrincipal user, Set<String> roles) {
        return user != null && user.getAuthorities() != null
                && user.getAuthorities().stream().anyMatch(a -> roles.contains(a.getAuthority()));
    }
}
