package com.fa26se088.filmlink.service.payment.impl;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.client.storage.StoragePurpose;
import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.payment.request.AdminPayoutFilter;
import com.fa26se088.filmlink.dto.payment.request.FailPayoutRequest;
import com.fa26se088.filmlink.dto.payment.request.UpdatePayoutAccountRequest;
import com.fa26se088.filmlink.dto.payment.response.PayoutAccountResponse;
import com.fa26se088.filmlink.dto.payment.response.PayoutItemResponse;
import com.fa26se088.filmlink.dto.payment.response.PayoutResponse;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.lab.FilmLab;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.entity.payment.Commission;
import com.fa26se088.filmlink.entity.payment.Payout;
import com.fa26se088.filmlink.entity.payment.PayoutAccount;
import com.fa26se088.filmlink.entity.payment.PayoutItem;
import com.fa26se088.filmlink.entity.payment.enums.CommissionCollectionMode;
import com.fa26se088.filmlink.entity.payment.enums.CommissionKind;
import com.fa26se088.filmlink.entity.payment.enums.CommissionStatus;
import com.fa26se088.filmlink.entity.payment.enums.PayoutRecipientType;
import com.fa26se088.filmlink.entity.payment.enums.PayoutStatus;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.payment.PayoutAccountMapper;
import com.fa26se088.filmlink.mapper.payment.PayoutMapper;
import com.fa26se088.filmlink.repository.payment.CommissionRepository;
import com.fa26se088.filmlink.repository.payment.PayoutAccountRepository;
import com.fa26se088.filmlink.repository.payment.PayoutItemRepository;
import com.fa26se088.filmlink.repository.payment.PayoutRepository;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.notification.NotificationService;
import com.fa26se088.filmlink.service.payment.CommissionService;
import com.fa26se088.filmlink.service.payment.PaymentService;
import com.fa26se088.filmlink.service.payment.PayoutService;
import com.fa26se088.filmlink.service.payment.impl.PaymentReferenceLabelReader.AccountLabel;
import com.fa26se088.filmlink.service.payment.impl.PaymentReferenceLabelReader.EligibleCancellationFeeOrder;
import com.fa26se088.filmlink.service.payment.impl.PaymentReferenceLabelReader.OrderRef;
import com.fa26se088.filmlink.service.payment.impl.PaymentReferenceLabelReader.SaleRef;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Thực thi quản lý tài khoản nhận tiền, sinh đợt giải ngân và chi trả cho Lab / Seller (UC35, UC36,
 * UC64, UH-24).
 */
@Slf4j
@Service
public class PayoutServiceImpl implements PayoutService {

  private static final SecureRandom RANDOM = new SecureRandom();
  private static final String CODE_ALPHABET = "0123456789ABCDEFGHJKLMNPQRSTUVWXYZ";

  private final PayoutRepository payoutRepository;
  private final PayoutItemRepository payoutItemRepository;
  private final PayoutAccountRepository payoutAccountRepository;
  private final CommissionRepository commissionRepository;
  private final PaymentService paymentService;
  private final PayoutMapper payoutMapper;
  private final PayoutAccountMapper payoutAccountMapper;
  private final FilmLabService filmLabService;
  private final LabAccessService labAccessService;
  private final AuditLogService auditLogService;
  private final NotificationService notificationService;
  private final StorageClient storageClient;
  private final Clock clock;
  private final PaymentReferenceLabelReader labelReader;
  private final CommissionService commissionService;

  @Autowired
  public PayoutServiceImpl(
      PayoutRepository payoutRepository,
      PayoutItemRepository payoutItemRepository,
      PayoutAccountRepository payoutAccountRepository,
      CommissionRepository commissionRepository,
      PaymentService paymentService,
      PayoutMapper payoutMapper,
      PayoutAccountMapper payoutAccountMapper,
      FilmLabService filmLabService,
      LabAccessService labAccessService,
      AuditLogService auditLogService,
      NotificationService notificationService,
      StorageClient storageClient,
      Clock clock,
      PaymentReferenceLabelReader labelReader,
      CommissionService commissionService) {
    this.payoutRepository = payoutRepository;
    this.payoutItemRepository = payoutItemRepository;
    this.payoutAccountRepository = payoutAccountRepository;
    this.commissionRepository = commissionRepository;
    this.paymentService = paymentService;
    this.payoutMapper = payoutMapper;
    this.payoutAccountMapper = payoutAccountMapper;
    this.filmLabService = filmLabService;
    this.labAccessService = labAccessService;
    this.auditLogService = auditLogService;
    this.notificationService = notificationService;
    this.storageClient = storageClient;
    this.clock = clock;
    this.labelReader = labelReader;
    this.commissionService = commissionService;
  }

