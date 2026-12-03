package com.fa26se088.filmlink.dto.marketplace.response;

import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentHandoverMethod;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentPaymentMethod;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentSaleStatus;
import java.time.Instant;

/** Giao dịch bán thiết bị ký gửi của lab (SCR-64). */
public record LabSaleSummaryResponse(
    Long id,
    String saleCode,
    String itemName,
    Long buyerAccountId,
    String buyerName,
    ConsignmentPaymentMethod paymentMethod,
    ConsignmentHandoverMethod handoverMethod,
    ConsignmentSaleStatus status,
    Long totalVnd,
    Instant paymentDueAt) {}
