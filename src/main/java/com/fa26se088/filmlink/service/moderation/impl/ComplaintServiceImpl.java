package com.fa26se088.filmlink.service.moderation.impl;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.client.storage.StoragePurpose;
import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.moderation.request.RequestComplaintInformationRequest;
import com.fa26se088.filmlink.dto.moderation.request.ResolveComplaintRequest;
import com.fa26se088.filmlink.dto.moderation.request.SubmitComplaintRequest;
import com.fa26se088.filmlink.dto.moderation.request.SubmitComplaintStatementRequest;
import com.fa26se088.filmlink.dto.moderation.response.ComplaintDetailResponse;
import com.fa26se088.filmlink.dto.moderation.response.ComplaintEvidenceFileResponse;
import com.fa26se088.filmlink.dto.moderation.response.ComplaintOrderEvidenceResponse;
import com.fa26se088.filmlink.dto.moderation.response.ComplaintStatementResponse;
import com.fa26se088.filmlink.dto.moderation.response.ComplaintSubmissionResult;
import com.fa26se088.filmlink.dto.moderation.response.ComplaintSummaryResponse;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.entity.moderation.Complaint;
import com.fa26se088.filmlink.entity.moderation.ComplaintEvidenceFile;
import com.fa26se088.filmlink.entity.moderation.ComplaintStatement;
import com.fa26se088.filmlink.entity.moderation.enums.ComplaintConclusion;
import com.fa26se088.filmlink.entity.moderation.enums.ComplaintParty;
import com.fa26se088.filmlink.entity.moderation.enums.ComplaintStatus;
import com.fa26se088.filmlink.entity.moderation.enums.ComplaintType;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.repository.moderation.ComplaintEvidenceFileRepository;
import com.fa26se088.filmlink.repository.moderation.ComplaintRepository;
import com.fa26se088.filmlink.repository.moderation.ComplaintStatementRepository;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.marketplace.ConsignmentReturnService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import com.fa26se088.filmlink.service.moderation.ComplaintService;
import com.fa26se088.filmlink.service.moderation.impl.ComplaintEvidenceReader.OrderContext;
import com.fa26se088.filmlink.service.moderation.impl.ComplaintEvidenceReader.SaleContext;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import com.fa26se088.filmlink.service.payment.CommissionService;
import com.fa26se088.filmlink.service.payment.PaymentService;
import com.fa26se088.filmlink.utils.PageableUtils;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

/** Triển khai UC51 / UC52: khiếu nại tiền và đơn hàng, gộp trùng loại, phán quyết Admin. */
@Slf4j
@Service
public class ComplaintServiceImpl implements ComplaintService {

  private static final int MAX_EVIDENCE_FILES = 10;
  private static final long MAX_EVIDENCE_BYTES = 10L * 1024L * 1024L;
  private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
  private static final DateTimeFormatter CODE_DATE = DateTimeFormatter.ofPattern("yyMMdd");
  private static final char[] BASE32 = "0123456789ABCDEFGHJKMNPQRSTVWXYZ".toCharArray();
  private static final SecureRandom SECURE_RANDOM = new SecureRandom();

  private final ComplaintRepository complaintRepository;
  private final ComplaintStatementRepository statementRepository;
  private final ComplaintEvidenceFileRepository evidenceFileRepository;
  private final ComplaintEvidenceReader evidenceReader;
  private final SystemParameterService systemParameterService;
  private final PaymentService paymentService;
  private final CommissionService commissionService;
  private final ConsignmentReturnService consignmentReturnService;
  private final StorageClient storageClient;
  private final AuditLogService auditLogService;
  private final ApplicationEventPublisher eventPublisher;
  private final PlatformTransactionManager transactionManager;
  private final Clock clock;

  @Autowired
  public ComplaintServiceImpl(
      ComplaintRepository complaintRepository,
      ComplaintStatementRepository statementRepository,
      ComplaintEvidenceFileRepository evidenceFileRepository,
      ComplaintEvidenceReader evidenceReader,
      SystemParameterService systemParameterService,
      PaymentService paymentService,
      CommissionService commissionService,
      ConsignmentReturnService consignmentReturnService,
      StorageClient storageClient,
      AuditLogService auditLogService,
      ApplicationEventPublisher eventPublisher,
      PlatformTransactionManager transactionManager,
      Clock clock) {
    this.complaintRepository = complaintRepository;
    this.statementRepository = statementRepository;
    this.evidenceFileRepository = evidenceFileRepository;
    this.evidenceReader = evidenceReader;
    this.systemParameterService = systemParameterService;
    this.paymentService = paymentService;
    this.commissionService = commissionService;
    this.consignmentReturnService = consignmentReturnService;
    this.storageClient = storageClient;
    this.auditLogService = auditLogService;
    this.eventPublisher = eventPublisher;
    this.transactionManager = transactionManager;
    this.clock = clock;
  }

