package com.manacommunity.api.fresh.dispatch.controller;

import com.manacommunity.api.fresh.dispatch.model.FreshVendorSettlement;
import com.manacommunity.api.fresh.dispatch.service.FreshAnalyticsSettlementService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/fresh/admin/analytics")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
public class FreshAnalyticsController {

    private final FreshAnalyticsSettlementService analyticsSettlementService;

    @GetMapping("/pnl")
    public ResponseEntity<Map<String, Object>> getPnlDashboard() {
        return ResponseEntity.ok(analyticsSettlementService.getPlatformPnlDashboard());
    }

    @PostMapping("/settlements/run-weekly")
    public ResponseEntity<List<FreshVendorSettlement>> runWeekly(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodEnd) {
        LocalDate end = periodEnd != null ? periodEnd : LocalDate.now().minusDays(1);
        LocalDate start = periodStart != null ? periodStart : end.minusDays(6);
        return ResponseEntity.ok(analyticsSettlementService.generateWeeklySettlements(start, end));
    }
}
