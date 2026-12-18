package com.fa26se088.filmlink.service.payment.impl;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.client.storage.StoragePurpose;
import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.payment.request.AdminCommissionDebtFilter;
import com.fa26se088.filmlink.dto.payment.request.ReportDebtPaymentRequest;
import com.fa26se088.filmlink.dto.payment.response.AdminCommissionDebtDetailResponse;
import com.fa26se088.filmlink.dto.payment.response.AdminCommissionDebtDetailResponse.DebtCommissionLineResponse;
import com.fa26se088.filmlink.dto.payment.response.AdminCommissionDebtDetailResponse.DebtPaymentReportResponse;
import com.fa26se088.filmlink.dto.payment.response.AdminCommissionDebtSummaryResponse;
import com.fa26se088.filmlink.dto.payment.response.CommissionDebtReminderResponse;
import com.fa26se088.filmlink.dto.payment.response.CommissionDebtResponse;
import com.fa26se088.filmlink.dto.payment.response.LabSanctionResponse;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.lab.FilmLab;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.entity.payment.Commission;
import com.fa26se088.filmlink.entity.payment.CommissionDebt;
import com.fa26se088.filmlink.entity.payment.CommissionDebtReminder;
import com.fa26se088.filmlink.entity.payment.LabSanction;
import com.fa26se088.filmlink.entity.payment.Payment;
import com.fa26se088.filmlink.entity.payment.enums.CommissionCollectionMode;
import com.fa26se088.filmlink.entity.payment.enums.CommissionDebtStatus;
import com.fa26se088.filmlink.entity.payment.enums.CommissionStatus;
import com.fa26se088.filmlink.entity.payment.enums.PaymentConfirmationStatus;
import com.fa26se088.filmlink.entity.payment.enums.PaymentDirection;
import com.fa26se088.filmlink.entity.payment.enums.PaymentMethod;
import com.fa26se088.filmlink.entity.payment.enums.PaymentPurpose;
import com.fa26se088.filmlink.entity.payment.enums.PaymentStatus;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.payment.CommissionDebtMapper;
import com.fa26se088.filmlink.mapper.payment.PaymentMapper;
import com.fa26se088.filmlink.repository.payment.CommissionDebtReminderRepository;
import com.fa26se088.filmlink.repository.payment.CommissionDebtRepository;
import com.fa26se088.filmlink.repository.payment.CommissionRepository;
import com.fa26se088.filmlink.repository.payment.LabSanctionRepository;
import com.fa26se088.filmlink.repository.payment.PaymentRepository;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import com.fa26se088.filmlink.service.payment.CommissionDebtService;
import com.fa26se088.filmlink.service.payment.LabSanctionService;
import com.fa26se088.filmlink.service.payment.impl.PaymentReferenceLabelReader.AccountLabel;
import com.fa26se088.filmlink.service.payment.impl.PaymentReferenceLabelReader.OrderRef;
import java.io.IOException;
import java.io.InputStream;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/** Thực thi chốt kỳ công nợ hoa hồng hằng tháng và đối soát nộp nợ của Film Lab (UC32, UC33, UC34). */
@Slf4j
@Service
public class CommissionDebtServiceImpl implements CommissionDebtService {

  private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final String TXN_CHARSET = "0123456789ABCDEFGHJKLMNPQRSTUVWXYZ";

  private final CommissionDebtRepository debtRepository;
  private final CommissionRepository commissionRepository;
  private final PaymentRepository paymentRepository;
  private final CommissionDebtMapper debtMapper;
  private final LabAccessService labAccessService;
  private final AuditLogService auditLogService;
  private final SystemParameterService systemParameterService;
  private final Clock clock;
  private final StorageClient storageClient;
  private final PaymentMapper paymentMapper;
  private final LabSanctionService labSanctionService;
  private final LabSanctionRepository labSanctionRepository;
  private final CommissionDebtReminderRepository reminderRepository;
  private final PaymentReferenceLabelReader labelReader;

