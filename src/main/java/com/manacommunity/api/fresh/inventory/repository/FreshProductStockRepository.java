package com.manacommunity.api.fresh.inventory.repository;

import com.manacommunity.api.fresh.inventory.model.FreshProductStock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public interface FreshProductStockRepository extends JpaRepository<FreshProductStock, Long> {

    List<FreshProductStock> findBySkuId(String skuId);

    List<FreshProductStock> findByLocationId(Long locationId);

    Optional<FreshProductStock> findBySkuIdAndLocationId(String skuId, Long locationId);

    @Query("SELECT s FROM FreshProductStock s JOIN FETCH s.location l WHERE s.skuId = :skuId AND s.availableQty >= :qty AND l.isActive = true AND (s.expiryAt IS NULL OR s.expiryAt > CURRENT_TIMESTAMP)")
    List<FreshProductStock> findAvailableStockForSku(@Param("skuId") String skuId, @Param("qty") BigDecimal qty);

    @Modifying
    @Query("UPDATE FreshProductStock s SET s.availableQty = s.availableQty - :qty, s.reservedQty = s.reservedQty + :qty, s.updatedAt = instant WHERE s.skuId = :skuId AND s.location.id = :locationId AND s.availableQty >= :qty")
    int reserveStockAtomic(@Param("skuId") String skuId, @Param("locationId") Long locationId, @Param("qty") BigDecimal qty);

    @Modifying
    @Query("UPDATE FreshProductStock s SET s.reservedQty = s.reservedQty - :qty, s.availableQty = s.availableQty + :qty, s.updatedAt = instant WHERE s.skuId = :skuId AND s.location.id = :locationId AND s.reservedQty >= :qty")
    int releaseReservedAtomic(@Param("skuId") String skuId, @Param("locationId") Long locationId, @Param("qty") BigDecimal qty);

    @Modifying
    @Query("UPDATE FreshProductStock s SET s.reservedQty = s.reservedQty - :qty, s.updatedAt = instant WHERE s.skuId = :skuId AND s.location.id = :locationId AND s.reservedQty >= :qty")
    int commitReservedAtomic(@Param("skuId") String skuId, @Param("locationId") Long locationId, @Param("qty") BigDecimal qty);

    @Modifying
    @Query("UPDATE FreshProductStock s SET s.availableQty = s.availableQty + :qty, s.updatedAt = instant WHERE s.skuId = :skuId AND s.location.id = :locationId")
    int restoreAvailableAtomic(@Param("skuId") String skuId, @Param("locationId") Long locationId, @Param("qty") BigDecimal qty);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM FreshProductStock s WHERE s.vendorProduct.id = :vendorProductId AND s.location.id = :locationId")
    Optional<FreshProductStock> lockByProductAndLocation(@Param("vendorProductId") Long vendorProductId, @Param("locationId") Long locationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM FreshProductStock s WHERE s.vendorProduct.id = :vendorProductId ORDER BY s.id ASC")
    Optional<FreshProductStock> lockByProductNoLocation(@Param("vendorProductId") Long vendorProductId);
}
