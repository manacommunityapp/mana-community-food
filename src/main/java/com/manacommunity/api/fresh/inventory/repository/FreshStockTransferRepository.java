package com.manacommunity.api.fresh.inventory.repository;

import com.manacommunity.api.fresh.inventory.model.FreshStockTransfer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface FreshStockTransferRepository extends JpaRepository<FreshStockTransfer, Long> {
    List<FreshStockTransfer> findAllByOrderByCreatedAtDesc();
}