  @Autowired
  public CommissionDebtServiceImpl(
      CommissionDebtRepository debtRepository,
      CommissionRepository commissionRepository,
      PaymentRepository paymentRepository,
      CommissionDebtMapper debtMapper,
      LabAccessService labAccessService,
      AuditLogService auditLogService,
      SystemParameterService systemParameterService,
      Clock clock,
      StorageClient storageClient,
      PaymentMapper paymentMapper,
      LabSanctionService labSanctionService,
      LabSanctionRepository labSanctionRepository,
      CommissionDebtReminderRepository reminderRepository,
      PaymentReferenceLabelReader labelReader) {
    this.debtRepository = debtRepository;
    this.commissionRepository = commissionRepository;
    this.paymentRepository = paymentRepository;
    this.debtMapper = debtMapper;
    this.labAccessService = labAccessService;
    this.auditLogService = auditLogService;
    this.systemParameterService = systemParameterService;
    this.clock = clock;
    this.storageClient = storageClient;
    this.paymentMapper = paymentMapper;
    this.labSanctionService = labSanctionService;
    this.labSanctionRepository = labSanctionRepository;
    this.reminderRepository = reminderRepository;
    this.labelReader = labelReader;
  }

  /** Constructor tương thích ngược cho unit test hiện hữu. */
  CommissionDebtServiceImpl(
      CommissionDebtRepository debtRepository,
      CommissionRepository commissionRepository,
      PaymentRepository paymentRepository,
      CommissionDebtMapper debtMapper,
      LabAccessService labAccessService,
      AuditLogService auditLogService,
      SystemParameterService systemParameterService,
      Clock clock) {
    this(
        debtRepository,
        commissionRepository,
        paymentRepository,
        debtMapper,
        labAccessService,
        auditLogService,
        systemParameterService,
        clock,
        null,
        null,
        null,
        null,
        null,
        null);
  }

