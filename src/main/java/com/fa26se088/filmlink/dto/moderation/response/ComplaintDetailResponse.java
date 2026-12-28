package com.fa26se088.filmlink.dto.moderation.response;

import com.fa26se088.filmlink.entity.moderation.enums.ComplaintConclusion;
import com.fa26se088.filmlink.entity.moderation.enums.ComplaintParty;
import com.fa26se088.filmlink.entity.moderation.enums.ComplaintStatus;
import com.fa26se088.filmlink.entity.moderation.enums.ComplaintType;
import java.time.Instant;
import java.util.List;

/** Chi tiết khiếu nại kèm giải trình, tệp bằng chứng và bằng chứng tự động từ đơn hàng (UC51/UC52). */
public record ComplaintDetailResponse(
    Long id,
    String complaintCode,
    Long raisedByAccountId,
    Long serviceOrderId,
    String orderCode,
    Long consignmentSaleId,
    Long filmLabId,
    String labName,
    ComplaintType complaintType,
    String description,
    ComplaintStatus status,
    Instant informationRequestedAt,
    Instant informationDueAt,
    ComplaintParty informationTargetParty,
    String informationRequestMessage,
    ComplaintConclusion conclusion,
    String resolutionReason,
    Long refundAmountVnd,
    boolean commissionWaived,
    Long resolvedByAccountId,
    Instant resolvedAt,
    Integer version,
    Instant createdAt,
    Instant updatedAt,
    List<ComplaintStatementResponse> statements,
    List<ComplaintEvidenceFileResponse> evidenceFiles,
    ComplaintOrderEvidenceResponse orderEvidence) {}
