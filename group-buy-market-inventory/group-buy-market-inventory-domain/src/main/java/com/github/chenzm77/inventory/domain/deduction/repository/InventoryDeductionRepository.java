package com.github.chenzm77.inventory.domain.deduction.repository;

import com.github.chenzm77.inventory.domain.deduction.model.aggregate.InventoryDeduction;

import java.util.List;

public interface InventoryDeductionRepository {

    InventoryDeduction findByRequestId(String requestId);

    void save(InventoryDeduction deduction);

    void updateStatus(Long id, String status, Long orderId);

    List<InventoryDeduction> findProcessingTimeout(long timeoutSeconds);
}
