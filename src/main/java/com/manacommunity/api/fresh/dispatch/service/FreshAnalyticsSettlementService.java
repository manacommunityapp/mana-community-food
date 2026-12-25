package com.manacommunity.api.fresh.dispatch.service;

import com.manacommunity.api.commerce.core.service.CommerceCommissionService;
import com.manacommunity.api.fresh.catalog.model.BusinessModel;
import com.manacommunity.api.fresh.dispatch.model.FreshVendorSettlement;
import com.manacommunity.api.fresh.dispatch.model.SettlementStatus;
import com.manacommunity.api.fresh.dispatch.repository.FreshVendorSettlementRepository;
import com.manacommunity.api.fresh.fulfilment.model.FreshFulfilmentGroup;
import com.manacommunity.api.fresh.fulfilment.model.FulfilmentGroupStatus;
import com.manacommunity.api.fresh.fulfilment.repository.FreshFulfilmentGroupRepository;
import com.manacommunity.api.vendor.entity.VmsVendor;
import com.manacommunity.api.vendor.repository.VmsVendorRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class FreshAnalyticsSettlementService {

    private static final BigDecimal TDS_RATE = new BigDecimal("0.01");
    private static final BigDecimal GST_ON_COMMISSION_RATE = new BigDecimal("0.18");

    private final FreshFulfilmentGroupRepository groupRepository;
    private final FreshVendorSettlementRepository settlementRepository;
    private final VmsVendorRepository vendorRepository;
    private final CommerceCommissionService commissionService;

    @Scheduled(cron = "0 0 2 * * MON", zone = "Asia/Kolkata")
    @Transactional
    public List<FreshVendorSettlement> runWeeklySettlements() {
        LocalDate end = LocalDate.now(ZoneId.of("Asia/Kolkata")).minusDays(1);
        LocalDate start = end.minusDays(6);
        return generateWeeklySettlements(start, end);
    }

    @Transactional
    public List<FreshVendorSettlement> generateWeeklySettlements(LocalDate periodStart, LocalDate periodEnd) {
        Instant from = periodStart.atStartOfDay(ZoneId.of("Asia/Kolkata")).toInstant();
        Instant to = periodEnd.plusDays(1).atStartOfDay(ZoneId.of("Asia/Kolkata")).toInstant();

        List<FreshFulfilmentGroup> delivered = groupRepository.findByStatus(FulfilmentGroupStatus.DELIVERED).stream()
                .filter(g -> g.getVendor() != null)
                .filter(g -> g.getDeliveredAt() != null && !g.getDeliveredAt().isBefore(from) && g.getDeliveredAt().isBefore(to))
                .toList();

        Map<Long, List<FreshFulfilmentGroup>> byVendor = new LinkedHashMap<>();
        for (FreshFulfilmentGroup g : delivered) {
            byVendor.computeIfAbsent(g.getVendor().getId(), k -> new ArrayList<>()).add(g);
        }

        List<FreshVendorSettlement> created = new ArrayList<>();
        for (Map.Entry<Long, List<FreshFulfilmentGroup>> entry : byVendor.entrySet()) {
            VmsVendor vendor = vendorRepository.findById(entry.getKey()).orElse(null);
            if (vendor == null) continue;

            BigDecimal gross = entry.getValue().stream()
                    .map(FreshFulfilmentGroup::getSubtotalAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            Long communityId = vendor.getCommunity() != null ? vendor.getCommunity().getId() : 1L;
            Long vendorUserId = vendor.getUser() != null ? vendor.getUser().getId() : null;
            BigDecimal commPct = commissionService.getFeePercent(communityId, vendorUserId, "FRESH");
            BigDecimal commission = gross.multiply(commPct).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
            BigDecimal tds = gross.multiply(TDS_RATE).setScale(2, RoundingMode.HALF_UP);
            BigDecimal gstOnComm = commission.multiply(GST_ON_COMMISSION_RATE).setScale(2, RoundingMode.HALF_UP);
            BigDecimal net = gross.subtract(commission).subtract(tds).subtract(gstOnComm);

            String ref = "WKSTL-" + periodEnd + "-V" + vendor.getId();
            if (settlementRepository.findBySettlementReference(ref).isPresent()) continue;

            FreshVendorSettlement s = FreshVendorSettlement.builder()
                    .settlementReference(ref)
                    .vendor(vendor)
                    .businessModel(BusinessModel.MARKETPLACE.name())
                    .settlementPeriodStart(periodStart)
                    .settlementPeriodEnd(periodEnd)
                    .grossSalesAmount(gross)
                    .manaCommissionAmount(commission)
                    .tdsDeductedAmount(tds)
                    .gstOnCommissionAmount(gstOnComm)
                    .netPayableAmount(net)
                    .status(SettlementStatus.PENDING)
                    .build();
            created.add(settlementRepository.save(s));
        }
        return created;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getPlatformPnlDashboard() {
        List<FreshVendorSettlement> all = settlementRepository.findAll();

        BigDecimal gmv = BigDecimal.ZERO;
        BigDecimal totalCommissions = BigDecimal.ZERO;
        BigDecimal totalOnePMargin = BigDecimal.ZERO;
        BigDecimal totalDeliveryFees = BigDecimal.ZERO;
        BigDecimal totalReturns = BigDecimal.ZERO;
        BigDecimal totalPenalties = BigDecimal.ZERO;

        Map<Long, Map<String, Object>> vendorPnl = new LinkedHashMap<>();
        for (FreshVendorSettlement s : all) {
            gmv = gmv.add(nz(s.getGrossSalesAmount()));
            totalCommissions = totalCommissions.add(nz(s.getManaCommissionAmount()));
            totalOnePMargin = totalOnePMargin.add(nz(s.getOnePMarginAmount()));
            totalDeliveryFees = totalDeliveryFees.add(nz(s.getDeliveryFeesCollected()));
            totalReturns = totalReturns.add(nz(s.getReturnsAmount()));
            totalPenalties = totalPenalties.add(nz(s.getPenaltiesAmount()));

            if (s.getVendor() != null) {
                Long vid = s.getVendor().getId();
                vendorPnl.computeIfAbsent(vid, k -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("vendorId", vid);
                    row.put("vendorName", s.getVendor().getBusinessName());
                    row.put("grossSales", BigDecimal.ZERO);
                    row.put("commission", BigDecimal.ZERO);
                    row.put("netPayable", BigDecimal.ZERO);
                    return row;
                });
                Map<String, Object> row = vendorPnl.get(vid);
                row.put("grossSales", ((BigDecimal) row.get("grossSales")).add(nz(s.getGrossSalesAmount())));
                row.put("commission", ((BigDecimal) row.get("commission")).add(nz(s.getManaCommissionAmount())));
                row.put("netPayable", ((BigDecimal) row.get("netPayable")).add(nz(s.getNetPayableAmount())));
            }
        }

        BigDecimal estimatedDeliveryCost = totalDeliveryFees.multiply(new BigDecimal("0.75")).setScale(2, RoundingMode.HALF_UP);
        BigDecimal platformRevenue = totalCommissions.add(totalOnePMargin).add(totalDeliveryFees).subtract(estimatedDeliveryCost);
        BigDecimal takeRatePct = gmv.compareTo(BigDecimal.ZERO) > 0
                ? platformRevenue.multiply(BigDecimal.valueOf(100)).divide(gmv, 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;

        Map<String, Object> dashboard = new LinkedHashMap<>();
        dashboard.put("gmv", gmv);
        dashboard.put("platformRevenue", platformRevenue);
        dashboard.put("takeRatePercent", takeRatePct);
        dashboard.put("totalCommissions", totalCommissions);
        dashboard.put("totalOnePMargin", totalOnePMargin);
        dashboard.put("totalDeliveryFeesCollected", totalDeliveryFees);
        dashboard.put("estimatedDeliveryCost", estimatedDeliveryCost);
        dashboard.put("totalReturns", totalReturns);
        dashboard.put("totalPenalties", totalPenalties);
        dashboard.put("vendorPnl", new ArrayList<>(vendorPnl.values()));
        return dashboard;
    }

    private BigDecimal nz(BigDecimal v) {
        return v != null ? v : BigDecimal.ZERO;
    }
}