  public ComplaintServiceImpl(
      ComplaintRepository complaintRepository,
      ComplaintStatementRepository statementRepository,
      ComplaintEvidenceFileRepository evidenceFileRepository,
      ComplaintEvidenceReader evidenceReader,
      SystemParameterService systemParameterService,
      PaymentService paymentService,
      CommissionService commissionService,
      StorageClient storageClient,
      AuditLogService auditLogService,
      ApplicationEventPublisher eventPublisher,
      PlatformTransactionManager transactionManager,
      Clock clock) {
    this(
        complaintRepository,
        statementRepository,
        evidenceFileRepository,
        evidenceReader,
        systemParameterService,
        paymentService,
        commissionService,
        null,
        storageClient,
        auditLogService,
        eventPublisher,
        transactionManager,
        clock);
  }

  private record ValidatedEvidence(String fileName, String contentType, byte[] bytes) {}

  @Override
  @Transactional
  public ComplaintSubmissionResult submitOrderComplaint(
      Long actorAccountId, SubmitComplaintRequest request, List<MultipartFile> evidenceFiles) {
    if (!request.complaintType().isAllowedForServiceOrder()) {
      throw BusinessException.ofField(
          ErrorCode.VALIDATION_ERROR,
          "complaintType",
          "Loại khiếu nại " + request.complaintType().name() + " không áp dụng cho đơn dịch vụ.");
    }

    String trimmedDescription = request.description().trim();
    if (trimmedDescription.length() < 20 || trimmedDescription.length() > 2000) {
      throw BusinessException.ofField(
          ErrorCode.VALIDATION_ERROR,
          "description",
          "Mô tả khiếu nại phải từ 20 đến 2000 ký tự.");
    }

    List<ValidatedEvidence> validatedFiles = validateEvidenceFiles(evidenceFiles, false);

    OrderContext order =
        evidenceReader
            .findOrderContext(request.serviceOrderId())
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.ORDER_NOT_FOUND, "Không tìm thấy đơn dịch vụ."));

    if (!isOrderParty(order, actorAccountId)) {
      throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "Không tìm thấy đơn dịch vụ.");
    }

    Instant now = clock.instant();
    if ("CLOSED".equals(order.orderStatus())) {
      int windowDays = systemParameterService.getInteger(SystemParameterKey.COMPLAINT_WINDOW_DAYS);
      if (order.closedAt() == null
          || now.isAfter(order.closedAt().plus(Duration.ofDays(windowDays)))) {
        throw new BusinessException(
            ErrorCode.COMPLAINT_WINDOW_EXPIRED,
            "Đã quá thời hạn "
                + windowDays
                + " ngày kể từ khi đơn đóng để mở khiếu nại.");
      }
    }

    Optional<Complaint> existingOpen =
        complaintRepository.findOpenByServiceOrderAndTypeForUpdate(
            order.orderId(), request.complaintType());

    if (existingOpen.isPresent()) {
      Complaint merged = existingOpen.get();
      ensureTotalEvidenceWithinLimit(merged.getId(), validatedFiles.size());

      ComplaintStatement statement = new ComplaintStatement();
      statement.setComplaintId(merged.getId());
      statement.setAuthorAccountId(actorAccountId);
      statement.setContent(trimmedDescription);
      statement.setCreatedAt(now);
      statementRepository.saveAndFlush(statement);

      saveEvidenceFiles(merged.getId(), actorAccountId, validatedFiles, now);
      maybeReopenAfterTargetResponse(merged, order, actorAccountId);

      return new ComplaintSubmissionResult(buildDetailResponse(merged, order, null), true);
    }

    Complaint complaint = new Complaint();
    complaint.setComplaintCode(generateComplaintCode(now));
    complaint.setRaisedByAccountId(actorAccountId);
    complaint.setServiceOrderId(order.orderId());
    complaint.setComplaintType(request.complaintType());
    complaint.setDescription(trimmedDescription);
    complaint.setStatus(ComplaintStatus.OPEN);
    complaint = complaintRepository.saveAndFlush(complaint);

    saveEvidenceFiles(complaint.getId(), actorAccountId, validatedFiles, now);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.COMPLAINT_SUBMITTED,
            AuditTargetType.COMPLAINT,
            complaint.getId(),
            "Mở khiếu nại " + complaint.getComplaintCode() + " cho đơn " + order.orderCode(),
            null,
            Map.of(
                "complaintCode", complaint.getComplaintCode(),
                "serviceOrderId", order.orderId(),
                "complaintType", complaint.getComplaintType().name())));

    Long opposingParty = opposingAccountId(order, actorAccountId);
    if (opposingParty != null) {
      eventPublisher.publishEvent(
          new NotificationEvent(
              opposingParty,
              NotificationType.MODERATION,
              "Có khiếu nại mới cho đơn " + order.orderCode(),
              "Đơn "
                  + order.orderCode()
                  + " vừa có khiếu nại mã "
                  + complaint.getComplaintCode()
                  + " ("
                  + complaint.getComplaintType().name()
                  + ").",
              "/complaints/" + complaint.getId()));
    }

    return new ComplaintSubmissionResult(buildDetailResponse(complaint, order, null), false);
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<ComplaintSummaryResponse> listMyComplaints(
      Long actorAccountId, Pageable pageable) {
    return PageResponse.from(
        evidenceReader.findMyComplaints(actorAccountId, PageableUtils.unsorted(pageable)));
  }

  @Override
  @Transactional(readOnly = true)
  public ComplaintDetailResponse getComplaintDetail(Long complaintId, AuthenticatedAccount actor) {
    Complaint complaint = requireComplaint(complaintId);
    OrderContext order = evidenceReader.findOrderContext(complaint.getServiceOrderId()).orElse(null);
    SaleContext sale = evidenceReader.findSaleContext(complaint.getConsignmentSaleId()).orElse(null);

    boolean isAdmin = actor.role() == UserAccountRole.ADMIN;
    if (!isAdmin && !isInvolvedParty(complaint, order, sale, actor.id())) {
      throw complaintNotFound();
    }

    return buildDetailResponse(complaint, order, sale);
  }

  @Override
  @Transactional
  public ComplaintDetailResponse addStatement(
      Long complaintId,
      Long actorAccountId,
      SubmitComplaintStatementRequest request,
      List<MultipartFile> evidenceFiles) {
    String trimmedContent = request.content().trim();
    if (trimmedContent.length() < 20 || trimmedContent.length() > 2000) {
      throw BusinessException.ofField(
          ErrorCode.VALIDATION_ERROR, "content", "Nội dung giải trình phải từ 20 đến 2000 ký tự.");
    }
    List<ValidatedEvidence> validatedFiles = validateEvidenceFiles(evidenceFiles, false);

    Complaint complaint = requireComplaintForUpdate(complaintId);
    OrderContext order = evidenceReader.findOrderContext(complaint.getServiceOrderId()).orElse(null);
    SaleContext sale = evidenceReader.findSaleContext(complaint.getConsignmentSaleId()).orElse(null);

    if (!isInvolvedParty(complaint, order, sale, actorAccountId)) {
      throw complaintNotFound();
    }
    if (complaint.getStatus() == ComplaintStatus.RESOLVED) {
      throw new BusinessException(
          ErrorCode.COMPLAINT_STATUS_INVALID, "Không thể gửi giải trình cho khiếu nại đã kết thúc.");
    }

    ensureTotalEvidenceWithinLimit(complaintId, validatedFiles.size());

    Instant now = clock.instant();
    ComplaintStatement statement = new ComplaintStatement();
    statement.setComplaintId(complaintId);
    statement.setAuthorAccountId(actorAccountId);
    statement.setContent(trimmedContent);
    statement.setCreatedAt(now);
    statementRepository.saveAndFlush(statement);

    saveEvidenceFiles(complaintId, actorAccountId, validatedFiles, now);
    maybeReopenAfterTargetResponse(complaint, order, actorAccountId);

    return buildDetailResponse(complaint, order, sale);
  }

  @Override
  @Transactional
  public ComplaintDetailResponse addEvidence(
      Long complaintId, Long actorAccountId, List<MultipartFile> evidenceFiles) {
    List<ValidatedEvidence> validatedFiles = validateEvidenceFiles(evidenceFiles, true);

    Complaint complaint = requireComplaintForUpdate(complaintId);
    OrderContext order = evidenceReader.findOrderContext(complaint.getServiceOrderId()).orElse(null);
    SaleContext sale = evidenceReader.findSaleContext(complaint.getConsignmentSaleId()).orElse(null);

    if (!isInvolvedParty(complaint, order, sale, actorAccountId)) {
      throw complaintNotFound();
    }
    if (complaint.getStatus() == ComplaintStatus.RESOLVED) {
      throw new BusinessException(
          ErrorCode.COMPLAINT_STATUS_INVALID,
          "Không thể bổ sung bằng chứng cho khiếu nại đã kết thúc.");
    }

    ensureTotalEvidenceWithinLimit(complaintId, validatedFiles.size());
    saveEvidenceFiles(complaintId, actorAccountId, validatedFiles, clock.instant());
    maybeReopenAfterTargetResponse(complaint, order, actorAccountId);

    return buildDetailResponse(complaint, order, sale);
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<ComplaintSummaryResponse> listAdminComplaints(
      ComplaintStatus status, ComplaintType complaintType, Long labId, Pageable pageable) {
    return PageResponse.from(
        evidenceReader.findAdminComplaints(
            status, complaintType, labId, PageableUtils.unsorted(pageable)));
  }

  @Override
  @Transactional
  public ComplaintDetailResponse requestInformation(
      Long complaintId, RequestComplaintInformationRequest request, Long adminAccountId) {
    Complaint complaint = requireComplaintForUpdate(complaintId);
    if (complaint.getStatus() != ComplaintStatus.OPEN) {
      throw new BusinessException(
          ErrorCode.COMPLAINT_STATUS_INVALID,
          "Chỉ có thể yêu cầu bổ sung thông tin khi khiếu nại đang ở trạng thái OPEN.");
    }

    String trimmedMessage = request.message().trim();
    if (trimmedMessage.length() < 10 || trimmedMessage.length() > 500) {
      throw BusinessException.ofField(
          ErrorCode.VALIDATION_ERROR, "message", "Nội dung yêu cầu phải từ 10 đến 500 ký tự.");
    }

    Instant now = clock.instant();
    int responseDays =
        systemParameterService.getInteger(SystemParameterKey.COMPLAINT_INFO_RESPONSE_DAYS);
    Instant dueAt = now.plus(Duration.ofDays(responseDays));

    complaint.setStatus(ComplaintStatus.AWAITING_INFORMATION);
    complaint.setInformationTargetParty(request.targetParty());
    complaint.setInformationRequestMessage(trimmedMessage);
    complaint.setInformationRequestedAt(now);
    complaint.setInformationDueAt(dueAt);
    complaint = complaintRepository.saveAndFlush(complaint);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.COMPLAINT_INFORMATION_REQUESTED,
            AuditTargetType.COMPLAINT,
            complaintId,
            "Admin yêu cầu "
                + request.targetParty().name()
                + " bổ sung thông tin cho khiếu nại "
                + complaint.getComplaintCode(),
            Map.of("status", ComplaintStatus.OPEN.name()),
            Map.of(
                "status", ComplaintStatus.AWAITING_INFORMATION.name(),
                "targetParty", request.targetParty().name(),
                "dueAt", dueAt.toString())));

    OrderContext order = evidenceReader.findOrderContext(complaint.getServiceOrderId()).orElse(null);
    SaleContext sale = evidenceReader.findSaleContext(complaint.getConsignmentSaleId()).orElse(null);

    Long targetAccountId = resolveTargetAccountId(order, sale, request.targetParty());
    if (targetAccountId != null) {
      eventPublisher.publishEvent(
          new NotificationEvent(
              targetAccountId,
              NotificationType.MODERATION,
              "Yêu cầu bổ sung thông tin khiếu nại " + complaint.getComplaintCode(),
              "Quản trị viên yêu cầu bổ sung thông tin trong vòng "
                  + responseDays
                  + " ngày: "
                  + trimmedMessage,
              "/complaints/" + complaint.getId()));
    }

    return buildDetailResponse(complaint, order, sale);
  }

  @Override
  @Transactional
  public ComplaintDetailResponse resolveComplaint(
      Long complaintId, ResolveComplaintRequest request, Long adminAccountId) {
    Complaint complaint = requireComplaintForUpdate(complaintId);
    if (complaint.getStatus() == ComplaintStatus.RESOLVED) {
      throw new BusinessException(
          ErrorCode.COMPLAINT_STATUS_INVALID, "Khiếu nại này đã được giải quyết trước đó.");
    }

    String trimmedReason = request.reason().trim();
    if (trimmedReason.length() < 20 || trimmedReason.length() > 2000) {
      throw BusinessException.ofField(
          ErrorCode.VALIDATION_ERROR, "reason", "Lý do phán quyết phải từ 20 đến 2000 ký tự.");
    }

    ComplaintStatus previousStatus = complaint.getStatus();
    ComplaintConclusion conclusion = request.conclusion();
    boolean waiveCommission = Boolean.TRUE.equals(request.waiveCommission());
    Long refundToStore;

    if (conclusion == ComplaintConclusion.DISMISSED) {
      if ((request.refundAmountVnd() != null && request.refundAmountVnd() > 0L)
          || waiveCommission) {
        throw new BusinessException(
            ErrorCode.VALIDATION_ERROR,
            "Khiếu nại bị bác bỏ (DISMISSED) không được hoàn tiền hoặc miễn hoa hồng.");
      }
      refundToStore = null;
      waiveCommission = false;
    } else {
      long requestedRefund = request.refundAmountVnd() != null ? request.refundAmountVnd() : 0L;
      if (complaint.getServiceOrderId() != null && requestedRefund > 0L) {
        long netPaid = evidenceReader.calculateNetPaidForOrder(complaint.getServiceOrderId());
        if (requestedRefund > netPaid) {
          throw new BusinessException(
              ErrorCode.COMPLAINT_REFUND_EXCEEDS_PAID,
              "Số tiền hoàn ("
                  + requestedRefund
                  + " VND) vượt quá số tiền ròng đã thanh toán ("
                  + netPaid
                  + " VND).");
        }
      }
      refundToStore = requestedRefund;
    }

    Instant now = clock.instant();
    complaint.setStatus(ComplaintStatus.RESOLVED);
    complaint.setConclusion(conclusion);
    complaint.setResolutionReason(trimmedReason);
    complaint.setRefundAmountVnd(refundToStore);
    complaint.setCommissionWaived(waiveCommission);
    complaint.setResolvedByAccountId(adminAccountId);
    complaint.setResolvedAt(now);
    complaint.setInformationRequestedAt(null);
    complaint.setInformationDueAt(null);
    complaint.setInformationTargetParty(null);
    complaint.setInformationRequestMessage(null);
    complaint = complaintRepository.saveAndFlush(complaint);

    if (refundToStore != null && refundToStore > 0L && complaint.getServiceOrderId() != null) {
      paymentService.createOrderRefund(
          complaint.getServiceOrderId(),
          refundToStore,
          "Hoàn tiền theo phán quyết khiếu nại " + complaint.getComplaintCode());
      auditLogService.recordSuccess(
          new AuditEntry(
              AuditAction.COMPLAINT_REFUND_ISSUED,
              AuditTargetType.COMPLAINT,
              complaint.getId(),
              "Tạo lệnh hoàn tiền "
                  + refundToStore
                  + " VND cho khiếu nại "
                  + complaint.getComplaintCode(),
              null,
              Map.of(
                  "serviceOrderId", complaint.getServiceOrderId(),
                  "refundAmountVnd", refundToStore)));
    }

    if (waiveCommission && complaint.getServiceOrderId() != null) {
      commissionService.waiveOrderCommissionForComplaint(
          complaint.getServiceOrderId(), complaint.getId(), trimmedReason);
    }

    if (consignmentReturnService != null
        && complaint.getConsignmentSaleId() != null
        && complaint.getComplaintType() == ComplaintType.ITEM_CONDITION) {
      boolean upheld = conclusion != ComplaintConclusion.DISMISSED;
      consignmentReturnService.handleComplaintResolved(
          complaint.getConsignmentSaleId(),
          upheld,
          refundToStore,
          trimmedReason,
          adminAccountId);
    }

    Map<String, Object> after = new LinkedHashMap<>();
    after.put("status", ComplaintStatus.RESOLVED.name());
    after.put("conclusion", conclusion.name());
    after.put("refundAmountVnd", refundToStore);
    after.put("waiveCommission", waiveCommission);
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.COMPLAINT_RESOLVED,
            AuditTargetType.COMPLAINT,
            complaint.getId(),
            "Admin giải quyết khiếu nại "
                + complaint.getComplaintCode()
                + " với kết luận "
                + conclusion.name(),
            Map.of("status", previousStatus.name()),
            after));

    OrderContext order = evidenceReader.findOrderContext(complaint.getServiceOrderId()).orElse(null);
    SaleContext sale = evidenceReader.findSaleContext(complaint.getConsignmentSaleId()).orElse(null);
    notifyBothPartiesOnResolution(complaint, order, sale);

    return buildDetailResponse(complaint, order, sale);
  }

  @Override
  @Transactional
  public void openOrMergePayAtLabDispute(
      Long serviceOrderId, Long photographerAccountId, String reason) {
    OrderContext order = evidenceReader.findOrderContext(serviceOrderId).orElse(null);
    if (order == null) {
      log.warn("Không tìm thấy đơn #{} khi tạo khiếu nại PAYMENT_DISPUTE", serviceOrderId);
      return;
    }

    Instant now = clock.instant();
    String safeReason = reason != null ? reason.trim() : "Tranh chấp xác nhận thu tiền tại lab.";
    if (safeReason.length() < 20) {
      safeReason = "Tranh chấp thanh toán tại lab: " + safeReason;
    }
    if (safeReason.length() > 2000) {
      safeReason = safeReason.substring(0, 2000);
    }

    Optional<Complaint> existing =
        complaintRepository.findOpenByServiceOrderAndTypeForUpdate(
            serviceOrderId, ComplaintType.PAYMENT_DISPUTE);

    if (existing.isPresent()) {
      ComplaintStatement statement = new ComplaintStatement();
      statement.setComplaintId(existing.get().getId());
      statement.setAuthorAccountId(photographerAccountId);
      statement.setContent(safeReason);
      statement.setCreatedAt(now);
      statementRepository.saveAndFlush(statement);
      return;
    }

    Complaint complaint = new Complaint();
    complaint.setComplaintCode(generateComplaintCode(now));
    complaint.setRaisedByAccountId(photographerAccountId);
    complaint.setServiceOrderId(serviceOrderId);
    complaint.setComplaintType(ComplaintType.PAYMENT_DISPUTE);
    complaint.setDescription(safeReason);
    complaint.setStatus(ComplaintStatus.OPEN);
    complaint = complaintRepository.saveAndFlush(complaint);

        auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.COMPLAINT_SUBMITTED,
            AuditTargetType.COMPLAINT,
            complaint.getId(),
            "Hệ thống tự mở khiếu nại tranh chấp PAY_AT_LAB cho đơn " + order.orderCode(),
            null,
            Map.of(
                "complaintCode", complaint.getComplaintCode(),
                "serviceOrderId", serviceOrderId,
                "complaintType", ComplaintType.PAYMENT_DISPUTE.name())));
  }

  @Override
  @Transactional
  public void openConsignmentReturnComplaint(
      Long consignmentSaleId, Long buyerAccountId, String buyerReason, String labNote) {
    SaleContext sale = evidenceReader.findSaleContext(consignmentSaleId).orElse(null);
    if (sale == null) {
      log.warn("Không tìm thấy giao dịch ký gửi #{} khi tạo khiếu nại ITEM_CONDITION", consignmentSaleId);
      return;
    }

    Instant now = clock.instant();
    String description =
        ("Yêu cầu trả hàng ký gửi bị từ chối: " + buyerReason + " | Ghi chú Lab: " + labNote).trim();
    if (description.length() < 20) {
      description = "Khiếu nại tình trạng thiết bị ký gửi: " + description;
    }
    if (description.length() > 2000) {
      description = description.substring(0, 2000);
    }

    Optional<Complaint> existing =
        complaintRepository.findOpenByConsignmentSaleAndTypeForUpdate(
            consignmentSaleId, ComplaintType.ITEM_CONDITION);
    if (existing.isPresent()) {
      ComplaintStatement statement = new ComplaintStatement();
      statement.setComplaintId(existing.get().getId());
      statement.setAuthorAccountId(buyerAccountId);
      statement.setContent(description);
      statement.setCreatedAt(now);
      statementRepository.saveAndFlush(statement);
      return;
    }

    Complaint complaint = new Complaint();
    complaint.setComplaintCode(generateComplaintCode(now));
    complaint.setRaisedByAccountId(buyerAccountId);
    complaint.setConsignmentSaleId(consignmentSaleId);
    complaint.setComplaintType(ComplaintType.ITEM_CONDITION);
    complaint.setDescription(description);
    complaint.setStatus(ComplaintStatus.OPEN);
    complaint = complaintRepository.saveAndFlush(complaint);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.COMPLAINT_SUBMITTED,
            AuditTargetType.COMPLAINT,
            complaint.getId(),
            "Hệ thống tự mở khiếu nại ITEM_CONDITION cho giao dịch ký gửi #" + sale.saleId(),
            null,
            Map.of(
                "complaintCode", complaint.getComplaintCode(),
                "consignmentSaleId", consignmentSaleId,
                "complaintType", ComplaintType.ITEM_CONDITION.name())));
  }

  @Override
  public int processExpiredInformationRequests() {
    Instant now = clock.instant();
    List<Long> ids = complaintRepository.findExpiredAwaitingInformationIds(now);
    if (ids.isEmpty()) {
      return 0;
    }

    TransactionTemplate perRow = new TransactionTemplate(transactionManager);
    perRow.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    int processed = 0;
    for (Long id : ids) {
      try {
        if (Boolean.TRUE.equals(perRow.execute(status -> reopenExpiredComplaint(id)))) {
          processed++;
        }
      } catch (RuntimeException ex) {
        log.warn("[ComplaintInfoTimeoutJob] Lỗi xử lý khiếu nại {}: {}", id, ex.toString());
      }
    }
    return processed;
  }

  private boolean reopenExpiredComplaint(Long complaintId) {
    Complaint complaint = complaintRepository.findByIdForUpdate(complaintId).orElse(null);
    if (complaint == null
        || complaint.getStatus() != ComplaintStatus.AWAITING_INFORMATION
        || complaint.getInformationDueAt() == null
        || !complaint.getInformationDueAt().isBefore(clock.instant())) {
      return false;
    }
    complaint.setStatus(ComplaintStatus.OPEN);
    complaint.setInformationRequestedAt(null);
    complaint.setInformationDueAt(null);
    complaint.setInformationTargetParty(null);
    complaint.setInformationRequestMessage(null);
    complaintRepository.saveAndFlush(complaint);
    return true;
  }

  private void maybeReopenAfterTargetResponse(
      Complaint complaint, OrderContext order, Long actorAccountId) {
    if (complaint.getStatus() != ComplaintStatus.AWAITING_INFORMATION
        || complaint.getInformationTargetParty() == null
        || order == null) {
      return;
    }
    boolean isTarget =
        (complaint.getInformationTargetParty() == ComplaintParty.PHOTOGRAPHER
                && Objects.equals(order.photographerAccountId(), actorAccountId))
            || (complaint.getInformationTargetParty() == ComplaintParty.FILM_LAB
                && Objects.equals(order.labOwnerAccountId(), actorAccountId));
    if (isTarget) {
      complaint.setStatus(ComplaintStatus.OPEN);
      complaint.setInformationRequestedAt(null);
      complaint.setInformationDueAt(null);
      complaint.setInformationTargetParty(null);
      complaint.setInformationRequestMessage(null);
      complaintRepository.saveAndFlush(complaint);
    }
  }

  private List<ValidatedEvidence> validateEvidenceFiles(
      List<MultipartFile> files, boolean requiredAtLeastOne) {
    List<MultipartFile> list = files == null ? List.of() : files;
    if (requiredAtLeastOne && list.isEmpty()) {
      throw new BusinessException(
          ErrorCode.COMPLAINT_EVIDENCE_INVALID, "Cần đính kèm ít nhất 1 tệp bằng chứng.");
    }
    if (list.size() > MAX_EVIDENCE_FILES) {
      throw new BusinessException(
          ErrorCode.COMPLAINT_EVIDENCE_INVALID,
          "Chỉ được đính kèm tối đa " + MAX_EVIDENCE_FILES + " tệp bằng chứng.");
    }

    List<ValidatedEvidence> result = new ArrayList<>(list.size());
    for (MultipartFile file : list) {
      if (file == null || file.isEmpty() || file.getSize() <= 0) {
        throw new BusinessException(
            ErrorCode.COMPLAINT_EVIDENCE_INVALID, "Tệp bằng chứng không được rỗng.");
      }
      if (file.getSize() > MAX_EVIDENCE_BYTES) {
        throw new BusinessException(
            ErrorCode.COMPLAINT_EVIDENCE_INVALID,
            "Mỗi tệp bằng chứng không được vượt quá 10 MB.");
      }
      byte[] bytes;
      try {
        bytes = file.getBytes();
      } catch (IOException ex) {
        throw new BusinessException(
            ErrorCode.COMPLAINT_EVIDENCE_INVALID, "Không thể đọc tệp bằng chứng tải lên.");
      }
      if (bytes.length == 0 || bytes.length > MAX_EVIDENCE_BYTES) {
        throw new BusinessException(
            ErrorCode.COMPLAINT_EVIDENCE_INVALID,
            "Mỗi tệp bằng chứng phải từ 1 byte đến tối đa 10 MB.");
      }
      String detectedMime = detectAllowedMime(bytes);
      if (detectedMime == null) {
        throw new BusinessException(
            ErrorCode.COMPLAINT_EVIDENCE_INVALID,
            "Chỉ chấp nhận tệp bằng chứng định dạng PDF, JPEG hoặc PNG.");
      }
      String fileName =
          file.getOriginalFilename() != null && !file.getOriginalFilename().isBlank()
              ? file.getOriginalFilename().trim()
              : "evidence";
      if (fileName.length() > 255) {
        fileName = fileName.substring(0, 255);
      }
      result.add(new ValidatedEvidence(fileName, detectedMime, bytes));
    }
    return result;
  }

  private void ensureTotalEvidenceWithinLimit(Long complaintId, int incomingCount) {
    if (incomingCount <= 0) {
      return;
    }
    long existing = evidenceFileRepository.countByComplaintId(complaintId);
    if (existing + incomingCount > MAX_EVIDENCE_FILES) {
      throw new BusinessException(
          ErrorCode.COMPLAINT_EVIDENCE_INVALID,
          "Tổng số tệp bằng chứng của khiếu nại không được vượt quá " + MAX_EVIDENCE_FILES + ".");
    }
  }

  private void saveEvidenceFiles(
      Long complaintId, Long uploaderId, List<ValidatedEvidence> files, Instant now) {
    if (files.isEmpty()) {
      return;
    }
    List<String> uploadedKeys = new ArrayList<>(files.size());
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
              if (status != STATUS_COMMITTED) {
                for (String key : uploadedKeys) {
                  try {
                    storageClient.delete(key);
                  } catch (RuntimeException ex) {
                    log.warn("Không thể xoá blob khiếu nại sau rollback: {}", key, ex);
                  }
                }
              }
            }
          });
    }

    for (ValidatedEvidence item : files) {
      String blobKey =
          storageClient.upload(
              StoragePurpose.COMPLAINT_EVIDENCE,
              item.fileName(),
              new ByteArrayInputStream(item.bytes()),
              item.bytes().length);
      uploadedKeys.add(blobKey);

      ComplaintEvidenceFile entity = new ComplaintEvidenceFile();
      entity.setComplaintId(complaintId);
      entity.setUploadedByAccountId(uploaderId);
      entity.setFileName(item.fileName());
      entity.setBlobKey(blobKey);
      entity.setContentType(item.contentType());
      entity.setSizeBytes((long) item.bytes().length);
      entity.setCreatedAt(now);
      evidenceFileRepository.saveAndFlush(entity);
    }
  }

  private ComplaintDetailResponse buildDetailResponse(
      Complaint complaint, OrderContext order, SaleContext sale) {
    List<ComplaintStatementResponse> statements =
        statementRepository.findByComplaintIdOrderByCreatedAtAscIdAsc(complaint.getId()).stream()
            .map(
                s ->
                    new ComplaintStatementResponse(
                        s.getId(), s.getAuthorAccountId(), s.getContent(), s.getCreatedAt()))
            .toList();

    List<ComplaintEvidenceFileResponse> evidenceFiles =
        evidenceFileRepository.findByComplaintIdOrderByCreatedAtAscIdAsc(complaint.getId()).stream()
            .map(
                f ->
                    new ComplaintEvidenceFileResponse(
                        f.getId(),
                        f.getUploadedByAccountId(),
                        f.getFileName(),
                        f.getContentType(),
                        f.getSizeBytes(),
                        signQuietly(f.getBlobKey()),
                        f.getCreatedAt()))
            .toList();

    ComplaintOrderEvidenceResponse orderEvidence =
        order != null ? evidenceReader.loadOrderEvidence(order) : null;

    Long filmLabId = order != null ? order.filmLabId() : (sale != null ? sale.filmLabId() : null);
    String labName = order != null ? order.labName() : (sale != null ? sale.labName() : null);

    return new ComplaintDetailResponse(
        complaint.getId(),
        complaint.getComplaintCode(),
        complaint.getRaisedByAccountId(),
        complaint.getServiceOrderId(),
        order != null ? order.orderCode() : null,
        complaint.getConsignmentSaleId(),
        filmLabId,
        labName,
        complaint.getComplaintType(),
        complaint.getDescription(),
        complaint.getStatus(),
        complaint.getInformationRequestedAt(),
        complaint.getInformationDueAt(),
        complaint.getInformationTargetParty(),
        complaint.getInformationRequestMessage(),
        complaint.getConclusion(),
        complaint.getResolutionReason(),
        complaint.getRefundAmountVnd(),
        complaint.isCommissionWaived(),
        complaint.getResolvedByAccountId(),
        complaint.getResolvedAt(),
        complaint.getVersion(),
        complaint.getCreatedAt(),
        complaint.getUpdatedAt(),
        statements,
        evidenceFiles,
        orderEvidence);
  }

  private void notifyBothPartiesOnResolution(
      Complaint complaint, OrderContext order, SaleContext sale) {
    String title = "Kết quả giải quyết khiếu nại " + complaint.getComplaintCode();
    String body =
        "Khiếu nại "
            + complaint.getComplaintCode()
            + " đã được Admin giải quyết với kết luận "
            + complaint.getConclusion().name()
            + ".";
    String link = "/complaints/" + complaint.getId();

    if (order != null) {
      eventPublisher.publishEvent(
          new NotificationEvent(
              order.photographerAccountId(), NotificationType.MODERATION, title, body, link));
      eventPublisher.publishEvent(
          new NotificationEvent(
              order.labOwnerAccountId(), NotificationType.MODERATION, title, body, link));
    } else if (sale != null) {
      eventPublisher.publishEvent(
          new NotificationEvent(
              sale.buyerAccountId(), NotificationType.MODERATION, title, body, link));
      eventPublisher.publishEvent(
          new NotificationEvent(
              sale.labOwnerAccountId(), NotificationType.MODERATION, title, body, link));
    }
  }

  private URI signQuietly(String blobKey) {
    try {
      return storageClient.signedUrl(blobKey);
    } catch (BusinessException ex) {
      log.warn("Không thể tạo signed URL cho bằng chứng khiếu nại {}", blobKey, ex);
      return null;
    }
  }

  private Complaint requireComplaint(Long id) {
    return complaintRepository.findById(id).orElseThrow(ComplaintServiceImpl::complaintNotFound);
  }

  private Complaint requireComplaintForUpdate(Long id) {
    return complaintRepository
        .findByIdForUpdate(id)
        .orElseThrow(ComplaintServiceImpl::complaintNotFound);
  }

  private static BusinessException complaintNotFound() {
    return new BusinessException(ErrorCode.COMPLAINT_NOT_FOUND, "Không tìm thấy khiếu nại.");
  }

  private static boolean isOrderParty(OrderContext order, Long accountId) {
    return Objects.equals(order.photographerAccountId(), accountId)
        || Objects.equals(order.labOwnerAccountId(), accountId);
  }

  private static boolean isInvolvedParty(
      Complaint complaint, OrderContext order, SaleContext sale, Long accountId) {
    if (Objects.equals(complaint.getRaisedByAccountId(), accountId)) {
      return true;
    }
    if (order != null && isOrderParty(order, accountId)) {
      return true;
    }
    return sale != null
        && (Objects.equals(sale.buyerAccountId(), accountId)
            || Objects.equals(sale.labOwnerAccountId(), accountId));
  }

  private static Long opposingAccountId(OrderContext order, Long actorAccountId) {
    if (Objects.equals(order.photographerAccountId(), actorAccountId)) {
      return order.labOwnerAccountId();
    }
    if (Objects.equals(order.labOwnerAccountId(), actorAccountId)) {
      return order.photographerAccountId();
    }
    return null;
  }

  private static Long resolveTargetAccountId(
      OrderContext order, SaleContext sale, ComplaintParty party) {
    if (order != null) {
      return party == ComplaintParty.PHOTOGRAPHER
          ? order.photographerAccountId()
          : order.labOwnerAccountId();
    }
    if (sale != null) {
      return party == ComplaintParty.PHOTOGRAPHER
          ? sale.buyerAccountId()
          : sale.labOwnerAccountId();
    }
    return null;
  }

  private static String detectAllowedMime(byte[] bytes) {
    if (bytes.length >= 5
        && bytes[0] == '%'
        && bytes[1] == 'P'
        && bytes[2] == 'D'
        && bytes[3] == 'F'
        && bytes[4] == '-') {
      return "application/pdf";
    }
    if (bytes.length >= 3
        && (bytes[0] & 0xFF) == 0xFF
        && (bytes[1] & 0xFF) == 0xD8
        && (bytes[2] & 0xFF) == 0xFF) {
      return "image/jpeg";
    }
    if (bytes.length >= 8
        && (bytes[0] & 0xFF) == 0x89
        && bytes[1] == 'P'
        && bytes[2] == 'N'
        && bytes[3] == 'G'
        && (bytes[4] & 0xFF) == 0x0D
        && (bytes[5] & 0xFF) == 0x0A
        && (bytes[6] & 0xFF) == 0x1A
        && (bytes[7] & 0xFF) == 0x0A) {
      return "image/png";
    }
    return null;
  }

  private static String generateComplaintCode(Instant now) {
    String datePart = CODE_DATE.format(now.atZone(VIETNAM_ZONE));
    StringBuilder sb = new StringBuilder(15);
    sb.append("CMP").append(datePart);
    for (int i = 0; i < 6; i++) {
      sb.append(BASE32[SECURE_RANDOM.nextInt(BASE32.length)]);
    }
    return sb.toString();
  }
}
