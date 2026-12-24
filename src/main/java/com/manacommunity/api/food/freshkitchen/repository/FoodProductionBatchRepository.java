package com.manacommunity.api.food.freshkitchen.repository;

import com.manacommunity.api.food.freshkitchen.model.BatchStatus;
import com.manacommunity.api.food.freshkitchen.model.FoodProductionBatch;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface FoodProductionBatchRepository extends JpaRepository<FoodProductionBatch, Long> {

    Optional<FoodProductionBatch> findByBatchNumber(String batchNumber);

    /** Makes a second recall of the same batch wait for the first. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from FoodProductionBatch b where b.id = :id")
    Optional<FoodProductionBatch> findByIdForUpdate(@Param("id") Long id);

    List<FoodProductionBatch> findByVendorId(String vendorId);

    List<FoodProductionBatch> findByVendorIdAndProductionDate(String vendorId, LocalDate productionDate);

    List<FoodProductionBatch> findByProductId(String productId);

    List<FoodProductionBatch> findByBatchStatus(BatchStatus batchStatus);

    List<FoodProductionBatch> findByProductionDate(LocalDate productionDate);

    List<FoodProductionBatch> findByBatchStatusAndExpiryDateTimeBefore(BatchStatus status, LocalDateTime expiryThreshold);
}
