package com.manacommunity.api.fresh.inventory.service;

import com.manacommunity.api.commerce.core.model.CommerceOrderItem;
import com.manacommunity.api.commerce.core.repository.CommerceOrderItemRepository;
import com.manacommunity.api.food.entity.ProductSubstitute;
import com.manacommunity.api.food.repository.ProductSubstituteRepository;
import com.manacommunity.api.fresh.city.model.FreshFulfilmentLocation;
import com.manacommunity.api.fresh.city.model.FulfilmentLocationType;
import com.manacommunity.api.fresh.city.repository.FreshFulfilmentLocationRepository;
import com.manacommunity.api.fresh.inventory.model.FreshProductStock;
import com.manacommunity.api.fresh.inventory.model.FreshReplenishmentSuggestion;
import com.manacommunity.api.fresh.inventory.model.FreshStockReservation;
import com.manacommunity.api.fresh.inventory.model.FreshStockTransfer;
import com.manacommunity.api.fresh.inventory.repository.FreshProductStockRepository;
import com.manacommunity.api.fresh.inventory.repository.FreshReplenishmentSuggestionRepository;
import com.manacommunity.api.fresh.inventory.repository.FreshStockReservationRepository;
import com.manacommunity.api.fresh.inventory.repository.FreshStockTransferRepository;
import com.manacommunity.api.vendor.commerce.model.VendorProduct;
import com.manacommunity.api.vendor.commerce.repository.VendorProductRepository;
import com.manacommunity.common.model.Community;
import com.manacommunity.common.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class FreshProductStockService {

    private static final int RESERVATION_TTL_MINUTES = 10;

    private final FreshProductStockRepository stockRepository;
    private final FreshStockReservationRepository reservationRepository;
    private final FreshStockTransferRepository transferRepository;
    private final FreshReplenishmentSuggestionRepository replenishmentRepository;
    private final FreshFulfilmentLocationRepository locationRepository;
    private final VendorProductRepository vendorProductRepository;
    private final ProductSubstituteRepository substituteRepository;
    private final CommerceOrderItemRepository orderItemRepository;

    public List<FreshProductStock> getStockForSku(String skuId) {
        return stockRepository.findBySkuId(skuId);
    }

    public List<FreshProductStock> getStockByLocation(Long locationId) {
        return stockRepository.findByLocationId(locationId);
    }

    @Transactional
    public FreshProductStock upsertStock(String skuId, Long vendorProductId, Long locationId,
                                         BigDecimal availableQty, BigDecimal damagedQty, Instant expiryAt) {
        FreshFulfilmentLocation location = locationRepository.findById(locationId)
                .orElseThrow(() -> new IllegalArgumentException("Fulfilment location not found: " + locationId));
        VendorProduct vp = vendorProductId != null
                ? vendorProductRepository.findById(vendorProductId).orElse(null)
                : null;

        FreshProductStock stock = stockRepository.findBySkuIdAndLocationId(skuId, locationId)
                .orElseGet(() -> FreshProductStock.builder()
                        .skuId(skuId)
                        .location(location)
                        .vendorProduct(vp)
                        .build());
        if (vp != null) stock.setVendorProduct(vp);
        if (availableQty != null) stock.setAvailableQty(availableQty);
        if (damagedQty != null) stock.setDamagedQty(damagedQty);
        if (expiryAt != null) stock.setExpiryAt(expiryAt);
        return stockRepository.save(stock);
    }

    @Transactional
    public FreshStockReservation reserveStock(AppUser user, String skuId, Long locationId, BigDecimal qty, Long orderId) {
        if (qty == null || qty.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Reservation quantity must be positive.");
        }
        int updated = stockRepository.reserveStockAtomic(skuId, locationId, qty);
        if (updated == 0) {
            throw new FreshOutOfStockException(skuId, findSubstitutesForSku(skuId));
        }

        FreshFulfilmentLocation location = locationRepository.findById(locationId)
                .orElseThrow(() -> new IllegalArgumentException("Fulfilment location not found: " + locationId));

        FreshStockReservation reservation = FreshStockReservation.builder()
                .reservationToken("RES-" + UUID.randomUUID().toString().substring(0, 10).toUpperCase())
                .orderId(orderId)
                .user(user)
                .skuId(skuId)
                .location(location)
                .quantity(qty)
                .status(FreshStockReservation.Status.ACTIVE)
                .expiresAt(Instant.now().plusSeconds(RESERVATION_TTL_MINUTES * 60L))
                .build();
        return reservationRepository.save(reservation);
    }

    @Transactional
    public void commitReservation(String reservationToken, Long orderId) {
        FreshStockReservation res = reservationRepository.findByReservationToken(reservationToken)
                .orElseThrow(() -> new IllegalArgumentException("Reservation not found: " + reservationToken));
        if (res.getStatus() != FreshStockReservation.Status.ACTIVE) {
            throw new IllegalStateException("Reservation is no longer active: " + res.getStatus());
        }
        int committed = stockRepository.commitReservedAtomic(res.getSkuId(), res.getLocation().getId(), res.getQuantity());
        if (committed == 0) {
            throw new IllegalStateException("Unable to commit reserved stock for SKU: " + res.getSkuId());
        }
        res.setOrderId(orderId);
        res.setStatus(FreshStockReservation.Status.COMMITTED);
        reservationRepository.save(res);
    }

    @Transactional
    public void releaseReservation(String reservationToken) {
        reservationRepository.findByReservationToken(reservationToken).ifPresent(res -> {
            if (res.getStatus() == FreshStockReservation.Status.ACTIVE) {
                stockRepository.releaseReservedAtomic(res.getSkuId(), res.getLocation().getId(), res.getQuantity());
                res.setStatus(FreshStockReservation.Status.RELEASED);
                res.setReleasedAt(Instant.now());
                reservationRepository.save(res);
            }
        });
    }

    @Transactional
    public int releaseCommittedStockForOrder(Long orderId) {
        List<FreshStockReservation> committed = reservationRepository.findByOrderIdAndStatus(
                orderId, FreshStockReservation.Status.COMMITTED);
        int released = 0;
        for (FreshStockReservation res : committed) {
            stockRepository.restoreAvailableAtomic(res.getSkuId(), res.getLocation().getId(), res.getQuantity());
            res.setStatus(FreshStockReservation.Status.RELEASED);
            res.setReleasedAt(Instant.now());
            reservationRepository.save(res);
            released++;
        }
        return released;
    }

    @Scheduled(fixedDelay = 60_000)
    @Transactional
    public int releaseExpiredReservations() {
        List<FreshStockReservation> expired = reservationRepository.findByStatusAndExpiresAtBefore(
                FreshStockReservation.Status.ACTIVE, Instant.now());
        int count = 0;
        for (FreshStockReservation res : expired) {
            stockRepository.releaseReservedAtomic(res.getSkuId(), res.getLocation().getId(), res.getQuantity());
            res.setStatus(FreshStockReservation.Status.EXPIRED);
            res.setReleasedAt(Instant.now());
            reservationRepository.save(res);
            count++;
        }
        if (count > 0) {
            log.info("[FreshStockReservation] Released {} expired 10-min reservations", count);
        }
        return count;
    }

    @Transactional
    public FreshStockTransfer transferStock(String skuId, Long sourceLocationId, Long destLocationId,
                                            BigDecimal qty, Long requestedBy, String notes) {
        if (Objects.equals(sourceLocationId, destLocationId)) {
            throw new IllegalArgumentException("Source and destination locations must differ.");
        }
        FreshFulfilmentLocation source = locationRepository.findById(sourceLocationId)
                .orElseThrow(() -> new IllegalArgumentException("Source location not found: " + sourceLocationId));
        FreshFulfilmentLocation dest = locationRepository.findById(destLocationId)
                .orElseThrow(() -> new IllegalArgumentException("Destination location not found: " + destLocationId));

        FreshProductStock sourceStock = stockRepository.findBySkuIdAndLocationId(skuId, sourceLocationId)
                .orElseThrow(() -> new IllegalStateException("No stock record for SKU " + skuId + " at source location"));
        if (sourceStock.getAvailableQty().compareTo(qty) < 0) {
            throw new IllegalStateException("Insufficient stock at source location for transfer.");
        }

        sourceStock.setAvailableQty(sourceStock.getAvailableQty().subtract(qty));
        stockRepository.save(sourceStock);

        FreshProductStock destStock = stockRepository.findBySkuIdAndLocationId(skuId, destLocationId)
                .orElseGet(() -> FreshProductStock.builder()
                        .skuId(skuId)
                        .vendorProduct(sourceStock.getVendorProduct())
                        .location(dest)
                        .build());
        destStock.setAvailableQty(destStock.getAvailableQty().add(qty));
        stockRepository.save(destStock);

        FreshStockTransfer transfer = FreshStockTransfer.builder()
                .transferRef("TRF-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                .skuId(skuId)
                .vendorProduct(sourceStock.getVendorProduct())
                .sourceLocation(source)
                .destinationLocation(dest)
                .quantity(qty)
                .status(FreshStockTransfer.TransferStatus.COMPLETED)
                .requestedBy(requestedBy)
                .notes(notes)
                .completedAt(Instant.now())
                .build();
        return transferRepository.save(transfer);
    }

    @Scheduled(cron = "0 30 22 * * *", zone = "Asia/Kolkata")
    @Transactional
    public List<FreshReplenishmentSuggestion> runNightlyOnePReplenishment() {
        Instant sevenDaysAgo = Instant.now().minusSeconds(7L * 24 * 3600);
        List<CommerceOrderItem> recentItems = orderItemRepository.findAll();

        Map<String, BigDecimal> trailingBySku = new HashMap<>();
        Map<String, Community> communityBySku = new HashMap<>();
        for (CommerceOrderItem item : recentItems) {
            if (item.getSku() == null || item.getOrder() == null) continue;
            if (item.getOrder().getCreatedAt() != null
                    && item.getOrder().getCreatedAt().atZone(java.time.ZoneId.systemDefault()).toInstant().isBefore(sevenDaysAgo)) {
                continue;
            }
            BigDecimal q = BigDecimal.valueOf(item.getQuantity() != null ? item.getQuantity() : 1);
            trailingBySku.merge(item.getSku(), q, BigDecimal::add);
            if (item.getOrder().getCommunity() != null) {
                communityBySku.putIfAbsent(item.getSku(), item.getOrder().getCommunity());
            }
        }

        List<FreshReplenishmentSuggestion> generated = new ArrayList<>();
        LocalDate today = LocalDate.now();
        for (FreshProductStock stock : stockRepository.findAll()) {
            FulfilmentLocationType locType = stock.getLocation().getLocationType();
            if (locType != FulfilmentLocationType.DARK_STORE && locType != FulfilmentLocationType.MANA_HUB) {
                continue;
            }
            BigDecimal trailing7d = trailingBySku.getOrDefault(stock.getSkuId(), BigDecimal.valueOf(7));
            BigDecimal avgDaily = trailing7d.divide(BigDecimal.valueOf(7), 3, RoundingMode.HALF_UP);
            BigDecimal reorderPoint = avgDaily.multiply(BigDecimal.valueOf(2));
            if (stock.getAvailableQty().compareTo(reorderPoint) <= 0) {
                BigDecimal suggestedOrder = trailing7d.subtract(stock.getAvailableQty()).max(BigDecimal.ONE);
                FreshReplenishmentSuggestion suggestion = FreshReplenishmentSuggestion.builder()
                        .community(communityBySku.get(stock.getSkuId()))
                        .location(stock.getLocation())
                        .skuId(stock.getSkuId())
                        .vendorProduct(stock.getVendorProduct())
                        .trailing7dQty(trailing7d)
                        .reorderPointQty(reorderPoint)
                        .currentStockQty(stock.getAvailableQty())
                        .suggestedOrderQty(suggestedOrder)
                        .calculatedForDate(today)
                        .build();
                generated.add(replenishmentRepository.save(suggestion));
            }
        }
        return generated;
    }

    public List<FreshReplenishmentSuggestion> getOpenReplenishments() {
        return replenishmentRepository.findByStatusOrderByCreatedAtDesc("OPEN");
    }

    public List<FreshStockTransfer> getAllTransfers() {
        return transferRepository.findAllByOrderByCreatedAtDesc();
    }

    public List<ProductSubstitute> findSubstitutesForSku(String skuId) {
        return substituteRepository.findAll().stream()
                .filter(s -> s.isActive() && skuId.equalsIgnoreCase(s.getOriginalSku()))
                .sorted(Comparator.comparingInt(ProductSubstitute::getPriority))
                .toList();
    }
}