  @Override
  @Transactional
  public CommissionDebtResponse generateMonthlyDebt(Long labId, LocalDate period) {
    LocalDate firstDay = period.withDayOfMonth(1);

    Optional<CommissionDebt> existing =
        debtRepository.findByFilmLabIdAndBillingPeriod(labId, firstDay);
    if (existing.isPresent()) {
      log.info("[DebtService] Idempotent hit: Kỳ nợ lab #{} tháng {} đã tồn tại", labId, firstDay);
      return debtMapper.toResponse(existing.get());
    }

    LocalDate nextMonthFirstDay = firstDay.plusMonths(1);
    Instant threshold = nextMonthFirstDay.atStartOfDay(VIETNAM_ZONE).toInstant();

    List<Commission> unbilledCommissions =
        commissionRepository.findByFilmLabIdAndCollectionModeAndStatusInAndEligibleAtBefore(
            labId,
            CommissionCollectionMode.DEBT,
            List.of(CommissionStatus.OPEN, CommissionStatus.DEFERRED),
            threshold);

    long totalDebtVnd = unbilledCommissions.stream().mapToLong(Commission::getAmountVnd).sum();

    if (totalDebtVnd <= 0) {
      log.info(
          "[DebtService] Lab #{} không phát sinh hoa hồng nợ trong kỳ {}, bỏ qua tạo debt",
          labId,
          firstDay);
      return null;
    }

    Integer configuredDueDay =
        systemParameterService.getInteger(SystemParameterKey.BILLING_DUE_DAY_OF_MONTH);
    int dueDay =
        (configuredDueDay != null && configuredDueDay >= 1 && configuredDueDay <= 28)
            ? configuredDueDay
            : 10;
    LocalDate dueDate = nextMonthFirstDay.withDayOfMonth(dueDay);

    CommissionDebt debt = new CommissionDebt();
    debt.setFilmLabId(labId);
    debt.setBillingPeriod(firstDay);
    debt.setDueDate(dueDate);
    debt.setTotalAmountVnd(totalDebtVnd);
    debt.setPaidAmountVnd(0L);
    debt.setStatus(CommissionDebtStatus.UNPAID);

    CommissionDebt savedDebt = debtRepository.save(debt);

    for (Commission comm : unbilledCommissions) {
      comm.setCommissionDebtId(savedDebt.getId());
      comm.setStatus(CommissionStatus.BILLED);
      commissionRepository.save(comm);
    }

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.COMMISSION_DEBT_CREATED,
            AuditTargetType.COMMISSION_DEBT,
            savedDebt.getId(),
            "Tạo kỳ nợ hoa hồng tháng "
                + firstDay
                + " cho Lab #"
                + labId
                + " với số tiền "
                + totalDebtVnd
                + " VND",
            null,
            null));

    log.info(
        "[DebtService] Tạo kỳ nợ thành công cho lab #{}: id={}, total={} VND",
        labId,
        savedDebt.getId(),
        totalDebtVnd);

    return debtMapper.toResponse(savedDebt);
  }

  @Override
  @Transactional(readOnly = true)
  public List<Long> findLabIdsWithUnbilledCommissions(LocalDate period) {
    LocalDate firstDay = period.withDayOfMonth(1);
    Instant threshold = firstDay.plusMonths(1).atStartOfDay(VIETNAM_ZONE).toInstant();
    return commissionRepository.findDistinctLabIdsWithUnbilledCommissions(
        CommissionCollectionMode.DEBT,
        List.of(CommissionStatus.OPEN, CommissionStatus.DEFERRED),
        threshold);
  }

  @Override
  @Transactional
  public CommissionDebtResponse reportDebtPayment(
      Long debtId, ReportDebtPaymentRequest request, AuthenticatedAccount account) {
    return recordDebtPaymentInternal(debtId, request.receiptBlobKey(), account);
  }

  @Override
  @Transactional
  public CommissionDebtResponse reportDebtPaymentMultipart(
      Long debtId, MultipartFile receipt, String note, AuthenticatedAccount account) {
    if (receipt == null || receipt.isEmpty()) {
      throw new BusinessException(
          ErrorCode.PAYMENT_RECEIPT_REQUIRED, "Cần đính kèm file biên lai chuyển khoản nộp nợ.");
    }
    if (storageClient == null) {
      throw new BusinessException(
          ErrorCode.STORAGE_UNAVAILABLE, "Dịch vụ lưu trữ file biên lai hiện không khả dụng.");
    }
    String blobKey;
    try (InputStream in = receipt.getInputStream()) {
      blobKey =
          storageClient.upload(
              StoragePurpose.DEBT_RECEIPT, receipt.getOriginalFilename(), in, receipt.getSize());
    } catch (IOException ex) {
      throw new BusinessException(
          ErrorCode.STORAGE_UNAVAILABLE, "Không đọc được file biên lai nộp nợ.");
    }
    return recordDebtPaymentInternal(debtId, blobKey, account);
  }

  private CommissionDebtResponse recordDebtPaymentInternal(
      Long debtId, String receiptBlobKey, AuthenticatedAccount account) {
    CommissionDebt debt =
        debtRepository
            .findById(debtId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.RESOURCE_NOT_FOUND, "Không tìm thấy kỳ nợ hoa hồng."));

    if (account.role() != UserAccountRole.ADMIN) {
      FilmLab lab = labAccessService.requireOwnedLab(account.id());
      if (!Objects.equals(debt.getFilmLabId(), lab.getId())) {
        throw new BusinessException(
            ErrorCode.LAB_ACCESS_DENIED, "Bạn không có quyền báo nộp kỳ nợ của lab khác.");
      }
    }

    if (debt.getStatus() == CommissionDebtStatus.PAID) {
      throw new BusinessException(
          ErrorCode.BUSINESS_RULE_VIOLATION, "Kỳ nợ này đã được thanh toán hoàn tất.");
    }

    Payment payment = new Payment();
    payment.setTransactionCode("DEBT" + generateRandomCode(8));
    payment.setPurpose(PaymentPurpose.DEBT_PAYMENT);
    payment.setDirection(PaymentDirection.IN);
    payment.setMethod(PaymentMethod.BANK_TRANSFER);
    payment.setStatus(PaymentStatus.PENDING);
    payment.setAmountVnd(debt.getTotalAmountVnd() - debt.getPaidAmountVnd());
    payment.setCommissionDebtId(debt.getId());
    payment.setCounterpartyAccountId(account.id());
    payment.setRecordedByAccountId(account.id());
    payment.setReceiptBlobKey(receiptBlobKey);
    payment.setConfirmationStatus(PaymentConfirmationStatus.NOT_REQUIRED);

    paymentRepository.save(payment);

    log.info(
        "[DebtService] Lab #{} đã gửi báo cáo nộp nợ cho debt #{}, receiptKey={}",
        debt.getFilmLabId(),
        debtId,
        receiptBlobKey);

    return debtMapper.toResponse(debt);
  }

  @Override
  @Transactional
  public CommissionDebtResponse confirmDebtPayment(
      Long debtId, AuthenticatedAccount adminAccount) {
    requireAdmin(adminAccount);

    CommissionDebt debt =
        debtRepository
            .findById(debtId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.RESOURCE_NOT_FOUND, "Không tìm thấy kỳ nợ hoa hồng."));

    if (debt.getStatus() == CommissionDebtStatus.PAID) {
      log.info("[DebtService] Kỳ nợ #{} đã ở trạng thái PAID", debtId);
      return debtMapper.toResponse(debt);
    }

    Instant now = clock.instant();

    List<Payment> pendingPayments =
        paymentRepository.findByCommissionDebtIdAndStatus(debtId, PaymentStatus.PENDING);

    for (Payment p : pendingPayments) {
      p.setStatus(PaymentStatus.SUCCEEDED);
      p.setSucceededAt(now);
      paymentRepository.save(p);
    }

    debt.setPaidAmountVnd(debt.getTotalAmountVnd());
    debt.setStatus(CommissionDebtStatus.PAID);
    debt.setSettledAt(now);
    debt.setSettledByAccountId(adminAccount.id());

    CommissionDebt saved = debtRepository.save(debt);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.COMMISSION_DEBT_SETTLED,
            AuditTargetType.COMMISSION_DEBT,
            saved.getId(),
            "Admin #"
                + adminAccount.id()
                + " xác nhận tất toán kỳ nợ #"
                + debtId
                + " số tiền "
                + debt.getTotalAmountVnd()
                + " VND",
            null,
            null));

    if (labSanctionService != null) {
      labSanctionService.liftIfNoOverdueDebts(saved.getFilmLabId());
    }

    log.info("[DebtService] Admin đã xác nhận tất toán thành công cho kỳ nợ #{}", debtId);
    return debtMapper.toResponse(saved);
  }

  @Override
  @Transactional(readOnly = true)
  public Page<CommissionDebtResponse> getLabDebts(
      Long labId, Pageable pageable, AuthenticatedAccount account) {
    if (account.role() != UserAccountRole.ADMIN) {
      FilmLab lab = labAccessService.requireOwnedLab(account.id());
      if (!Objects.equals(labId, lab.getId())) {
        throw new BusinessException(
            ErrorCode.LAB_ACCESS_DENIED, "Bạn không có quyền xem kỳ nợ của lab khác.");
      }
    }
    return debtRepository.findByFilmLabId(labId, pageable).map(debtMapper::toResponse);
  }

  @Override
  @Transactional(readOnly = true)
  public CommissionDebtResponse getDebtById(Long debtId, AuthenticatedAccount account) {
    CommissionDebt debt =
        debtRepository
            .findById(debtId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.RESOURCE_NOT_FOUND, "Không tìm thấy kỳ nợ hoa hồng."));

    if (account.role() != UserAccountRole.ADMIN) {
      FilmLab lab = labAccessService.requireOwnedLab(account.id());
      if (!Objects.equals(debt.getFilmLabId(), lab.getId())) {
        throw new BusinessException(
            ErrorCode.LAB_ACCESS_DENIED, "Bạn không có quyền xem kỳ nợ của lab khác.");
      }
    }

    return debtMapper.toResponse(debt);
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<AdminCommissionDebtSummaryResponse> searchAdminDebts(
      AdminCommissionDebtFilter filter, Pageable pageable, AuthenticatedAccount adminAccount) {
    requireAdmin(adminAccount);
    LocalDate today = LocalDate.now(clock.withZone(VIETNAM_ZONE));
    Page<CommissionDebt> page =
        debtRepository.findAll(CommissionDebtRepository.byFilter(filter, today), pageable);
    if (page.isEmpty()) {
      return PageResponse.from(page, d -> null);
    }

    Set<Long> labIds = new HashSet<>();
    Set<Long> debtIds = new HashSet<>();
    for (CommissionDebt d : page.getContent()) {
      labIds.add(d.getFilmLabId());
      debtIds.add(d.getId());
    }

    Map<Long, String> labNames =
        labelReader != null ? labelReader.findLabNames(labIds) : Map.of();
    Map<Long, Short> activeSanctionLevels =
        labSanctionRepository == null
            ? Map.of()
            : labSanctionRepository.findByFilmLabIdInAndLiftedAtIsNull(labIds).stream()
                .collect(
                    Collectors.toMap(
                        LabSanction::getFilmLabId,
                        LabSanction::getSanctionLevel,
                        (first, second) -> first));
    Map<Long, Long> pendingCounts =
        paymentRepository
            .findByCommissionDebtIdInAndStatus(debtIds, PaymentStatus.PENDING)
            .stream()
            .filter(p -> p.getPurpose() == PaymentPurpose.DEBT_PAYMENT)
            .collect(
                Collectors.groupingBy(
                    Payment::getCommissionDebtId, Collectors.counting()));

    return PageResponse.from(
        page,
        d -> {
          boolean overdue =
              d.getStatus() != CommissionDebtStatus.PAID && d.getDueDate().isBefore(today);
          int daysOverdue =
              overdue ? (int) ChronoUnit.DAYS.between(d.getDueDate(), today) : 0;
          return new AdminCommissionDebtSummaryResponse(
              d.getId(),
              d.getFilmLabId(),
              labNames.get(d.getFilmLabId()),
              d.getBillingPeriod(),
              d.getDueDate(),
              d.getTotalAmountVnd(),
              d.getPaidAmountVnd(),
              d.getStatus(),
              overdue,
              daysOverdue,
              pendingCounts.getOrDefault(d.getId(), 0L).intValue(),
              activeSanctionLevels.get(d.getFilmLabId()),
              d.getSettledAt(),
              d.getSettledByAccountId(),
              d.getCreatedAt(),
              d.getUpdatedAt());
        });
  }

  @Override
  @Transactional(readOnly = true)
  public AdminCommissionDebtDetailResponse getAdminDebtDetail(
      Long debtId, AuthenticatedAccount adminAccount) {
    requireAdmin(adminAccount);
    CommissionDebt debt =
        debtRepository
            .findById(debtId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.RESOURCE_NOT_FOUND, "Không tìm thấy kỳ nợ hoa hồng."));

    LocalDate today = LocalDate.now(clock.withZone(VIETNAM_ZONE));
    boolean overdue =
        debt.getStatus() != CommissionDebtStatus.PAID && debt.getDueDate().isBefore(today);
    int daysOverdue =
        overdue ? (int) ChronoUnit.DAYS.between(debt.getDueDate(), today) : 0;
    String labName =
        labelReader != null
            ? labelReader.findLabNames(Set.of(debt.getFilmLabId())).get(debt.getFilmLabId())
            : null;

    List<Commission> commissions =
        commissionRepository.findByCommissionDebtIdOrderByIdAsc(debt.getId());
    Set<Long> orderIds =
        commissions.stream()
            .map(Commission::getServiceOrderId)
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
    Map<Long, OrderRef> orderRefs =
        labelReader != null ? labelReader.findOrderRefs(orderIds) : Map.of();

    List<DebtCommissionLineResponse> commissionLines =
        commissions.stream()
            .map(
                c -> {
                  OrderRef order =
                      c.getServiceOrderId() != null
                          ? orderRefs.get(c.getServiceOrderId())
                          : null;
                  return new DebtCommissionLineResponse(
                      c.getId(),
                      c.getKind(),
                      c.getServiceOrderId(),
                      order != null ? order.orderCode() : null,
                      c.getBaseAmountVnd(),
                      c.getRatePercent(),
                      c.getAmountVnd(),
                      c.getEligibleAt());
                })
            .toList();

    List<Payment> payments =
        paymentRepository.findByCommissionDebtIdOrderByCreatedAtDesc(debt.getId());
    List<CommissionDebtReminder> reminders =
        reminderRepository != null
            ? reminderRepository.findByCommissionDebtIdOrderByRemindedAtDesc(debt.getId())
            : List.of();

    Set<Long> actorIds = new HashSet<>();
    for (Payment p : payments) {
      if (p.getRecordedByAccountId() != null) {
        actorIds.add(p.getRecordedByAccountId());
      }
    }
    for (CommissionDebtReminder r : reminders) {
      if (r.getContactedByAccountId() != null) {
        actorIds.add(r.getContactedByAccountId());
      }
    }
    Map<Long, AccountLabel> actorLabels =
        labelReader != null ? labelReader.findAccountLabels(actorIds) : new HashMap<>();

    List<DebtPaymentReportResponse> reportResponses = new ArrayList<>(payments.size());
    for (Payment p : payments) {
      AccountLabel rec =
          p.getRecordedByAccountId() != null ? actorLabels.get(p.getRecordedByAccountId()) : null;
      reportResponses.add(
          new DebtPaymentReportResponse(
              p.getId(),
              p.getTransactionCode(),
              p.getAmountVnd(),
              p.getStatus(),
              p.getReceiptBlobKey(),
              paymentMapper != null ? paymentMapper.resolveSignedUrl(p.getReceiptBlobKey()) : null,
              p.getRecordedByAccountId(),
              rec != null ? rec.email() : null,
              p.getCreatedAt(),
              p.getSucceededAt()));
    }

    List<CommissionDebtReminderResponse> reminderResponses =
        reminders.stream()
            .map(
                r -> {
                  AccountLabel actor =
                      r.getContactedByAccountId() != null
                          ? actorLabels.get(r.getContactedByAccountId())
                          : null;
                  return new CommissionDebtReminderResponse(
                      r.getId(),
                      r.getCommissionDebtId(),
                      r.getReminderType(),
                      r.getReminderDay(),
                      r.getContactedByAccountId(),
                      actor != null ? actor.email() : null,
                      r.getContactOutcome(),
                      r.getRemindedAt());
                })
            .toList();

    LabSanctionResponse activeSanction = null;
    if (labSanctionRepository != null) {
      Optional<LabSanction> activeOpt =
          labSanctionRepository.findByFilmLabIdAndLiftedAtIsNull(debt.getFilmLabId());
      if (activeOpt.isPresent()) {
        LabSanction active = activeOpt.get();
        CommissionDebt sanctionDebt =
            Objects.equals(active.getCommissionDebtId(), debt.getId())
                ? debt
                : debtRepository.findById(active.getCommissionDebtId()).orElse(debt);
        activeSanction =
            LabSanctionServiceImpl.toSanctionResponse(active, labName, sanctionDebt, today);
      }
    }

    return new AdminCommissionDebtDetailResponse(
        debt.getId(),
        debt.getFilmLabId(),
        labName,
        debt.getBillingPeriod(),
        debt.getDueDate(),
        debt.getTotalAmountVnd(),
        debt.getPaidAmountVnd(),
        debt.getStatus(),
        overdue,
        daysOverdue,
        debt.getSettledAt(),
        debt.getSettledByAccountId(),
        debt.getCreatedAt(),
        debt.getUpdatedAt(),
        activeSanction,
        commissionLines,
        reportResponses,
        reminderResponses);
  }

  private static void requireAdmin(AuthenticatedAccount adminAccount) {
    if (adminAccount == null || adminAccount.role() != UserAccountRole.ADMIN) {
      throw new BusinessException(
          ErrorCode.ACCESS_DENIED,
          "Chỉ Quản trị viên (Admin) mới có quyền thực hiện thao tác này.");
    }
  }

  private String generateRandomCode(int len) {
    StringBuilder sb = new StringBuilder(len);
    for (int i = 0; i < len; i++) {
      sb.append(TXN_CHARSET.charAt(RANDOM.nextInt(TXN_CHARSET.length())));
    }
    return sb.toString();
  }
}
