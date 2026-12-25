package com.manacommunity.api.fresh.dispatch.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.api.commerce.core.model.CommerceOrderStatus;
import com.manacommunity.api.fresh.dispatch.model.FreshDeliveryRoute;
import com.manacommunity.api.fresh.dispatch.model.FreshVendorPicklist;
import com.manacommunity.api.fresh.dispatch.repository.FreshDeliveryRouteRepository;
import com.manacommunity.api.fresh.dispatch.repository.FreshVendorPicklistRepository;
import com.manacommunity.api.fresh.fulfilment.model.FreshFulfilmentGroup;
import com.manacommunity.api.fresh.fulfilment.model.FreshFulfilmentItem;
import com.manacommunity.api.fresh.fulfilment.repository.FreshFulfilmentGroupRepository;
import com.manacommunity.api.vendor.entity.VmsVendor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class FreshManifestEngineService {

    private static final ZoneId IST_ZONE = ZoneId.of("Asia/Kolkata");

    private final FreshFulfilmentGroupRepository groupRepository;
    private final FreshVendorPicklistRepository picklistRepository;
    private final FreshDeliveryRouteRepository routeRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Scheduled(cron = "0 5 22 * * *", zone = "Asia/Kolkata")
    @Transactional
    public Map<String, Object> generateNightlyManifests() {
        LocalDate tomorrow = LocalDate.now(IST_ZONE).plusDays(1);
        return generateManifestsForDate(tomorrow);
    }

    @Transactional
    public Map<String, Object> generateManifestsForDate(LocalDate manifestDate) {
        List<FreshFulfilmentGroup> groups = groupRepository.findAll().stream()
                .filter(g -> g.getOrder() != null)
                .filter(g -> g.getOrder().getStatus() != CommerceOrderStatus.CANCELLED
                        && g.getOrder().getStatus() != CommerceOrderStatus.REFUNDED)
                .filter(g -> {
                    LocalDate est = g.getOrder().getEstimatedDeliveryDate();
                    return est == null || manifestDate.equals(est);
                })
                .toList();

        List<FreshVendorPicklist> picklists = buildVendorPicklists(manifestDate, groups);
        List<FreshDeliveryRoute> routes = buildDeliveryRoutes(manifestDate, groups);

        return Map.of(
                "manifestDate", manifestDate.toString(),
                "vendorPicklistsCount", picklists.size(),
                "deliveryRoutesCount", routes.size()
        );
    }

    public List<FreshVendorPicklist> getPicklistsForDate(LocalDate date) {
        return picklistRepository.findByManifestDateOrderByVendorIdAsc(date);
    }

    public List<FreshDeliveryRoute> getRoutesForDate(LocalDate date) {
        return routeRepository.findByManifestDateOrderByIdAsc(date);
    }

    @Transactional
    public FreshVendorPicklist updatePicklistItems(Long picklistId, String itemsJson) {
        FreshVendorPicklist p = picklistRepository.findById(picklistId)
                .orElseThrow(() -> new IllegalArgumentException("Picklist not found: " + picklistId));
        if (p.getOpsEditableUntil() != null && Instant.now().isAfter(p.getOpsEditableUntil())) {
            throw new IllegalStateException("Picklist is locked for dispatch and can no longer be edited.");
        }
        p.setItemsJson(itemsJson);
        p.setStatus("OPS_EDITED");
        return picklistRepository.save(p);
    }

    @Transactional
    public FreshDeliveryRoute updateDeliveryRouteStops(Long routeId, String routeStopsJson, String runnerName) {
        FreshDeliveryRoute route = routeRepository.findById(routeId)
                .orElseThrow(() -> new IllegalArgumentException("Delivery route not found: " + routeId));
        if (route.getOpsEditableUntil() != null && Instant.now().isAfter(route.getOpsEditableUntil())) {
            throw new IllegalStateException("Route is locked for dispatch and can no longer be edited.");
        }
        if (routeStopsJson != null) route.setRouteStopsJson(routeStopsJson);
        if (runnerName != null) route.setRunnerName(runnerName);
        route.setStatus("OPS_EDITED");
        return routeRepository.save(route);
    }

    private List<FreshVendorPicklist> buildVendorPicklists(LocalDate manifestDate, List<FreshFulfilmentGroup> groups) {
        Map<Long, List<FreshFulfilmentGroup>> byVendor = new LinkedHashMap<>();
        for (FreshFulfilmentGroup g : groups) {
            if (g.getVendor() != null) {
                byVendor.computeIfAbsent(g.getVendor().getId(), k -> new ArrayList<>()).add(g);
            }
        }

        Instant opsCutoff = Instant.now().plusSeconds(8 * 3600L);
        List<FreshVendorPicklist> saved = new ArrayList<>();

        for (Map.Entry<Long, List<FreshFulfilmentGroup>> entry : byVendor.entrySet()) {
            VmsVendor vendor = entry.getValue().get(0).getVendor();
            List<Map<String, Object>> lines = new ArrayList<>();
            Set<Long> orderIds = new LinkedHashSet<>();
            StringBuilder waMsg = new StringBuilder();
            StringBuilder pdfText = new StringBuilder();

            waMsg.append("*MANA Fresh Vendor Picklist (").append(manifestDate).append(")*\nVendor: ")
                    .append(vendor.getBusinessName()).append("\n");
            pdfText.append("MANA FRESH VENDOR PICKLIST\nDate: ").append(manifestDate)
                    .append("\nVendor: ").append(vendor.getBusinessName()).append("\n--------------------\n");

            for (FreshFulfilmentGroup g : entry.getValue()) {
                CommerceOrder order = g.getOrder();
                orderIds.add(order.getId());
                String customerName = order.getBuyer() != null ? order.getBuyer().getFullName() : "Resident";
                for (FreshFulfilmentItem item : g.getItems()) {
                    String title = item.getOrderItem() != null ? item.getOrderItem().getTitle() : "Fresh Item";
                    Map<String, Object> line = new LinkedHashMap<>();
                    line.put("orderId", order.getId());
                    line.put("orderNumber", order.getOrderNumber());
                    line.put("customerName", customerName);
                    line.put("itemName", title);
                    line.put("qty", item.getRequestedQuantity());
                    line.put("unit", item.getUnitOfMeasure());
                    lines.add(line);

                    waMsg.append("- #").append(order.getOrderNumber()).append(" | ").append(customerName)
                            .append(": ").append(title).append(" x ").append(item.getRequestedQuantity())
                            .append(" ").append(item.getUnitOfMeasure()).append("\n");
                    pdfText.append(String.format("%s | %s | %s x %s %s%n",
                            order.getOrderNumber(), customerName, title, item.getRequestedQuantity(), item.getUnitOfMeasure()));
                }
            }

            FreshVendorPicklist picklist = picklistRepository.findByVendorIdAndManifestDate(vendor.getId(), manifestDate)
                    .orElseGet(() -> FreshVendorPicklist.builder()
                            .picklistRef("PKL-" + manifestDate + "-V" + vendor.getId())
                            .vendor(vendor)
                            .manifestDate(manifestDate)
                            .build());
            picklist.setTotalOrders(orderIds.size());
            picklist.setTotalItems(lines.size());
            picklist.setItemsJson(toJson(lines));
            picklist.setWhatsappPayload(waMsg.toString());
            picklist.setWhatsappSentAt(Instant.now());
            picklist.setPdfContent(pdfText.toString());
            picklist.setOpsEditableUntil(opsCutoff);
            picklist.setStatus("DISPATCHED_TO_VENDOR_WHATSAPP");
            saved.add(picklistRepository.save(picklist));
        }
        return saved;
    }

    private List<FreshDeliveryRoute> buildDeliveryRoutes(LocalDate manifestDate, List<FreshFulfilmentGroup> groups) {
        Map<String, List<FreshFulfilmentGroup>> byCommunitySlot = new LinkedHashMap<>();
        for (FreshFulfilmentGroup g : groups) {
            CommerceOrder o = g.getOrder();
            Long cid = o.getCommunity() != null ? o.getCommunity().getId() : 0L;
            String slot = o.getPickupSlot() != null ? o.getPickupSlot() : "06:00_08:00";
            byCommunitySlot.computeIfAbsent(cid + "|" + slot, k -> new ArrayList<>()).add(g);
        }

        Instant opsCutoff = Instant.now().plusSeconds(8 * 3600L);
        List<FreshDeliveryRoute> saved = new ArrayList<>();

        for (Map.Entry<String, List<FreshFulfilmentGroup>> entry : byCommunitySlot.entrySet()) {
            List<FreshFulfilmentGroup> slotGroups = entry.getValue();
            List<StopNode> nodes = new ArrayList<>();
            Map<Long, Long> orderIdByGroupId = new HashMap<>();
            BigDecimal codTotal = BigDecimal.ZERO;

            for (FreshFulfilmentGroup g : slotGroups) {
                CommerceOrder o = g.getOrder();
                orderIdByGroupId.put(g.getId(), o.getId());
                boolean isCod = "COD".equalsIgnoreCase(o.getPaymentMethod());
                BigDecimal codAmount = isCod ? (o.getTotalAmount() != null ? o.getTotalAmount() : BigDecimal.ZERO) : BigDecimal.ZERO;
                codTotal = codTotal.add(codAmount);

                String addr = o.getDeliveryAddress() != null ? o.getDeliveryAddress() : "Tower A - 101";
                int[] coords = parseTowerFloorFlat(addr);
                nodes.add(new StopNode(
                        g.getId(), o.getOrderNumber(),
                        o.getBuyer() != null ? o.getBuyer().getFullName() : "Resident",
                        addr, isCod, codAmount,
                        o.getNotes() != null ? o.getNotes() : "Ring doorbell on arrival",
                        o.getPickupSlot() != null ? o.getPickupSlot() : "06:00_08:00",
                        coords[0], coords[1]
                ));
            }

            List<StopNode> ordered = optimizeNearestNeighborTsp(nodes);
            List<Map<String, Object>> stopsPayload = new ArrayList<>();
            for (int i = 0; i < ordered.size(); i++) {
                StopNode n = ordered.get(i);
                Map<String, Object> s = new LinkedHashMap<>();
                s.put("sequence", i + 1);
                s.put("fulfilmentGroupId", n.groupId);
                s.put("orderId", orderIdByGroupId.get(n.groupId));
                s.put("orderNumber", n.orderNumber);
                s.put("residentName", n.residentName);
                s.put("address", n.address);
                s.put("isCod", n.isCod);
                s.put("cashToCollect", n.cashToCollect);
                s.put("specialInstructions", n.specialInstructions);
                s.put("timeSlot", n.timeSlot);
                stopsPayload.add(s);
            }

            CommerceOrder firstOrder = slotGroups.get(0).getOrder();
            String slotLabel = firstOrder.getPickupSlot() != null ? firstOrder.getPickupSlot() : "06:00_08:00";
            String routeRef = "RTE-" + manifestDate + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();

            FreshDeliveryRoute route = FreshDeliveryRoute.builder()
                    .routeRef(routeRef)
                    .community(firstOrder.getCommunity())
                    .runnerName("Assigned Runner")
                    .manifestDate(manifestDate)
                    .slotLabel(slotLabel)
                    .totalStops(ordered.size())
                    .codCashToCollect(codTotal)
                    .routeStopsJson(toJson(stopsPayload))
                    .opsEditableUntil(opsCutoff)
                    .build();
            saved.add(routeRepository.save(route));
        }
        return saved;
    }

    public List<StopNode> optimizeNearestNeighborTsp(List<StopNode> stops) {
        List<StopNode> remaining = new ArrayList<>(stops);
        List<StopNode> ordered = new ArrayList<>(stops.size());
        int curTower = 0;
        int curUnit = 0;
        while (!remaining.isEmpty()) {
            StopNode best = null;
            int bestIdx = -1;
            double bestDist = Double.MAX_VALUE;
            for (int i = 0; i < remaining.size(); i++) {
                StopNode c = remaining.get(i);
                double d = Math.abs(c.towerRank - curTower) * 100.0 + Math.abs(c.unitNumber - curUnit);
                if (d < bestDist) {
                    bestDist = d;
                    best = c;
                    bestIdx = i;
                }
            }
            ordered.add(best);
            curTower = best.towerRank;
            curUnit = best.unitNumber;
            remaining.remove(bestIdx);
        }
        return ordered;
    }

    private int[] parseTowerFloorFlat(String addr) {
        int tower = 1;
        int unit = 101;
        String lower = addr.toUpperCase();
        for (char c = 'A'; c <= 'Z'; c++) {
            if (lower.contains("TOWER " + c) || lower.contains("BLOCK " + c) || lower.startsWith(c + "-")) {
                tower = (c - 'A') + 1;
                break;
            }
        }
        var m = java.util.regex.Pattern.compile("(\\d{3,4})").matcher(lower);
        if (m.find()) {
            unit = Integer.parseInt(m.group(1));
        }
        return new int[]{tower, unit};
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "[]";
        }
    }

    public record StopNode(
            Long groupId, String orderNumber, String residentName, String address,
            boolean isCod, BigDecimal cashToCollect, String specialInstructions, String timeSlot,
            int towerRank, int unitNumber
    ) {}
}
