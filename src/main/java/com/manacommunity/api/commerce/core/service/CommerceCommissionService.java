package com.manacommunity.api.commerce.core.service;

import com.manacommunity.api.commerce.core.model.CommerceCommissionRule;
import com.manacommunity.api.commerce.core.repository.CommerceCommissionRuleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

@Service
@RequiredArgsConstructor
public class CommerceCommissionService {

    private static final BigDecimal DEFAULT_FEE_PERCENT = BigDecimal.valueOf(2.5);

    private final CommerceCommissionRuleRepository ruleRepository;

    public BigDecimal getFeePercent(Long communityId, Long vendorUserId, String category) {
        List<CommerceCommissionRule> rules = vendorUserId != null
                ? ruleRepository.findApplicableRules(communityId, vendorUserId)
                : ruleRepository.findByCommunityIdAndActiveTrueOrderByPriorityAsc(communityId);

        if (vendorUserId != null) {
            for (CommerceCommissionRule r : rules) {
                if (r.getVendorUser() != null && r.getVendorUser().getId().equals(vendorUserId)) {
                    return r.getFeePercent();
                }
            }
        }
        if (category != null && !category.isBlank()) {
            for (CommerceCommissionRule r : rules) {
                if (r.getVendorUser() == null && category.equalsIgnoreCase(r.getCategory())) {
                    return r.getFeePercent();
                }
            }
        }
        for (CommerceCommissionRule r : rules) {
            if (r.getVendorUser() == null && (r.getCategory() == null || r.getCategory().isBlank())) {
                return r.getFeePercent();
            }
        }
        return DEFAULT_FEE_PERCENT;
    }

    public BigDecimal computeFeeAmount(BigDecimal gross, Long communityId, Long vendorUserId, String category) {
        BigDecimal pct = getFeePercent(communityId, vendorUserId, category);
        return gross.multiply(pct.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP))
                .setScale(2, RoundingMode.HALF_UP);
    }
}