  /** Constructor tương thích ngược cho unit test hiện hữu. */
  PayoutServiceImpl(
      PayoutRepository payoutRepository,
      PayoutItemRepository payoutItemRepository,
      PayoutAccountRepository payoutAccountRepository,
      CommissionRepository commissionRepository,
      PaymentService paymentService,
      PayoutMapper payoutMapper,
      PayoutAccountMapper payoutAccountMapper,
      FilmLabService filmLabService,
      LabAccessService labAccessService,
      AuditLogService auditLogService,
      NotificationService notificationService,
      StorageClient storageClient,
      Clock clock) {
    this(
        payoutRepository,
        payoutItemRepository,
        payoutAccountRepository,
        commissionRepository,
        paymentService,
        payoutMapper,
        payoutAccountMapper,
        filmLabService,
        labAccessService,
        auditLogService,
        notificationService,
        storageClient,
        clock,
        null,
        null);
  }

  @Override
  @Transactional(readOnly = true)
  public Map<Long, PayoutStatus> getPayoutStatusBySaleIds(Collection<Long> consignmentSaleIds) {
    if (consignmentSaleIds == null || consignmentSaleIds.isEmpty()) {
      return Map.of();
    }
    Map<Long, PayoutStatus> result = new HashMap<>();
    for (PayoutItem item : payoutItemRepository.findByConsignmentSaleIdIn(consignmentSaleIds)) {
      PayoutRecipientType itemRecipient =
          item.getRecipientType() != null
              ? item.getRecipientType()
              : item.getPayout().getRecipientType();
      if (itemRecipient == PayoutRecipientType.SELLER) {
        result.put(item.getConsignmentSaleId(), item.getPayout().getStatus());
      }
    }
    return result;
  }

  @Override
  @Transactional
  public List<Long> cancelUnpaidPayoutsForReturnedSale(Long consignmentSaleId) {
    if (consignmentSaleId == null) {
      return List.of();
    }
    List<PayoutItem> items = payoutItemRepository.findByConsignmentSaleIdIn(List.of(consignmentSaleId));
    if (items.isEmpty()) {
      return List.of();
    }
    List<Long> alreadyPaidIds = new ArrayList<>();
    for (PayoutItem item : items) {
      Payout payout = item.getPayout();
      if (payout.getStatus() == PayoutStatus.PAID) {
        alreadyPaidIds.add(payout.getId());
        continue;
      }
      long remainingAmount = payout.getAmountVnd() - item.getAmountVnd();
      payoutItemRepository.delete(item);
      if (remainingAmount <= 0L) {
        payout.setStatus(PayoutStatus.FAILED);
        payout.setFailureReason("Huỷ giải ngân do giao dịch ký gửi được chấp nhận trả hàng (BR-56).");
        payoutRepository.save(payout);
      } else {
        payout.setAmountVnd(remainingAmount);
        payoutRepository.save(payout);
      }
    }
    return alreadyPaidIds;
  }

  @Override
  @Transactional
  public int generateDuePayouts() {
    Instant now = clock.instant();
    List<Commission> due =
        commissionRepository.findPayable(
            CommissionKind.ORDER,
            CommissionCollectionMode.DEDUCTED,
            CommissionStatus.SETTLED,
            now);

    Map<Long, List<Commission>> byLab =
        due.stream()
            .collect(
                Collectors.groupingBy(
                    Commission::getFilmLabId, LinkedHashMap::new, Collectors.toList()));

    List<EligibleCancellationFeeOrder> cancelledOrders =
        labelReader != null && commissionService != null
            ? labelReader.findPayableCancellationFeeOrders()
            : List.of();
    Map<Long, List<EligibleCancellationFeeOrder>> cancelledByLab =
        cancelledOrders.stream()
            .collect(
                Collectors.groupingBy(
                    EligibleCancellationFeeOrder::filmLabId,
                    LinkedHashMap::new,
                    Collectors.toList()));
    Map<Long, List<Long>> orderPackageIds =
        cancelledOrders.isEmpty()
            ? Map.of()
            : labelReader.findOrderPackageIds(
                cancelledOrders.stream()
                    .map(EligibleCancellationFeeOrder::serviceOrderId)
                    .toList());

    Set<Long> labIds = new LinkedHashSet<>();
    labIds.addAll(byLab.keySet());
    labIds.addAll(cancelledByLab.keySet());

    int created = 0;
    for (Long labId : labIds) {
      if (createPayoutForLab(
          labId,
          byLab.getOrDefault(labId, List.of()),
          cancelledByLab.getOrDefault(labId, List.of()),
          orderPackageIds)) {
        created++;
      }
    }
    log.info(
        "[PayoutService] Sinh payout: {} hoa hồng đơn đóng, {} đơn huỷ có phí, {} lab, tạo {} đợt",
        due.size(),
        cancelledOrders.size(),
        labIds.size(),
        created);
    return created;
  }

