package com.manacommunity.api.fresh.recall.dto;

import com.manacommunity.api.fresh.recall.model.RecallSeverity;
import com.manacommunity.api.fresh.recall.model.RecallStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductRecallDto {
    private Long id;
    private String recallReference;
    private Long batchId;
    private String batchNumber;
    private Long vendorProductId;
    private String productName;
    private RecallSeverity severity;
    private String reason;
    private String detailedRootCause;
    private Long initiatedByUserId;
    private String initiatedByUserName;
    private Instant initiatedAt;
    private RecallStatus status;
    private Integer affectedOrdersCount;
    private Integer affectedCustomersCount;
    private BigDecimal totalUnitsRecalled;
    private BigDecimal totalRefundAmount;
    /** Buyers who have not been refunded yet, including those whose refund failed. */
    private Integer refundsPending;
    /** Buyers to warn, including those who only may have received the product. */
    private Integer alertsQueued;
    /** How many of those alerts the notification service has accepted. */
    private Integer alertsSent;
    private List<RecallOrderDto> affectedOrders;
    private Instant createdAt;
}
