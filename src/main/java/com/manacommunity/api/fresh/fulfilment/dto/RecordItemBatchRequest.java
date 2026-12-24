package com.manacommunity.api.fresh.fulfilment.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class RecordItemBatchRequest {

    @NotBlank(message = "Batch number is required")
    private String batchNumber;
}