  @Override
  @Transactional
  public boolean createSellerPayoutIfAbsent(
      Long sellerAccountId, Long consignmentSaleId, long amountVnd) {
    if (amountVnd <= 0
        || payoutItemRepository.existsByConsignmentSaleIdAndRecipientType(
            consignmentSaleId, PayoutRecipientType.SELLER)) {
      return false;
    }

    Payout payout = new Payout();
    payout.setPayoutCode("PO" + generateCode(10));
    payout.setRecipientType(PayoutRecipientType.SELLER);
    payout.setRecipientAccountId(sellerAccountId);
    payout.setAmountVnd(amountVnd);
    payout.setStatus(PayoutStatus.PENDING);
    copyBankDetails(payout);
    Payout saved = payoutRepository.save(payout);

    PayoutItem item = new PayoutItem();
    item.setPayout(saved);
    item.setConsignmentSaleId(consignmentSaleId);
    item.setRecipientType(PayoutRecipientType.SELLER);
    item.setAmountVnd(amountVnd);
    payoutItemRepository.save(item);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.PAYOUT_CREATED,
            AuditTargetType.PAYOUT,
            saved.getId(),
            "Tạo payout người bán "
                + saved.getPayoutCode()
                + " cho giao dịch ký gửi #"
                + consignmentSaleId
                + ": "
                + amountVnd
                + " VND",
            null,
            Map.of("status", saved.getStatus().name(), "amountVnd", amountVnd)));
    return true;
  }

  /**
   * UC64, BR-54: tạo đợt chi trả {@code PENDING} phí ký gửi cho Film Lab đối với giao dịch ký gửi
   * {@code ONLINE} sau khi hết hạn đổi trả. Idempotent theo {@code (consignmentSaleId, FILM_LAB)}.
   */
  @Override
  @Transactional
  public boolean createLabConsignmentFeePayoutIfAbsent(
      Long filmLabId, Long consignmentSaleId, long consignmentFeeVnd) {
    if (consignmentFeeVnd <= 0
        || payoutItemRepository.existsByConsignmentSaleIdAndRecipientType(
            consignmentSaleId, PayoutRecipientType.FILM_LAB)) {
      return false;
    }

    Payout payout = new Payout();
    payout.setPayoutCode("PO" + generateCode(10));
    payout.setRecipientType(PayoutRecipientType.FILM_LAB);
    payout.setFilmLabId(filmLabId);
    payout.setAmountVnd(consignmentFeeVnd);
    payout.setStatus(PayoutStatus.PENDING);
    copyBankDetails(payout);
    Payout saved = payoutRepository.save(payout);

    PayoutItem item = new PayoutItem();
    item.setPayout(saved);
    item.setConsignmentSaleId(consignmentSaleId);
    item.setRecipientType(PayoutRecipientType.FILM_LAB);
    item.setAmountVnd(consignmentFeeVnd);
    payoutItemRepository.save(item);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.PAYOUT_CREATED,
            AuditTargetType.PAYOUT,
            saved.getId(),
            "Tạo payout phí ký gửi "
                + saved.getPayoutCode()
                + " cho lab #"
                + filmLabId
                + " từ giao dịch #"
                + consignmentSaleId
                + ": "
                + consignmentFeeVnd
                + " VND",
            null,
            Map.of("status", saved.getStatus().name(), "amountVnd", consignmentFeeVnd)));
    return true;
  }

  @Override
  @Transactional(readOnly = true)
  public PayoutAccountResponse getMyPersonalPayoutAccount(AuthenticatedAccount account) {
    PayoutAccount payoutAccount =
        payoutAccountRepository
            .findByUserAccountId(account.id())
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.PAYOUT_ACCOUNT_NOT_FOUND,
                        "Chưa khai báo tài khoản ngân hàng nhận tiền."));
    return payoutAccountMapper.toResponse(payoutAccount);
  }

  @Override
  @Transactional
  public PayoutAccountResponse updateMyPersonalPayoutAccount(
      UpdatePayoutAccountRequest request, AuthenticatedAccount account) {
    PayoutAccount payoutAccount =
        payoutAccountRepository
            .findByUserAccountId(account.id())
            .orElseGet(
                () -> {
                  PayoutAccount created = new PayoutAccount();
                  created.setUserAccountId(account.id());
                  return created;
                });
    payoutAccount.setBankName(request.bankName().trim());
    payoutAccount.setBankAccountNumber(request.bankAccountNumber());
    payoutAccount.setAccountHolderName(request.accountHolderName().trim());
    PayoutAccount saved = payoutAccountRepository.save(payoutAccount);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.PAYOUT_ACCOUNT_UPDATED,
            AuditTargetType.PAYOUT_ACCOUNT,
            saved.getId(),
            "Tài khoản #" + account.id() + " cập nhật tài khoản ngân hàng nhận tiền",
            null,
            Map.of("bankName", saved.getBankName())));
    return payoutAccountMapper.toResponse(saved);
  }

  /**
   * UC35, BR-31: biên lai chuyển khoản bắt buộc; thông tin ngân hàng được sao chép vào bản ghi
   * {@code payouts} để việc đổi tài khoản nhận tiền về sau không làm thay đổi lịch sử giải ngân.
   */
  @Override
  @Transactional
  public PayoutResponse markPaid(
      Long payoutId, MultipartFile receipt, AuthenticatedAccount adminAccount) {
    requireAdmin(adminAccount);
    if (receipt == null || receipt.isEmpty()) {
      throw new BusinessException(
          ErrorCode.PAYOUT_RECEIPT_REQUIRED, "Cần đính kèm biên lai chuyển khoản.");
    }
    Payout payout =
        payoutRepository
            .findByIdForUpdate(payoutId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.PAYOUT_NOT_FOUND, "Không tìm thấy đợt chi trả."));
    if (payout.getStatus() != PayoutStatus.PENDING) {
      throw new BusinessException(
          ErrorCode.PAYOUT_INVALID_STATE,
          "Chỉ ghi nhận chuyển khoản cho đợt chi trả đang chờ (PENDING).");
    }

    if (payout.getBankAccountNumber() == null && !copyBankDetails(payout)) {
      throw new BusinessException(
          ErrorCode.PAYOUT_ACCOUNT_REQUIRED,
          "Người nhận chưa khai báo tài khoản ngân hàng để chuyển khoản.");
    }

    String blobKey = uploadReceipt(receipt);
    Instant now = clock.instant();
    final Map<String, Object> before = Map.of("status", payout.getStatus().name());

    payout.setStatus(PayoutStatus.PAID);
    payout.setReceiptBlobKey(blobKey);
    payout.setExecutedByAccountId(adminAccount.id());
    payout.setPaidAt(now);
    Payout saved = payoutRepository.save(payout);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.PAYOUT_EXECUTED,
            AuditTargetType.PAYOUT,
            saved.getId(),
            "Admin ghi nhận chuyển khoản "
                + saved.getAmountVnd()
                + " VND cho "
                + saved.getPayoutCode(),
            before,
            Map.of("status", saved.getStatus().name(), "paidAt", now.toString())));

    notifyRecipient(saved);
    log.info(
        "[PayoutService] Payout {} đã chi trả, số tiền {} VND",
        saved.getPayoutCode(),
        saved.getAmountVnd());
    return enrichSingle(saved, payoutItemRepository.findByPayoutId(saved.getId()));
  }

  /** UH-24: Admin ghi nhận chuyển khoản thất bại để người nhận kiểm tra/cập nhật tài khoản ngân hàng. */
  @Override
  @Transactional
  public PayoutResponse markFailed(
      Long payoutId, FailPayoutRequest request, AuthenticatedAccount adminAccount) {
    requireAdmin(adminAccount);
    Payout payout =
        payoutRepository
            .findByIdForUpdate(payoutId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.PAYOUT_NOT_FOUND, "Không tìm thấy đợt chi trả."));
    if (payout.getStatus() != PayoutStatus.PENDING) {
      throw new BusinessException(
          ErrorCode.PAYOUT_INVALID_STATE,
          "Chỉ đánh dấu thất bại cho đợt chi trả đang chờ (PENDING).");
    }
    String reason = request.failureReason().trim();
    if (reason.length() < 5) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, "Lý do chuyển khoản thất bại phải từ 5 đến 500 ký tự.");
    }
    Map<String, Object> before = Map.of("status", payout.getStatus().name());
    payout.setStatus(PayoutStatus.FAILED);
    payout.setFailureReason(reason);
    Payout saved = payoutRepository.save(payout);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.PAYOUT_FAILED,
            AuditTargetType.PAYOUT,
            saved.getId(),
            "Admin đánh dấu chuyển khoản thất bại cho " + saved.getPayoutCode() + ": " + reason,
            before,
            Map.of("status", saved.getStatus().name(), "failureReason", reason)));

    notifyRecipientFailed(saved, reason);
    return enrichSingle(saved, payoutItemRepository.findByPayoutId(saved.getId()));
  }

  /** UH-24: đặt lại đợt chi trả thất bại về {@code PENDING} và cập nhật lại snapshot STK mới nhất. */
  @Override
  @Transactional
  public PayoutResponse retryPayout(Long payoutId, AuthenticatedAccount adminAccount) {
    requireAdmin(adminAccount);
    Payout payout =
        payoutRepository
            .findByIdForUpdate(payoutId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.PAYOUT_NOT_FOUND, "Không tìm thấy đợt chi trả."));
    if (payout.getStatus() != PayoutStatus.FAILED) {
      throw new BusinessException(
          ErrorCode.PAYOUT_INVALID_STATE,
          "Chỉ thử lại được cho đợt chi trả đang ở trạng thái thất bại (FAILED).");
    }
    if (!copyBankDetails(payout) && payout.getBankAccountNumber() == null) {
      throw new BusinessException(
          ErrorCode.PAYOUT_ACCOUNT_REQUIRED,
          "Người nhận chưa khai báo tài khoản ngân hàng để thử lại chuyển khoản.");
    }
    String previousReason = payout.getFailureReason();
    payout.setStatus(PayoutStatus.PENDING);
    payout.setFailureReason(null);
    Payout saved = payoutRepository.save(payout);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.PAYOUT_RETRIED,
            AuditTargetType.PAYOUT,
            saved.getId(),
            "Admin đưa đợt chi trả " + saved.getPayoutCode() + " về PENDING để chuyển khoản lại",
            Map.of(
                "status",
                PayoutStatus.FAILED.name(),
                "failureReason",
                previousReason == null ? "" : previousReason),
            Map.of("status", saved.getStatus().name())));

    return enrichSingle(saved, payoutItemRepository.findByPayoutId(saved.getId()));
  }

  @Override
  @Transactional(readOnly = true)
  public PayoutAccountResponse getMyPayoutAccount(AuthenticatedAccount ownerAccount) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccount.id());
    PayoutAccount account =
        payoutAccountRepository
            .findByFilmLabId(lab.getId())
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.PAYOUT_ACCOUNT_NOT_FOUND,
                        "Lab chưa khai báo tài khoản nhận tiền."));
    return payoutAccountMapper.toResponse(account);
  }

  @Override
  @Transactional
  public PayoutAccountResponse updateMyPayoutAccount(
      UpdatePayoutAccountRequest request, AuthenticatedAccount ownerAccount) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccount.id());
    PayoutAccount account =
        payoutAccountRepository
            .findByFilmLabId(lab.getId())
            .orElseGet(
                () -> {
                  PayoutAccount created = new PayoutAccount();
                  created.setFilmLabId(lab.getId());
                  return created;
                });
    account.setBankName(request.bankName().trim());
    account.setBankAccountNumber(request.bankAccountNumber());
    account.setAccountHolderName(request.accountHolderName().trim());
    PayoutAccount saved = payoutAccountRepository.save(account);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.PAYOUT_ACCOUNT_UPDATED,
            AuditTargetType.PAYOUT_ACCOUNT,
            saved.getId(),
            "Lab #" + lab.getId() + " cập nhật tài khoản nhận tiền",
            null,
            Map.of("bankName", saved.getBankName())));
    return payoutAccountMapper.toResponse(saved);
  }

  @Override
  @Transactional(readOnly = true)
  public Page<PayoutResponse> getMyLabPayouts(
      Pageable pageable, AuthenticatedAccount ownerAccount) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccount.id());
    return mapPageWithItems(payoutRepository.findByFilmLabId(lab.getId(), pageable));
  }

  @Override
  @Transactional(readOnly = true)
  public Page<PayoutResponse> getMySellerPayouts(
      Pageable pageable, AuthenticatedAccount account) {
    return mapPageWithItems(payoutRepository.findByRecipientAccountId(account.id(), pageable));
  }

  @Override
  @Transactional(readOnly = true)
  public Page<PayoutResponse> getAllPayouts(
      PayoutStatus status, Pageable pageable, AuthenticatedAccount adminAccount) {
    requireAdmin(adminAccount);
    Page<Payout> page =
        status != null
            ? payoutRepository.findByStatus(status, pageable)
            : payoutRepository.findAll(pageable);
    return mapPageWithItems(page);
  }

  @Override
  @Transactional(readOnly = true)
  public Page<PayoutResponse> getAllPayouts(
      AdminPayoutFilter filter, Pageable pageable, AuthenticatedAccount adminAccount) {
    requireAdmin(adminAccount);
    if (filter == null
        || (filter.recipientType() == null
            && filter.filmLabId() == null
            && (filter.payoutCode() == null || filter.payoutCode().isBlank())
            && filter.from() == null
            && filter.to() == null)) {
      return getAllPayouts(filter != null ? filter.status() : null, pageable, adminAccount);
    }
    Page<Payout> page = payoutRepository.findAll(PayoutRepository.byFilter(filter), pageable);
    return mapPageWithItems(page);
  }

  @Override
  @Transactional(readOnly = true)
  public PayoutResponse getPayoutById(Long payoutId, AuthenticatedAccount account) {
    Payout payout =
        payoutRepository
            .findById(payoutId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.PAYOUT_NOT_FOUND, "Không tìm thấy đợt chi trả."));
    if (account.role() != UserAccountRole.ADMIN) {
      if (payout.getRecipientType() == PayoutRecipientType.SELLER) {
        if (!Objects.equals(payout.getRecipientAccountId(), account.id())) {
          throw new BusinessException(
              ErrorCode.ACCESS_DENIED, "Bạn không có quyền xem đợt chi trả này.");
        }
      } else {
        FilmLab lab = labAccessService.requireOwnedLab(account.id());
        if (!Objects.equals(payout.getFilmLabId(), lab.getId())) {
          throw new BusinessException(
              ErrorCode.LAB_ACCESS_DENIED, "Bạn không có quyền xem đợt chi trả này.");
        }
      }
    }
    return enrichSingle(payout, payoutItemRepository.findByPayoutId(payout.getId()));
  }

  private PayoutResponse enrichSingle(Payout payout, List<PayoutItem> items) {
    if (labelReader == null) {
      return payoutMapper.toResponse(payout, items);
    }
    List<PayoutResponse> mapped =
        enrichPayoutBatch(
            List.of(payout),
            Map.of(payout.getId(), items == null ? List.of() : items));
    return mapped.get(0);
  }

  private Page<PayoutResponse> mapPageWithItems(Page<Payout> page) {
    List<Long> payoutIds = page.getContent().stream().map(Payout::getId).toList();
    Map<Long, List<PayoutItem>> itemsByPayout =
        payoutIds.isEmpty()
            ? Map.of()
            : payoutItemRepository.findByPayoutIdIn(payoutIds).stream()
                .collect(Collectors.groupingBy(item -> item.getPayout().getId()));
    if (labelReader == null || page.isEmpty()) {
      return page.map(
          payout ->
              payoutMapper.toResponse(
                  payout, itemsByPayout.getOrDefault(payout.getId(), List.of())));
    }
    Map<Long, PayoutResponse> enrichedById =
        enrichPayoutBatch(page.getContent(), itemsByPayout).stream()
            .collect(Collectors.toMap(PayoutResponse::id, r -> r));
    return page.map(payout -> enrichedById.get(payout.getId()));
  }

  private List<PayoutResponse> enrichPayoutBatch(
      List<Payout> payouts, Map<Long, List<PayoutItem>> itemsByPayout) {
    Set<Long> labIds = new HashSet<>();
    Set<Long> sellerIds = new HashSet<>();
    Set<Long> orderIds = new HashSet<>();
    Set<Long> saleIds = new HashSet<>();

    for (Payout p : payouts) {
      if (p.getFilmLabId() != null) {
        labIds.add(p.getFilmLabId());
      }
      if (p.getRecipientAccountId() != null) {
        sellerIds.add(p.getRecipientAccountId());
      }
      for (PayoutItem item : itemsByPayout.getOrDefault(p.getId(), List.of())) {
        if (item.getServiceOrderId() != null) {
          orderIds.add(item.getServiceOrderId());
        }
        if (item.getConsignmentSaleId() != null) {
          saleIds.add(item.getConsignmentSaleId());
        }
      }
    }

    Map<Long, String> labNames = labelReader.findLabNames(labIds);
    Map<Long, AccountLabel> sellerLabels = labelReader.findAccountLabels(sellerIds);
    Map<Long, OrderRef> orderRefs = labelReader.findOrderRefs(orderIds);
    Map<Long, SaleRef> saleRefs = labelReader.findSaleRefs(saleIds);

    Map<Long, Long> orderCommissions =
        orderIds.isEmpty()
            ? Map.of()
            : commissionRepository
                .findByServiceOrderIdInAndKind(orderIds, CommissionKind.ORDER)
                .stream()
                .collect(
                    Collectors.toMap(
                        Commission::getServiceOrderId,
                        Commission::getAmountVnd,
                        (first, second) -> first));

    Set<Long> configuredLabIds =
        labIds.isEmpty()
            ? Set.of()
            : payoutAccountRepository.findByFilmLabIdIn(labIds).stream()
                .map(PayoutAccount::getFilmLabId)
                .collect(Collectors.toSet());
    Set<Long> configuredSellerIds =
        sellerIds.isEmpty()
            ? Set.of()
            : payoutAccountRepository.findByUserAccountIdIn(sellerIds).stream()
                .map(PayoutAccount::getUserAccountId)
                .collect(Collectors.toSet());

    List<PayoutResponse> responses = new ArrayList<>(payouts.size());
    for (Payout payout : payouts) {
      String displayName;
      boolean hasAccount;
      if (payout.getRecipientType() == PayoutRecipientType.FILM_LAB) {
        displayName = payout.getFilmLabId() != null ? labNames.get(payout.getFilmLabId()) : null;
        hasAccount =
            (payout.getBankAccountNumber() != null && !payout.getBankAccountNumber().isBlank())
                || (payout.getFilmLabId() != null
                    && configuredLabIds.contains(payout.getFilmLabId()));
      } else {
        AccountLabel label =
            payout.getRecipientAccountId() != null
                ? sellerLabels.get(payout.getRecipientAccountId())
                : null;
        displayName = label != null ? label.displayName() : null;
        hasAccount =
            (payout.getBankAccountNumber() != null && !payout.getBankAccountNumber().isBlank())
                || (payout.getRecipientAccountId() != null
                    && configuredSellerIds.contains(payout.getRecipientAccountId()));
      }

      List<PayoutItemResponse> mappedItems = new ArrayList<>();
      for (PayoutItem item : itemsByPayout.getOrDefault(payout.getId(), List.of())) {
        if (item.getServiceOrderId() != null) {
          OrderRef ref = orderRefs.get(item.getServiceOrderId());
          boolean isCancelled = ref != null && "CANCELLED".equals(ref.status());
          String itemType = isCancelled ? "CANCELLATION_FEE" : "ORDER_REVENUE";
          Long commVnd;
          Long grossVnd;
          if (isCancelled) {
            grossVnd =
                ref.cancellationFeeVnd() != null ? ref.cancellationFeeVnd() : item.getAmountVnd();
            commVnd =
                grossVnd != null && item.getAmountVnd() != null
                    ? Math.max(0L, grossVnd - item.getAmountVnd())
                    : null;
          } else {
            commVnd = orderCommissions.get(item.getServiceOrderId());
            grossVnd =
                commVnd != null && item.getAmountVnd() != null
                    ? item.getAmountVnd() + commVnd
                    : (ref != null ? ref.effectiveTotalVnd() : null);
          }
          mappedItems.add(
              new PayoutItemResponse(
                  item.getId(),
                  item.getServiceOrderId(),
                  null,
                  ref != null ? ref.orderCode() : null,
                  itemType,
                  grossVnd,
                  commVnd,
                  item.getAmountVnd()));
        } else {
          SaleRef saleRef = saleRefs.get(item.getConsignmentSaleId());
          mappedItems.add(
              new PayoutItemResponse(
                  item.getId(),
                  null,
                  item.getConsignmentSaleId(),
                  saleRef != null ? saleRef.saleCode() : null,
                  "CONSIGNMENT_SALE",
                  saleRef != null ? saleRef.itemPriceVnd() : null,
                  saleRef != null ? saleRef.commissionVnd() : null,
                  item.getAmountVnd()));
        }
      }
      responses.add(
          payoutMapper.toEnrichedResponse(payout, displayName, hasAccount, mappedItems));
    }
    return responses;
  }

  private boolean createPayoutForLab(
      Long filmLabId,
      List<Commission> commissions,
      List<EligibleCancellationFeeOrder> cancelledOrders,
      Map<Long, List<Long>> orderPackageIds) {
    List<PayoutItem> items = new ArrayList<>();
    long total = 0;
    for (Commission commission : commissions) {
      long amount =
          paymentService.netPaidForOrder(commission.getServiceOrderId())
              - commission.getAmountVnd();
      if (amount <= 0) {
        log.warn(
            "[PayoutService] Bỏ qua đơn #{}: số tiền chi trả {} VND không dương",
            commission.getServiceOrderId(),
            amount);
        continue;
      }
      PayoutItem item = new PayoutItem();
      item.setServiceOrderId(commission.getServiceOrderId());
      item.setRecipientType(PayoutRecipientType.FILM_LAB);
      item.setAmountVnd(amount);
      items.add(item);
      total += amount;
    }

    // BE2-03 (KG-23, HD-04): đưa phần phí huỷ 20% của đơn ONLINE vào payout lab sau khi trừ
    // hoàn tiền phát sinh từ khiếu nại và trừ hoa hồng nền tảng.
    for (EligibleCancellationFeeOrder cancelled : cancelledOrders) {
      long netRetained = paymentService.netPaidForOrder(cancelled.serviceOrderId());
      long feeBase = Math.min(cancelled.cancellationFeeVnd(), Math.max(0L, netRetained));
      if (feeBase <= 0) {
        continue;
      }
      BigDecimal rate =
          commissionService.resolveCommissionRate(
              filmLabId, orderPackageIds.getOrDefault(cancelled.serviceOrderId(), List.of()));
      long commissionOnFee =
          BigDecimal.valueOf(feeBase)
              .multiply(rate)
              .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP)
              .longValue();
      long amount = feeBase - commissionOnFee;
      if (amount <= 0) {
        log.warn(
            "[PayoutService] Bỏ qua phí huỷ đơn #{}: số tiền chi trả {} VND không dương",
            cancelled.serviceOrderId(),
            amount);
        continue;
      }
      PayoutItem item = new PayoutItem();
      item.setServiceOrderId(cancelled.serviceOrderId());
      item.setRecipientType(PayoutRecipientType.FILM_LAB);
      item.setAmountVnd(amount);
      items.add(item);
      total += amount;
    }
    if (items.isEmpty()) {
      return false;
    }

    Payout payout = new Payout();
    payout.setPayoutCode("PO" + generateCode(10));
    payout.setRecipientType(PayoutRecipientType.FILM_LAB);
    payout.setFilmLabId(filmLabId);
    payout.setAmountVnd(total);
    payout.setStatus(PayoutStatus.PENDING);
    copyBankDetails(payout);
    Payout saved = payoutRepository.save(payout);

    items.forEach(item -> item.setPayout(saved));
    payoutItemRepository.saveAll(items);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.PAYOUT_CREATED,
            AuditTargetType.PAYOUT,
            saved.getId(),
            "Tạo payout "
                + saved.getPayoutCode()
                + " cho lab #"
                + filmLabId
                + ": "
                + total
                + " VND, "
                + items.size()
                + " đơn",
            null,
            Map.of("status", saved.getStatus().name(), "amountVnd", total)));
    return true;
  }

  private boolean copyBankDetails(Payout payout) {
    PayoutAccount account =
        payout.getRecipientType() == PayoutRecipientType.FILM_LAB
            ? payoutAccountRepository.findByFilmLabId(payout.getFilmLabId()).orElse(null)
            : payoutAccountRepository
                .findByUserAccountId(payout.getRecipientAccountId())
                .orElse(null);
    if (account == null) {
      return false;
    }
    payout.setBankName(account.getBankName());
    payout.setBankAccountNumber(account.getBankAccountNumber());
    payout.setAccountHolderName(account.getAccountHolderName());
    return true;
  }

  private String uploadReceipt(MultipartFile receipt) {
    try (InputStream in = receipt.getInputStream()) {
      return storageClient.upload(
          StoragePurpose.PAYOUT_RECEIPT, receipt.getOriginalFilename(), in, receipt.getSize());
    } catch (IOException ex) {
      throw new BusinessException(
          ErrorCode.STORAGE_UNAVAILABLE, "Không đọc được file biên lai.");
    }
  }

  private void notifyRecipient(Payout payout) {
    Long recipientId = resolveRecipientAccountId(payout);
    notificationService.notify(
        recipientId,
        NotificationType.PAYMENT,
        "Đã chi trả " + payout.getPayoutCode(),
        "Sàn đã chuyển khoản "
            + payout.getAmountVnd()
            + " VND cho đợt chi trả "
            + payout.getPayoutCode()
            + ".",
        null);
  }

  private void notifyRecipientFailed(Payout payout, String reason) {
    Long recipientId = resolveRecipientAccountId(payout);
    notificationService.notify(
        recipientId,
        NotificationType.PAYMENT,
        "Chuyển khoản thất bại cho đợt chi trả " + payout.getPayoutCode(),
        "Đợt chi trả "
            + payout.getPayoutCode()
            + " chưa chuyển khoản được ("
            + reason
            + "). Vui lòng kiểm tra và cập nhật thông tin tài khoản ngân hàng nhận tiền.",
        null);
  }

  private Long resolveRecipientAccountId(Payout payout) {
    return payout.getRecipientType() == PayoutRecipientType.FILM_LAB
        ? filmLabService.getLabForOrdering(payout.getFilmLabId()).ownerAccountId()
        : payout.getRecipientAccountId();
  }

  private void requireAdmin(AuthenticatedAccount account) {
    if (account.role() != UserAccountRole.ADMIN) {
      throw new BusinessException(
          ErrorCode.ACCESS_DENIED, "Chỉ Quản trị viên mới được thực hiện thao tác này.");
    }
  }

  private String generateCode(int len) {
    StringBuilder sb = new StringBuilder(len);
    for (int i = 0; i < len; i++) {
      sb.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
    }
    return sb.toString();
  }
}
