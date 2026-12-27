package com.fa26se088.filmlink.service.payment.impl;

import com.fa26se088.filmlink.client.payment.PaymentGatewayClient;
import com.fa26se088.filmlink.client.payment.VnPayClient;
import com.fa26se088.filmlink.client.payment.VnPayQueryDrResponse;
import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.payment.request.CreateVnPayPaymentUrlRequest;
import com.fa26se088.filmlink.dto.payment.response.OrderPaymentSummaryResponse;
import com.fa26se088.filmlink.dto.payment.response.PaymentLink;
import com.fa26se088.filmlink.dto.payment.response.PaymentResponse;
import com.fa26se088.filmlink.dto.payment.response.PaymentReturnResponse;
import com.fa26se088.filmlink.dto.payment.response.VnPayIpnResponse;
import com.fa26se088.filmlink.dto.payment.response.VnPayPaymentUrlResponse;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.entity.payment.Payment;
import com.fa26se088.filmlink.entity.payment.PaymentGatewayEvent;
import com.fa26se088.filmlink.entity.payment.enums.PaymentConfirmationStatus;
import com.fa26se088.filmlink.entity.payment.enums.PaymentDirection;
import com.fa26se088.filmlink.entity.payment.enums.PaymentGatewayEventType;
import com.fa26se088.filmlink.entity.payment.enums.PaymentMethod;
import com.fa26se088.filmlink.entity.payment.enums.PaymentPurpose;
import com.fa26se088.filmlink.entity.payment.enums.PaymentStatus;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.payment.PaymentMapper;
import com.fa26se088.filmlink.repository.payment.PaymentGatewayEventRepository;
import com.fa26se088.filmlink.repository.payment.PaymentRepository;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.security.CurrentAccount;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import com.fa26se088.filmlink.service.payment.PaymentService;
import com.fa26se088.filmlink.service.payment.event.PaymentSucceededEvent;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Triển khai dịch vụ thanh toán lõi (UC30, BR-09, BR-17, BR-18).
 */
@Slf4j
@Service
public class PaymentServiceImpl implements PaymentService {

  private static final String DEFAULT_LOCALE = "vn";
  private static final String TXN_REF_ALPHABET = "0123456789ABCDEFGHJKLMNPQRSTUVWXYZ";
  private static final int TXN_REF_LENGTH = 12;
  private static final int DEFAULT_PAYMENT_TTL_MINUTES = 15;
  private static final int DEFAULT_RECONCILE_MINUTES = 15;
  private static final int RECONCILE_WINDOW_HOURS = 24;
  private static final int MAX_QUERY_DR_ATTEMPTS = 5;
  private static final SecureRandom SECURE_RANDOM = new SecureRandom();

  private final PaymentRepository paymentRepository;
  private final PaymentGatewayEventRepository paymentGatewayEventRepository;
  private final PaymentGatewayClient paymentGatewayClient;
  private final PaymentMapper paymentMapper;
  private final AuditLogService auditLogService;
  private final SystemParameterService systemParameterService;
  private final ApplicationEventPublisher eventPublisher;
  private final Clock clock;
  private final VnPayClient vnPayClient; // Giữ để phục vụ method spike sandbox URL và QueryDR
  private final NamedParameterJdbcTemplate jdbcTemplate;
  private final PlatformTransactionManager transactionManager;
  private final TransactionTemplate requiresNewTx;

  @Autowired
  public PaymentServiceImpl(
      PaymentRepository paymentRepository,
      PaymentGatewayEventRepository paymentGatewayEventRepository,
      PaymentGatewayClient paymentGatewayClient,
      PaymentMapper paymentMapper,
      AuditLogService auditLogService,
      SystemParameterService systemParameterService,
      ApplicationEventPublisher eventPublisher,
      Clock clock,
      VnPayClient vnPayClient,
      NamedParameterJdbcTemplate jdbcTemplate,
      PlatformTransactionManager transactionManager) {
    this.paymentRepository = paymentRepository;
    this.paymentGatewayEventRepository = paymentGatewayEventRepository;
    this.paymentGatewayClient = paymentGatewayClient;
    this.paymentMapper = paymentMapper;
    this.auditLogService = auditLogService;
    this.systemParameterService = systemParameterService;
    this.eventPublisher = eventPublisher;
    this.clock = clock;
    this.vnPayClient = vnPayClient;
    this.jdbcTemplate = jdbcTemplate;
    this.transactionManager = transactionManager;
    if (transactionManager != null) {
      TransactionTemplate template = new TransactionTemplate(transactionManager);
      template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
      this.requiresNewTx = template;
    } else {
      this.requiresNewTx = null;
    }
  }

  public PaymentServiceImpl(
      PaymentRepository paymentRepository,
      PaymentGatewayEventRepository paymentGatewayEventRepository,
      PaymentGatewayClient paymentGatewayClient,
      PaymentMapper paymentMapper,
      AuditLogService auditLogService,
      SystemParameterService systemParameterService,
      ApplicationEventPublisher eventPublisher,
      Clock clock,
      VnPayClient vnPayClient) {
    this(
        paymentRepository,
        paymentGatewayEventRepository,
        paymentGatewayClient,
        paymentMapper,
        auditLogService,
        systemParameterService,
        eventPublisher,
        clock,
        vnPayClient,
        null,
        null);
  }

  /**
   * UC30: tạo giao dịch ORDER_PAYMENT (IN, VNPAY, PENDING) và URL VNPay. Số tiền do {@code order}
   * tính; gọi lại khi còn giao dịch PENDING cùng số tiền chưa hết hạn thì trả lại link đó.
   */
  @Override
  @Transactional
  public PaymentLink createOrderPayment(
      Long serviceOrderId, Long payerAccountId, long amountVnd, String clientIp) {
    return createOrderInPayment(
        PaymentPurpose.ORDER_PAYMENT,
        serviceOrderId,
        payerAccountId,
        amountVnd,
        clientIp,
        "Thanh toan don hang FilmLink #" + serviceOrderId,
        null);
  }

  /** BR-18: thanh toán bổ sung (ORDER_TOP_UP) sau khi lab chốt giá; số tiền do {@code order} tính. */
  @Override
  @Transactional
  public PaymentLink createOrderTopUp(
      Long serviceOrderId, Long payerAccountId, long amountVnd, String clientIp) {
    return createOrderInPayment(
        PaymentPurpose.ORDER_TOP_UP,
        serviceOrderId,
        payerAccountId,
        amountVnd,
        clientIp,
        "Thanh toan bo sung don hang FilmLink #" + serviceOrderId,
        null);
  }

  /** UC62: tạo link thanh toán trực tuyến cho giao dịch mua thiết bị ký gửi (SALE_PAYMENT). */
  @Override
  @Transactional
  public PaymentLink createSalePayment(
      Long consignmentSaleId, Long buyerAccountId, long amountVnd, String clientIp) {
    return createSalePayment(consignmentSaleId, buyerAccountId, amountVnd, clientIp, null);
  }

  /** Như trên, trình duyệt quay về {@code returnUrl} do FE gửi (phải nằm trong allowlist). */
  @Override
  @Transactional
  public PaymentLink createSalePayment(
      Long consignmentSaleId,
      Long buyerAccountId,
      long amountVnd,
      String clientIp,
      String returnUrl) {
    requireAllowedReturnUrl(returnUrl);
    if (consignmentSaleId == null || buyerAccountId == null) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, "Thiếu mã giao dịch ký gửi hoặc tài khoản người mua.");
    }
    if (amountVnd <= 0) {
      throw new BusinessException(
          ErrorCode.PAYMENT_INVALID_STATE, "Số tiền thanh toán phải lớn hơn 0.");
    }
    if (!paymentGatewayClient.isConfigured()) {
      throw new BusinessException(
          ErrorCode.PAYMENT_GATEWAY_NOT_CONFIGURED,
          "Cổng thanh toán chưa được cấu hình. Vui lòng liên hệ quản trị viên.");
    }

    Instant now = clock.instant();
    String orderInfo = "Thanh toan mua thiet bi ky gui FilmLink #" + consignmentSaleId;
    Optional<Payment> pending =
        paymentRepository.findReusableSalePending(
            consignmentSaleId,
            PaymentPurpose.SALE_PAYMENT,
            PaymentStatus.PENDING,
            amountVnd,
            now);
    if (pending.isPresent()) {
      Payment existing = pending.get();
      String url = buildGatewayUrl(existing, orderInfo, clientIp, returnUrl);
      return new PaymentLink(
          existing.getId(), existing.getTransactionCode(), url, existing.getPaymentUrlExpiresAt());
    }

    String txnRef = generateTxnRef();
    int ttlMinutes = resolvePaymentLinkTtlMinutes();
    Instant expiresAt = now.plus(Duration.ofMinutes(ttlMinutes));

    Payment payment = new Payment();
    payment.setTransactionCode(txnRef);
    payment.setPurpose(PaymentPurpose.SALE_PAYMENT);
    payment.setDirection(PaymentDirection.IN);
    payment.setMethod(PaymentMethod.VNPAY);
    payment.setStatus(PaymentStatus.PENDING);
    payment.setAmountVnd(amountVnd);
    payment.setConsignmentSaleId(consignmentSaleId);
    payment.setCounterpartyAccountId(buyerAccountId);
    payment.setPaymentUrlExpiresAt(expiresAt);
    payment.setConfirmationStatus(PaymentConfirmationStatus.NOT_REQUIRED);

    Payment saved = paymentRepository.save(payment);
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.PAYMENT_CREATED,
            AuditTargetType.PAYMENT,
            saved.getId(),
            "Tạo lượt thanh toán SALE_PAYMENT "
                + txnRef
                + " cho giao dịch ký gửi #"
                + consignmentSaleId
                + " số tiền "
                + amountVnd
                + " VND",
            null,
            null));

    String paymentUrl = buildGatewayUrl(saved, orderInfo, clientIp, returnUrl);
    return new PaymentLink(saved.getId(), txnRef, paymentUrl, expiresAt);
  }

  /** Tổng SUCCEEDED chiều IN trừ tổng SUCCEEDED chiều OUT của đơn. */
  @Override
  @Transactional(readOnly = true)
  public long netPaidForOrder(Long serviceOrderId) {
    long net = 0;
    for (Payment p : paymentRepository.findByServiceOrderId(serviceOrderId)) {
      if (p.getStatus() != PaymentStatus.SUCCEEDED) {
        continue;
      }
      net += p.getDirection() == PaymentDirection.IN ? p.getAmountVnd() : -p.getAmountVnd();
    }
    return net;
  }

  @Override
  @Transactional(readOnly = true)
  public OrderPaymentSummaryResponse getOrderPaymentSummary(Long serviceOrderId, String clientIp) {
    List<Payment> payments =
        paymentRepository.findByServiceOrderIdOrderByCreatedAtDesc(serviceOrderId);
    if (payments.isEmpty()) {
      return null;
    }
    long netPaid = 0;
    for (Payment p : payments) {
      if (p.getStatus() == PaymentStatus.SUCCEEDED) {
        netPaid += p.getDirection() == PaymentDirection.IN ? p.getAmountVnd() : -p.getAmountVnd();
      }
    }
    Payment latest =
        payments.stream()
            .filter(p -> p.getDirection() == PaymentDirection.IN)
            .findFirst()
            .orElse(payments.get(0));
    String url = buildActivePendingUrl(latest, clientIp);
    return new OrderPaymentSummaryResponse(
        latest.getId(),
        latest.getTransactionCode(),
        latest.getPurpose(),
        latest.getMethod(),
        latest.getStatus(),
        latest.getAmountVnd(),
        netPaid,
        url,
        latest.getPaymentUrlExpiresAt(),
        latest.getSucceededAt());
  }

  @Override
  @Transactional
  public void cancelPendingOrderPayments(Long serviceOrderId, String reason) {
    List<Payment> payments = paymentRepository.findByServiceOrderId(serviceOrderId);
    for (Payment p : payments) {
      if (p.getStatus() != PaymentStatus.PENDING) {
        continue;
      }
      p.setStatus(PaymentStatus.CANCELLED);
      p.setFailureReason(reason);
      Payment saved = paymentRepository.save(p);
      auditLogService.recordSuccess(
          new AuditEntry(
              AuditAction.PAYMENT_CANCELLED,
              AuditTargetType.PAYMENT,
              saved.getId(),
              "Huỷ lượt thanh toán PENDING "
                  + saved.getTransactionCode()
                  + " do huỷ đơn #"
                  + serviceOrderId,
              Map.of("status", PaymentStatus.PENDING.name()),
              Map.of("status", saved.getStatus().name())));
    }
  }

  @Override
  public int expireStalePendingPayments() {
    Instant now = clock.instant();
    List<Long> staleIds =
        paymentRepository.findStalePendingIds(
            PaymentStatus.PENDING,
            PaymentDirection.IN,
            List.of(PaymentPurpose.ORDER_PAYMENT, PaymentPurpose.ORDER_TOP_UP),
            now);
    int expiredCount = 0;
    for (Long paymentId : staleIds) {
      try {
        boolean expired = executeInRequiresNew(() -> expireSinglePendingPayment(paymentId, now));
        if (expired) {
          expiredCount++;
        }
      } catch (RuntimeException ex) {
        log.error(
            "[PaymentService] Lỗi khi hết hạn giao dịch paymentId={}, bỏ qua để tiếp tục batch: {}",
            paymentId,
            ex.getMessage());
      }
    }
    log.info(
        "[PaymentService] Hết hạn {}/{} lượt thanh toán chưa có IPN.",
        expiredCount,
        staleIds.size());
    return expiredCount;
  }

  private boolean expireSinglePendingPayment(Long paymentId, Instant now) {
    Optional<Payment> opt = paymentRepository.findByIdForUpdate(paymentId);
    if (opt.isEmpty()) {
      return false;
    }
    Payment payment = opt.get();
    if (payment.getStatus() != PaymentStatus.PENDING
        || payment.getPaymentUrlExpiresAt() == null
        || !payment.getPaymentUrlExpiresAt().isBefore(now)) {
      return false;
    }
    payment.setStatus(PaymentStatus.EXPIRED);
    payment.setFailureReason("Link thanh toán đã hết hạn hiệu lực.");
    Payment saved = paymentRepository.save(payment);
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.PAYMENT_EXPIRED,
            AuditTargetType.PAYMENT,
            saved.getId(),
            "Hết hạn lượt thanh toán " + saved.getTransactionCode(),
            Map.of("status", PaymentStatus.PENDING.name()),
            Map.of("status", saved.getStatus().name())));
    return true;
  }

  @Override
  @Transactional
  public void expirePendingSalePayments(Long consignmentSaleId, String reason) {
    for (Payment p : paymentRepository.findByConsignmentSaleId(consignmentSaleId)) {
      if (p.getStatus() != PaymentStatus.PENDING || p.getPurpose() != PaymentPurpose.SALE_PAYMENT) {
        continue;
      }
      p.setStatus(PaymentStatus.EXPIRED);
      p.setFailureReason(reason);
      Payment saved = paymentRepository.save(p);
      auditLogService.recordSuccess(
          new AuditEntry(
              AuditAction.PAYMENT_EXPIRED,
              AuditTargetType.PAYMENT,
              saved.getId(),
              "Hết hạn lượt thanh toán " + saved.getTransactionCode() + ": " + reason,
              Map.of("status", PaymentStatus.PENDING.name()),
              Map.of("status", saved.getStatus().name())));
    }
  }

  @Override
  @Transactional
  public PaymentLink recreateOrderPaymentLink(
      Long serviceOrderId, AuthenticatedAccount currentAccount, String clientIp) {
    return recreateOrderPaymentLink(serviceOrderId, currentAccount, clientIp, null);
  }

  /** Như trên, trình duyệt quay về {@code returnUrl} do FE gửi (phải nằm trong allowlist). */
  @Override
  @Transactional
  public PaymentLink recreateOrderPaymentLink(
      Long serviceOrderId,
      AuthenticatedAccount currentAccount,
      String clientIp,
      String returnUrl) {
    requireAllowedReturnUrl(returnUrl);
    if (currentAccount == null) {
      throw new BusinessException(
          ErrorCode.AUTHENTICATION_REQUIRED, "Cần đăng nhập để tạo link thanh toán.");
    }
    List<Payment> payments =
        paymentRepository.findByServiceOrderIdOrderByCreatedAtDesc(serviceOrderId);
    if (payments.isEmpty()) {
      throw new BusinessException(
          ErrorCode.PAYMENT_NOT_FOUND,
          "Không tìm thấy thông tin thanh toán trực tuyến cho đơn #" + serviceOrderId);
    }
    if (currentAccount.role() != UserAccountRole.ADMIN
        && payments.stream()
            .anyMatch(p -> !currentAccount.id().equals(p.getCounterpartyAccountId()))) {
      throw new BusinessException(
          ErrorCode.PAYMENT_ACCESS_DENIED,
          "Bạn không có quyền tạo link thanh toán cho đơn hàng này.");
    }

    List<Payment> inbound =
        payments.stream().filter(p -> p.getDirection() == PaymentDirection.IN).toList();
    if (inbound.isEmpty()) {
      throw new BusinessException(
          ErrorCode.PAYMENT_INVALID_STATE, "Đơn hàng không có giao dịch thu trực tuyến hợp lệ.");
    }

    Payment latestInbound = inbound.get(0);
    if (latestInbound.getStatus() == PaymentStatus.SUCCEEDED) {
      throw new BusinessException(
          ErrorCode.PAYMENT_INVALID_STATE, "Đơn hàng đã được thanh toán thành công.");
    }
    if (inbound.stream().allMatch(p -> p.getStatus() == PaymentStatus.CANCELLED)) {
      throw new BusinessException(
          ErrorCode.PAYMENT_INVALID_STATE,
          "Đơn hàng đã bị huỷ, không thể tạo lại link thanh toán.");
    }

    // AUD-07: kiểm tra read-only trạng thái đơn dịch vụ (không inject Tier 3 từ Tier 2)
    ensureServiceOrderPayableForRetry(serviceOrderId);

    Instant now = clock.instant();
    for (Payment p : inbound) {
      if (p.getStatus() == PaymentStatus.PENDING
          && p.getPaymentUrlExpiresAt() != null
          && !p.getPaymentUrlExpiresAt().isAfter(now)) {
        p.setStatus(PaymentStatus.EXPIRED);
        p.setFailureReason("Link thanh toán đã hết hạn hiệu lực.");
        paymentRepository.save(p);
      }
    }

    String safeIp = clientIp == null || clientIp.isBlank() ? "127.0.0.1" : clientIp;
    if (latestInbound.getPurpose() == PaymentPurpose.ORDER_TOP_UP) {
      return createOrderInPayment(
          PaymentPurpose.ORDER_TOP_UP,
          serviceOrderId,
          latestInbound.getCounterpartyAccountId(),
          latestInbound.getAmountVnd(),
          safeIp,
          "Thanh toan bo sung don hang FilmLink #" + serviceOrderId,
          returnUrl);
    }
    return createOrderInPayment(
        PaymentPurpose.ORDER_PAYMENT,
        serviceOrderId,
        latestInbound.getCounterpartyAccountId(),
        latestInbound.getAmountVnd(),
        safeIp,
        "Thanh toan don hang FilmLink #" + serviceOrderId,
        returnUrl);
  }

  private PaymentLink createOrderInPayment(
      PaymentPurpose purpose,
      Long serviceOrderId,
      Long payerAccountId,
      long amountVnd,
      String clientIp,
      String orderInfo,
      String returnUrl) {
    if (serviceOrderId == null || payerAccountId == null) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, "Thiếu mã đơn hàng hoặc tài khoản thanh toán.");
    }
    if (amountVnd <= 0) {
      throw new BusinessException(
          ErrorCode.PAYMENT_INVALID_STATE, "Số tiền thanh toán phải lớn hơn 0.");
    }
    if (!paymentGatewayClient.isConfigured()) {
      throw new BusinessException(
          ErrorCode.PAYMENT_GATEWAY_NOT_CONFIGURED,
          "Cổng thanh toán chưa được cấu hình. Vui lòng liên hệ quản trị viên.");
    }

    Instant now = clock.instant();

    // Gọi lần hai khi giao dịch PENDING còn hạn -> trả lại link của giao dịch đó, không tạo trùng.
    Optional<Payment> pending =
        paymentRepository.findReusablePending(
            serviceOrderId, purpose, PaymentStatus.PENDING, amountVnd, now);
    if (pending.isPresent()) {
      Payment existing = pending.get();
      String url = buildGatewayUrl(existing, orderInfo, clientIp, returnUrl);
      return new PaymentLink(
          existing.getId(), existing.getTransactionCode(), url, existing.getPaymentUrlExpiresAt());
    }

    String txnRef = generateTxnRef();
    int ttlMinutes = resolvePaymentLinkTtlMinutes();
    Instant expiresAt = now.plus(Duration.ofMinutes(ttlMinutes));

    Payment payment = new Payment();
    payment.setTransactionCode(txnRef);
    payment.setPurpose(purpose);
    payment.setDirection(PaymentDirection.IN);
    payment.setMethod(PaymentMethod.VNPAY);
    payment.setStatus(PaymentStatus.PENDING);
    payment.setAmountVnd(amountVnd);
    payment.setServiceOrderId(serviceOrderId);
    payment.setCounterpartyAccountId(payerAccountId);
    payment.setPaymentUrlExpiresAt(expiresAt);
    payment.setConfirmationStatus(PaymentConfirmationStatus.NOT_REQUIRED);

    Payment saved = paymentRepository.save(payment);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.PAYMENT_CREATED,
            AuditTargetType.PAYMENT,
            saved.getId(),
            "Tạo lượt thanh toán "
                + purpose
                + " "
                + txnRef
                + " cho đơn hàng #"
                + serviceOrderId
                + " số tiền "
                + amountVnd
                + " VND",
            null,
            null));

    String paymentUrl = buildGatewayUrl(saved, orderInfo, clientIp, returnUrl);
    return new PaymentLink(saved.getId(), txnRef, paymentUrl, expiresAt);
  }

  @Override
  @Transactional
  public VnPayIpnResponse processVnPayIpn(Map<String, String> params) {
    String txnRef = params.get("vnp_TxnRef");
    final String amountStr = params.get("vnp_Amount");
    String vnpResponseCode = params.get("vnp_ResponseCode");
    String vnpTransactionStatus = params.get("vnp_TransactionStatus");
    String vnpTransactionNo = params.get("vnp_TransactionNo");
    final String vnpBankCode = params.get("vnp_BankCode");

    // 1. Ghi nhận raw payload sự kiện callback (append-only)
    PaymentGatewayEvent event = new PaymentGatewayEvent();
    String provider = paymentGatewayClient.provider();
    event.setProvider(provider != null ? provider : "VNPAY");
    event.setEventType(PaymentGatewayEventType.IPN);
    event.setTransactionCode(txnRef != null ? txnRef : "UNKNOWN");
    event.setGatewayTransactionNo(vnpTransactionNo);
    event.setResponseCode(vnpResponseCode);
    if (amountStr != null) {
      try {
        event.setAmountVnd(Long.parseLong(amountStr) / 100);
      } catch (NumberFormatException ex) {
        event.setAmountVnd(null);
      }
    }
    boolean isSignatureValid = paymentGatewayClient.verifySignature(params);
    event.setSignatureValid(isSignatureValid);
    event.setRawPayload(toPayloadString(params));
    event.setReceivedAt(clock.instant());

    // 2. Kiểm tra tính hợp lệ của chữ ký HMAC
    if (!isSignatureValid) {
      saveGatewayEventIfAbsent(event);
      log.warn("[VNPay IPN] Chữ ký không hợp lệ cho giao dịch: {}", txnRef);
      return VnPayIpnResponse.invalidSignature();
    }

    // 3. Tra cứu giao dịch trong DB kèm khoá bi quan để tránh race condition khi IPN gọi đồng thời
    Optional<Payment> optPayment = paymentRepository.findByTransactionCodeForUpdate(txnRef);
    if (optPayment.isEmpty()) {
      saveGatewayEventIfAbsent(event);
      log.warn("[VNPay IPN] Không tìm thấy mã giao dịch: {}", txnRef);
      return VnPayIpnResponse.orderNotFound();
    }

    Payment payment = optPayment.get();
    event.setPaymentId(payment.getId());

    // 4. Chỉ xử lý giao dịch đang PENDING; nếu IPN báo 00/00 đến muộn sau khi giao dịch đã
    // EXPIRED/CANCELLED thì xếp hàng hoàn tiền thủ công (AUD-02) và không phát PaymentSucceededEvent.
    if (payment.getStatus() != PaymentStatus.PENDING) {
      saveGatewayEventIfAbsent(event);
      boolean lateGatewaySuccess =
          "00".equals(vnpResponseCode)
              && (vnpTransactionStatus == null || "00".equals(vnpTransactionStatus));
      if (lateGatewaySuccess
          && payment.getDirection() == PaymentDirection.IN
          && (payment.getStatus() == PaymentStatus.EXPIRED
              || payment.getStatus() == PaymentStatus.CANCELLED)) {
        return handleLateSuccessIpn(payment, amountStr, vnpTransactionNo);
      }
      log.info(
          "[VNPay IPN] Giao dịch không ở trạng thái PENDING (hiện tại: {}): txnRef={}",
          payment.getStatus(),
          txnRef);
      return VnPayIpnResponse.alreadyConfirmed();
    }

    // 5. Kiểm tra số tiền nhận được so với số tiền của giao dịch (VNPay nhân 100)
    long expectedAmountX100 = payment.getAmountVnd() * 100;
    long receivedAmountX100;
    try {
      receivedAmountX100 = Long.parseLong(amountStr != null ? amountStr : "0");
    } catch (NumberFormatException e) {
      saveGatewayEventIfAbsent(event);
      return VnPayIpnResponse.invalidAmount();
    }

    if (expectedAmountX100 != receivedAmountX100) {
      payment.setStatus(PaymentStatus.FAILED);
      payment.setFailureReason(
          "Số tiền không khớp: kỳ vọng "
              + payment.getAmountVnd()
              + " VND, cổng báo "
              + (receivedAmountX100 / 100)
              + " VND");
      payment.setGatewayResponseCode(vnpResponseCode);
      payment.setGatewayTransactionNo(vnpTransactionNo);
      Payment updated = paymentRepository.save(payment);
      saveGatewayEventIfAbsent(event);
      auditLogService.recordSuccess(
          new AuditEntry(
              AuditAction.PAYMENT_FAILED,
              AuditTargetType.PAYMENT,
              updated.getId(),
              "Thanh toán thất bại do sai lệch số tiền từ cổng: kỳ vọng "
                  + updated.getAmountVnd()
                  + " VND, cổng báo "
                  + (receivedAmountX100 / 100)
                  + " VND",
              null,
              null));
      log.warn(
          "[VNPay IPN] Số tiền không khớp cho txnRef={}: kỳ vọng={}, nhận={}",
          txnRef,
          expectedAmountX100,
          receivedAmountX100);
      return VnPayIpnResponse.invalidAmount();
    }

    // 6. Cập nhật trạng thái thanh toán (SPEC-02 P-02: ResponseCode = 00 & TransactionStatus = 00)
    finalizeVnPayPayment(
        payment,
        event,
        vnpResponseCode,
        vnpTransactionStatus,
        vnpTransactionNo,
        vnpBankCode,
        "VNPay IPN");

    return VnPayIpnResponse.success();
  }

  private void finalizeVnPayPayment(
      Payment payment,
      PaymentGatewayEvent event,
      String vnpResponseCode,
      String vnpTransactionStatus,
      String vnpTransactionNo,
      String vnpBankCode,
      String sourceTag) {
    String txnRef = payment.getTransactionCode();
    boolean gatewaySuccess =
        "00".equals(vnpResponseCode)
            && (vnpTransactionStatus == null || "00".equals(vnpTransactionStatus));
    if (gatewaySuccess) {
      payment.setStatus(PaymentStatus.SUCCEEDED);
      payment.setSucceededAt(clock.instant());
      payment.setGatewayTransactionNo(vnpTransactionNo);
      payment.setGatewayResponseCode(vnpResponseCode);
      payment.setGatewayBankCode(vnpBankCode);
      Payment updated = paymentRepository.save(payment);
      saveGatewayEventIfAbsent(event);

      auditLogService.recordSuccess(
          new AuditEntry(
              AuditAction.PAYMENT_SUCCEEDED,
              AuditTargetType.PAYMENT,
              updated.getId(),
              "Thanh toán thành công số tiền "
                  + updated.getAmountVnd()
                  + " VND qua "
                  + updated.getMethod()
                  + " (Mã GD cổng: "
                  + vnpTransactionNo
                  + ", nguồn: "
                  + sourceTag
                  + ")",
              null,
              null));

      // Phát sự kiện đồng bộ trong cùng transaction để cập nhật trạng thái đơn hàng (Q9)
      eventPublisher.publishEvent(
          new PaymentSucceededEvent(
              updated.getId(),
              updated.getPurpose(),
              updated.getServiceOrderId(),
              updated.getConsignmentSaleId(),
              updated.getAmountVnd(),
              updated.getSucceededAt()));

      log.info(
          "[{}] Xác nhận thanh toán thành công: txnRef={}, amount={}",
          sourceTag,
          txnRef,
          updated.getAmountVnd());
    } else {
      String failCode =
          "00".equals(vnpResponseCode) ? "status=" + vnpTransactionStatus : vnpResponseCode;
      payment.setStatus(PaymentStatus.FAILED);
      payment.setFailureReason("VNPay báo mã lỗi (" + sourceTag + "): " + failCode);
      payment.setGatewayResponseCode(vnpResponseCode);
      payment.setGatewayTransactionNo(vnpTransactionNo);
      Payment updated = paymentRepository.save(payment);
      saveGatewayEventIfAbsent(event);

      auditLogService.recordSuccess(
          new AuditEntry(
              AuditAction.PAYMENT_FAILED,
              AuditTargetType.PAYMENT,
              updated.getId(),
              "Thanh toán thất bại (" + sourceTag + "), mã lỗi cổng: " + failCode,
              null,
              null));

      log.warn(
          "[{}] Thanh toán thất bại từ cổng: txnRef={}, responseCode={}",
          sourceTag,
          txnRef,
          failCode);
    }
  }

  @Override
  public int reconcilePendingVnPayPayments() {
    if (!vnPayClient.isQueryConfigured()) {
      log.debug("[PaymentReconciliation] Bỏ qua vì VNPay QueryDR chưa được cấu hình.");
      return 0;
    }
    Instant now = clock.instant();
    Integer paramMinutes =
        systemParameterService.getInteger(SystemParameterKey.PAYMENT_RECONCILE_MINUTES);
    int minAgeMinutes = paramMinutes != null ? paramMinutes : DEFAULT_RECONCILE_MINUTES;
    Instant olderThan = now.minus(Duration.ofMinutes(minAgeMinutes));
    Instant notOlderThan = now.minus(Duration.ofHours(RECONCILE_WINDOW_HOURS));

    List<Long> candidateIds =
        paymentRepository.findIdsPendingForReconciliation(
            PaymentMethod.VNPAY,
            PaymentStatus.PENDING,
            PaymentDirection.IN,
            olderThan,
            notOlderThan);
    if (candidateIds.isEmpty()) {
      return 0;
    }

    TransactionTemplate requiresNew = new TransactionTemplate(transactionManager);
    requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

    int reconciled = 0;
    for (Long paymentId : candidateIds) {
      try {
        Boolean finalized = requiresNew.execute(status -> reconcileSinglePayment(paymentId));
        if (Boolean.TRUE.equals(finalized)) {
          reconciled++;
        }
      } catch (RuntimeException ex) {
        log.warn(
            "[PaymentReconciliation] Lỗi đối soát payment #{}: {}", paymentId, ex.getMessage());
      }
    }
    return reconciled;
  }

  private boolean reconcileSinglePayment(Long paymentId) {
    Payment payment = paymentRepository.findByIdForUpdate(paymentId).orElse(null);
    if (payment == null
        || payment.getStatus() != PaymentStatus.PENDING
        || payment.getMethod() != PaymentMethod.VNPAY) {
      return false;
    }

    long priorAttempts =
        paymentGatewayEventRepository.countByPaymentIdAndEventType(
            paymentId, PaymentGatewayEventType.QUERY);
    if (priorAttempts >= MAX_QUERY_DR_ATTEMPTS) {
      return false;
    }

    VnPayQueryDrResponse response =
        vnPayClient.queryTransaction(
            payment.getTransactionCode(),
            payment.getCreatedAt(),
            "Doi soat giao dich " + payment.getTransactionCode(),
            "127.0.0.1");
    if (response == null) {
      return false;
    }

    PaymentGatewayEvent event = new PaymentGatewayEvent();
    event.setPaymentId(payment.getId());
    event.setProvider("vnpay");
    event.setEventType(PaymentGatewayEventType.QUERY);
    event.setTransactionCode(payment.getTransactionCode());
    event.setGatewayTransactionNo(response.transactionNo());
    event.setResponseCode(response.responseCode());
    event.setAmountVnd(response.amountVnd());
    event.setSignatureValid(response.signatureValid());
    event.setRawPayload(response.maskedRawPayload());
    event.setReceivedAt(clock.instant());

    if (!response.signatureValid()) {
      saveGatewayEventIfAbsent(event);
      log.warn(
          "[VNPay QueryDR] Chữ ký phản hồi không hợp lệ cho txnRef={}",
          payment.getTransactionCode());
      return false;
    }

    if ("00".equals(response.responseCode())) {
      if ("01".equals(response.transactionStatus())) {
        saveGatewayEventIfAbsent(event);
        return false;
      }
      if ("00".equals(response.transactionStatus())
          && response.amountVnd() != null
          && !response.amountVnd().equals(payment.getAmountVnd())) {
        payment.setStatus(PaymentStatus.FAILED);
        payment.setFailureReason(
            "VNPay QueryDR: số tiền không khớp (kỳ vọng "
                + payment.getAmountVnd()
                + ", cổng báo "
                + response.amountVnd()
                + ")");
        payment.setGatewayResponseCode(response.responseCode());
        payment.setGatewayTransactionNo(response.transactionNo());
        paymentRepository.save(payment);
        saveGatewayEventIfAbsent(event);
        return true;
      }
      finalizeVnPayPayment(
          payment,
          event,
          response.responseCode(),
          response.transactionStatus(),
          response.transactionNo(),
          response.bankCode(),
          "VNPay QueryDR");
      return true;
    }

    if ("91".equals(response.responseCode())
        && payment.getPaymentUrlExpiresAt() != null
        && clock.instant().isAfter(payment.getPaymentUrlExpiresAt())) {
      finalizeVnPayPayment(
          payment,
          event,
          response.responseCode(),
          null,
          response.transactionNo(),
          response.bankCode(),
          "VNPay QueryDR");
      return true;
    }

    saveGatewayEventIfAbsent(event);
    return false;
  }

  @Override
  @Transactional(readOnly = true)
  public PaymentReturnResponse processVnPayReturn(Map<String, String> params) {
    String txnRef = params.get("vnp_TxnRef");
    String vnpResponseCode = params.get("vnp_ResponseCode");
    String vnpTransactionStatus = params.get("vnp_TransactionStatus");
    String amountStr = params.get("vnp_Amount");

    boolean signatureValid = paymentGatewayClient.verifySignature(params);
    final boolean success =
        signatureValid
            && "00".equals(vnpResponseCode)
            && (vnpTransactionStatus == null || "00".equals(vnpTransactionStatus));

    Long amountVnd = null;
    if (amountStr != null) {
      try {
        amountVnd = Long.parseLong(amountStr) / 100;
      } catch (NumberFormatException ex) {
        amountVnd = null;
      }
    }

    Long serviceOrderId = null;
    Long consignmentSaleId = null;
    PaymentStatus paymentStatus = null;
    if (txnRef != null) {
      Optional<Payment> optPayment = paymentRepository.findByTransactionCode(txnRef);
      if (optPayment.isPresent()) {
        Payment found = optPayment.get();
        serviceOrderId = found.getServiceOrderId();
        consignmentSaleId = found.getConsignmentSaleId();
        paymentStatus = found.getStatus();
      }
    }

    String message;
    if (!signatureValid) {
      message = "Chữ ký bảo mật không hợp lệ";
    } else if (success) {
      message = "Thanh toán thành công";
    } else {
      message = "Giao dịch không thành công hoặc đã bị hủy (mã " + vnpResponseCode + ")";
    }

    return PaymentReturnResponse.builder()
        .transactionCode(txnRef)
        .success(success)
        .responseCode(vnpResponseCode)
        .message(message)
        .amountVnd(amountVnd)
        .serviceOrderId(serviceOrderId)
        .consignmentSaleId(consignmentSaleId)
        .paymentStatus(paymentStatus)
        .build();
  }

  @Override
  @Transactional(readOnly = true)
  public PaymentResponse getPaymentById(Long id, AuthenticatedAccount currentAccount) {
    if (currentAccount == null) {
      throw new BusinessException(
          ErrorCode.AUTHENTICATION_REQUIRED, "Cần đăng nhập để tra cứu thanh toán.");
    }

    Payment payment =
        paymentRepository
            .findById(id)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.PAYMENT_NOT_FOUND, "Không tìm thấy giao dịch với ID: " + id));

    checkPaymentAccess(payment, currentAccount);
    return paymentMapper.toResponse(payment, buildActivePendingUrl(payment, "127.0.0.1"));
  }

  @Override
  @Transactional(readOnly = true)
  public PaymentResponse getPaymentByTransactionCode(
      String transactionCode, AuthenticatedAccount currentAccount) {
    if (currentAccount == null) {
      throw new BusinessException(
          ErrorCode.AUTHENTICATION_REQUIRED, "Cần đăng nhập để tra cứu thanh toán.");
    }

    Payment payment =
        paymentRepository
            .findByTransactionCode(transactionCode)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.PAYMENT_NOT_FOUND,
                        "Không tìm thấy giao dịch với mã: " + transactionCode));

    checkPaymentAccess(payment, currentAccount);
    return paymentMapper.toResponse(payment, buildActivePendingUrl(payment, "127.0.0.1"));
  }

  @Override
  @Transactional(readOnly = true)
  public List<PaymentResponse> getPaymentsByOrderId(
      Long serviceOrderId, AuthenticatedAccount currentAccount) {
    if (currentAccount == null) {
      throw new BusinessException(
          ErrorCode.AUTHENTICATION_REQUIRED, "Cần đăng nhập để tra cứu thanh toán.");
    }

    List<Payment> payments =
        paymentRepository.findByServiceOrderIdOrderByCreatedAtDesc(serviceOrderId);

    // Không đọc order (payment tầng 2): Admin, hoặc người gọi là counterparty của mọi payment của
    // đơn. Đơn chưa có payment trả danh sách rỗng, không lộ đơn có tồn tại hay không.
    if (currentAccount.role() != UserAccountRole.ADMIN
        && payments.stream()
            .anyMatch(p -> !currentAccount.id().equals(p.getCounterpartyAccountId()))) {
      throw new BusinessException(
          ErrorCode.PAYMENT_ACCESS_DENIED,
          "Bạn không có quyền xem thông tin thanh toán của đơn hàng này.");
    }
    return payments.stream()
        .map(p -> paymentMapper.toResponse(p, buildActivePendingUrl(p, "127.0.0.1")))
        .toList();
  }

  @Override
  public VnPayPaymentUrlResponse createVnPaySandboxUrl(
      CreateVnPayPaymentUrlRequest request, String clientIp) {
    if (!vnPayClient.isConfigured()) {
      throw new BusinessException(
          ErrorCode.PAYMENT_GATEWAY_NOT_CONFIGURED, "Cổng thanh toán VNPay chưa được cấu hình.");
    }
    String txnRef = generateTxnRef();
    String locale = request.locale() == null ? DEFAULT_LOCALE : request.locale();
    Instant now = clock.instant();
    Instant expiresAt = now.plus(Duration.ofMinutes(resolvePaymentLinkTtlMinutes()));
    String paymentUrl =
        vnPayClient.buildPaymentUrl(
            txnRef,
            request.amountVnd(),
            "Thanh toan thu nghiem FilmLink " + txnRef,
            request.bankCode(),
            locale,
            clientIp,
            null,
            now,
            expiresAt);
    return new VnPayPaymentUrlResponse(paymentUrl);
  }

  /**
   * BR-18/BR-38/BR-39: hoàn tiền đơn (ORDER_REFUND, OUT) liên kết khoản IN SUCCEEDED gần nhất. Gốc
   * VNPAY thì gọi cổng hoàn tiền; cổng từ chối hoặc lỗi thì {@code AWAITING_MANUAL} cho Admin.
   */
  @Override
  @Transactional
  public void createOrderRefund(Long serviceOrderId, long amountVnd, String reason) {
    if (amountVnd <= 0) {
      throw new BusinessException(ErrorCode.PAYMENT_INVALID_STATE, "Số tiền hoàn phải lớn hơn 0.");
    }

    long netPaid = netPaidForOrder(serviceOrderId);
    if (amountVnd > netPaid) {
      throw new BusinessException(
          ErrorCode.PAYMENT_INVALID_STATE,
          "Số tiền hoàn ("
              + amountVnd
              + " VND) không thể lớn hơn số tiền thực nhận của đơn ("
              + netPaid
              + " VND).");
    }

    // Khoản thanh toán IN gần nhất đã SUCCEEDED của đơn, dùng làm refunded_payment_id
    List<Payment> succeededInPayments =
        paymentRepository.findByServiceOrderIdOrderByCreatedAtDesc(serviceOrderId).stream()
            .filter(
                p ->
                    p.getStatus() == PaymentStatus.SUCCEEDED
                        && p.getDirection() == PaymentDirection.IN)
            .toList();

    if (succeededInPayments.isEmpty()) {
      log.warn(
          "[PaymentService] Đơn #{} chưa có khoản thanh toán IN nào thành công để hoàn tiền",
          serviceOrderId);
      throw new BusinessException(
          ErrorCode.PAYMENT_INVALID_STATE,
          "Đơn hàng chưa có giao dịch thanh toán thành công để hoàn.");
    }

    Payment originPayment = succeededInPayments.get(0);
    String refundTxnRef = "RF" + generateTxnRef();
    Instant now = clock.instant();

    Payment refund = new Payment();
    refund.setTransactionCode(refundTxnRef);
    refund.setPurpose(PaymentPurpose.ORDER_REFUND);
    refund.setDirection(PaymentDirection.OUT);
    refund.setMethod(originPayment.getMethod());
    refund.setAmountVnd(amountVnd);
    refund.setServiceOrderId(serviceOrderId);
    refund.setCounterpartyAccountId(originPayment.getCounterpartyAccountId());
    refund.setRefundedPaymentId(originPayment.getId());

    // Gốc VNPAY thì thử hoàn qua cổng; lỗi thì chuyển AWAITING_MANUAL
    if (originPayment.getMethod() == PaymentMethod.VNPAY) {
      try {
        boolean gatewayRefundSuccess =
            paymentGatewayClient.refund(
                originPayment.getTransactionCode(),
                originPayment.getGatewayTransactionNo(),
                amountVnd,
                reason);
        if (gatewayRefundSuccess) {
          refund.setStatus(PaymentStatus.SUCCEEDED);
          refund.setSucceededAt(now);
        } else {
          refund.setStatus(PaymentStatus.AWAITING_MANUAL);
          refund.setFailureReason("Cổng thanh toán phản hồi từ chối hoàn tiền tự động.");
        }
      } catch (RuntimeException e) {
        log.error(
            "[PaymentService] Lỗi khi gọi cổng hoàn tiền cho đơn #{}: {}",
            serviceOrderId,
            e.getMessage());
        refund.setStatus(PaymentStatus.AWAITING_MANUAL);
        refund.setFailureReason("Lỗi kết nối cổng thanh toán.");
      }
    } else {
      // COD / PAY_AT_LAB / BANK_TRANSFER: Admin hoặc Lab hoàn trả thủ công
      refund.setStatus(PaymentStatus.AWAITING_MANUAL);
      refund.setFailureReason("Khoản thu ngoài nền tảng, hoàn tiền thủ công.");
    }
    if (originPayment.getMethod() == PaymentMethod.PAY_AT_LAB
        || originPayment.getMethod() == PaymentMethod.BANK_TRANSFER) {
      refund.setRecordedByAccountId(resolveManualRefundRecorder(originPayment));
    }

    Payment saved = paymentRepository.save(refund);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.PAYMENT_REFUNDED,
            AuditTargetType.PAYMENT,
            saved.getId(),
            "Hoàn tiền đơn #" + serviceOrderId + " số tiền " + amountVnd + " VND. Lý do: " + reason,
            null,
            null));

    log.info(
        "[PaymentService] Tạo giao dịch hoàn tiền: txnRef={}, status={}, amount={}",
        saved.getTransactionCode(),
        saved.getStatus(),
        saved.getAmountVnd());
  }

  /**
   * P-13, BR-50: hoàn tiền giao dịch mua ký gửi ({@code SALE_REFUND}, {@code OUT}) gắn với khoản
   * {@code SALE_PAYMENT} {@code SUCCEEDED}. Lỗi cổng hoàn tiền sẽ chuyển {@code AWAITING_MANUAL}
   * vào hàng đợi hoàn tiền thủ công của Admin ({@code AdminPaymentController}).
   */
  @Override
  @Transactional
  public void createSaleRefund(Long consignmentSaleId, long amountVnd, String reason) {
    if (consignmentSaleId == null) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Thiếu mã giao dịch mua ký gửi.");
    }
    if (amountVnd <= 0) {
      throw new BusinessException(ErrorCode.PAYMENT_INVALID_STATE, "Số tiền hoàn phải lớn hơn 0.");
    }

    List<Payment> salePayments = paymentRepository.findByConsignmentSaleId(consignmentSaleId);
    long netPaid = 0;
    Payment originPayment = null;
    for (Payment p : salePayments) {
      if (p.getStatus() != PaymentStatus.SUCCEEDED) {
        continue;
      }
      if (p.getDirection() == PaymentDirection.IN) {
        netPaid += p.getAmountVnd();
        if (originPayment == null || p.getId() > originPayment.getId()) {
          originPayment = p;
        }
      } else {
        netPaid -= p.getAmountVnd();
      }
    }

    if (originPayment == null || amountVnd > netPaid) {
      throw new BusinessException(
          ErrorCode.PAYMENT_INVALID_STATE,
          "Giao dịch ký gửi chưa có khoản thanh toán đủ điều kiện hoàn ("
              + netPaid
              + " VND khả dụng).");
    }

    Instant now = clock.instant();
    Payment refund = new Payment();
    refund.setTransactionCode("RF" + generateTxnRef());
    refund.setPurpose(PaymentPurpose.SALE_REFUND);
    refund.setDirection(PaymentDirection.OUT);
    refund.setMethod(originPayment.getMethod());
    refund.setAmountVnd(amountVnd);
    refund.setConsignmentSaleId(consignmentSaleId);
    refund.setCounterpartyAccountId(originPayment.getCounterpartyAccountId());
    refund.setRefundedPaymentId(originPayment.getId());
    refund.setConfirmationStatus(PaymentConfirmationStatus.NOT_REQUIRED);

    if (originPayment.getMethod() == PaymentMethod.VNPAY) {
      try {
        boolean gatewayRefundSuccess =
            paymentGatewayClient.refund(
                originPayment.getTransactionCode(),
                originPayment.getGatewayTransactionNo(),
                amountVnd,
                reason);
        if (gatewayRefundSuccess) {
          refund.setStatus(PaymentStatus.SUCCEEDED);
          refund.setSucceededAt(now);
        } else {
          refund.setStatus(PaymentStatus.AWAITING_MANUAL);
          refund.setFailureReason("Cổng thanh toán phản hồi từ chối hoàn tiền tự động.");
        }
      } catch (RuntimeException e) {
        log.error(
            "[PaymentService] Lỗi khi gọi cổng hoàn tiền cho giao dịch ký gửi #{}: {}",
            consignmentSaleId,
            e.getMessage());
        refund.setStatus(PaymentStatus.AWAITING_MANUAL);
        refund.setFailureReason("Lỗi kết nối cổng thanh toán.");
      }
    } else {
      refund.setStatus(PaymentStatus.AWAITING_MANUAL);
      refund.setFailureReason("Khoản thu ngoài nền tảng, hoàn tiền thủ công.");
    }
    if (originPayment.getMethod() == PaymentMethod.PAY_AT_LAB
        || originPayment.getMethod() == PaymentMethod.BANK_TRANSFER) {
      refund.setRecordedByAccountId(resolveManualRefundRecorder(originPayment));
    }

    Payment saved = paymentRepository.save(refund);
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.PAYMENT_REFUNDED,
            AuditTargetType.PAYMENT,
            saved.getId(),
            "Hoàn tiền giao dịch ký gửi #"
                + consignmentSaleId
                + " số tiền "
                + amountVnd
                + " VND. Lý do: "
                + reason,
            null,
            Map.of("status", saved.getStatus().name(), "amountVnd", amountVnd)));
  }

  /**
   * P-14, BR-14, BR-55: ghi nhận Lab đã thu tiền tại quầy cho giao dịch ký gửi {@code PAY_AT_LAB}
   * ({@code SALE_PAYMENT}, {@code IN}, {@code SUCCEEDED}). Idempotent theo giao dịch.
   */
  @Override
  @Transactional
  public void recordSalePayAtLabCollection(
      Long consignmentSaleId, long amountVnd, Long buyerAccountId, Long labOwnerAccountId) {
    if (consignmentSaleId == null || buyerAccountId == null || labOwnerAccountId == null) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, "Thiếu thông tin giao dịch ký gửi để ghi nhận thu tại Lab.");
    }
    if (amountVnd <= 0) {
      throw new BusinessException(
          ErrorCode.PAYMENT_INVALID_STATE, "Số tiền thu tại Lab phải lớn hơn 0.");
    }

    boolean alreadyRecorded =
        paymentRepository.findByConsignmentSaleId(consignmentSaleId).stream()
            .anyMatch(
                p ->
                    p.getPurpose() == PaymentPurpose.SALE_PAYMENT
                        && p.getMethod() == PaymentMethod.PAY_AT_LAB
                        && p.getStatus() == PaymentStatus.SUCCEEDED);
    if (alreadyRecorded) {
      return;
    }

    Instant now = clock.instant();
    Payment payment = new Payment();
    payment.setTransactionCode("PL" + generateTxnRef());
    payment.setPurpose(PaymentPurpose.SALE_PAYMENT);
    payment.setDirection(PaymentDirection.IN);
    payment.setMethod(PaymentMethod.PAY_AT_LAB);
    payment.setStatus(PaymentStatus.SUCCEEDED);
    payment.setAmountVnd(amountVnd);
    payment.setConsignmentSaleId(consignmentSaleId);
    payment.setCounterpartyAccountId(buyerAccountId);
    payment.setRecordedByAccountId(labOwnerAccountId);
    payment.setConfirmationStatus(PaymentConfirmationStatus.NOT_REQUIRED);
    payment.setSucceededAt(now);

    Payment saved = paymentRepository.save(payment);
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.PAYMENT_SUCCEEDED,
            AuditTargetType.PAYMENT,
            saved.getId(),
            "Lab ghi nhận thu tại quầy "
                + amountVnd
                + " VND cho giao dịch ký gửi #"
                + consignmentSaleId,
            null,
            Map.of("method", PaymentMethod.PAY_AT_LAB.name(), "amountVnd", amountVnd)));
  }

  private void saveGatewayEventIfAbsent(PaymentGatewayEvent event) {
    boolean exists =
        paymentGatewayEventRepository.existsDuplicateEvent(
            event.getProvider(),
            event.getEventType(),
            event.getTransactionCode(),
            event.getGatewayTransactionNo(),
            event.getResponseCode());
    if (!exists) {
      paymentGatewayEventRepository.save(event);
    }
  }

  private String buildGatewayUrl(
      Payment payment, String orderInfo, String clientIp, String returnUrl) {
    Instant createdAt =
        payment.getCreatedAt() != null ? payment.getCreatedAt() : clock.instant();
    return paymentGatewayClient.buildPaymentUrl(
        payment.getTransactionCode(),
        payment.getAmountVnd(),
        orderInfo,
        null,
        DEFAULT_LOCALE,
        clientIp,
        returnUrl != null && !returnUrl.isBlank() ? returnUrl : null,
        createdAt,
        payment.getPaymentUrlExpiresAt());
  }

  private int resolvePaymentLinkTtlMinutes() {
    Integer configuredTtl =
        systemParameterService.getInteger(SystemParameterKey.PAYMENT_LINK_TTL_MINUTES);
    return configuredTtl != null && configuredTtl > 0 ? configuredTtl : DEFAULT_PAYMENT_TTL_MINUTES;
  }

  /**
   * AUD-02: IPN VNPay báo thành công (00/00) đến muộn sau khi giao dịch gốc đã EXPIRED/CANCELLED.
   * Tạo idempotent đúng 1 bản ghi hoàn tiền {@code AWAITING_MANUAL}, ghi audit log và thông báo
   * Admin + khách hàng; tuyệt đối không phát {@link PaymentSucceededEvent}.
   */
  private VnPayIpnResponse handleLateSuccessIpn(
      Payment originPayment, String amountStr, String vnpTransactionNo) {
    long expectedAmountX100 = originPayment.getAmountVnd() * 100;
    long receivedAmountX100;
    try {
      receivedAmountX100 = Long.parseLong(amountStr != null ? amountStr : "0");
    } catch (NumberFormatException ex) {
      log.warn(
          "[VNPay IPN muộn] Không đọc được số tiền cho txnRef={}",
          originPayment.getTransactionCode());
      return VnPayIpnResponse.invalidAmount();
    }
    if (expectedAmountX100 != receivedAmountX100) {
      log.warn(
          "[VNPay IPN muộn] Sai lệch số tiền cho txnRef={}: kỳ vọng={}, nhận={}",
          originPayment.getTransactionCode(),
          expectedAmountX100,
          receivedAmountX100);
      return VnPayIpnResponse.invalidAmount();
    }

    PaymentPurpose refundPurpose;
    if (originPayment.getServiceOrderId() != null) {
      refundPurpose = PaymentPurpose.ORDER_REFUND;
    } else if (originPayment.getConsignmentSaleId() != null) {
      refundPurpose = PaymentPurpose.SALE_REFUND;
    } else {
      log.warn(
          "[VNPay IPN muộn] Giao dịch txnRef={} (purpose={}) không thuộc đơn hàng hay ký gửi,"
              + " bỏ qua xếp hàng hoàn tiền tự động.",
          originPayment.getTransactionCode(),
          originPayment.getPurpose());
      return VnPayIpnResponse.alreadyConfirmed();
    }

    if (paymentRepository.existsByRefundedPaymentIdAndPurpose(
        originPayment.getId(), refundPurpose)) {
      log.info(
          "[VNPay IPN muộn] Đã tồn tại yêu cầu hoàn tiền cho paymentId={}, bỏ qua trùng lặp.",
          originPayment.getId());
      return VnPayIpnResponse.alreadyConfirmed();
    }

    Payment refund = new Payment();
    refund.setTransactionCode("RF" + generateTxnRef());
    refund.setPurpose(refundPurpose);
    refund.setDirection(PaymentDirection.OUT);
    refund.setMethod(PaymentMethod.VNPAY);
    refund.setStatus(PaymentStatus.AWAITING_MANUAL);
    refund.setAmountVnd(originPayment.getAmountVnd());
    refund.setServiceOrderId(originPayment.getServiceOrderId());
    refund.setConsignmentSaleId(originPayment.getConsignmentSaleId());
    refund.setCounterpartyAccountId(originPayment.getCounterpartyAccountId());
    refund.setRefundedPaymentId(originPayment.getId());
    refund.setConfirmationStatus(PaymentConfirmationStatus.NOT_REQUIRED);
    refund.setFailureReason(
        "IPN VNPay báo thành công (00/00) đến muộn sau khi giao dịch gốc đã "
            + originPayment.getStatus()
            + " (Mã GD cổng: "
            + (vnpTransactionNo != null ? vnpTransactionNo : "N/A")
            + "). Chờ Admin hoàn tiền thủ công.");

    Payment savedRefund = paymentRepository.save(refund);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.PAYMENT_LATE_IPN_REFUND_QUEUED,
            AuditTargetType.PAYMENT,
            savedRefund.getId(),
            "Xếp hàng hoàn tiền thủ công do IPN VNPay 00/00 đến muộn cho giao dịch "
                + originPayment.getTransactionCode()
                + " (trạng thái gốc: "
                + originPayment.getStatus()
                + ")",
            Map.of(
                "originPaymentId", originPayment.getId(),
                "originStatus", originPayment.getStatus().name()),
            Map.of(
                "refundPaymentId", savedRefund.getId(),
                "status", PaymentStatus.AWAITING_MANUAL.name(),
                "amountVnd", savedRefund.getAmountVnd())));

    String targetLabel =
        originPayment.getServiceOrderId() != null
            ? "đơn dịch vụ #" + originPayment.getServiceOrderId()
            : "giao dịch ký gửi #" + originPayment.getConsignmentSaleId();

    for (Long adminId : findActiveAdminAccountIds()) {
      eventPublisher.publishEvent(
          new NotificationEvent(
              adminId,
              NotificationType.PAYMENT,
              "Cần hoàn tiền thủ công cho IPN VNPay đến muộn",
              "Giao dịch "
                  + originPayment.getTransactionCode()
                  + " ("
                  + targetLabel
                  + ", "
                  + originPayment.getAmountVnd()
                  + " VND) nhận IPN 00/00 sau khi đã "
                  + originPayment.getStatus()
                  + ". Đã tạo lệnh hoàn tiền thủ công "
                  + savedRefund.getTransactionCode()
                  + ".",
              null));
    }

    eventPublisher.publishEvent(
        new NotificationEvent(
            originPayment.getCounterpartyAccountId(),
            NotificationType.PAYMENT,
            "Khoản thanh toán đến muộn đang chờ hoàn tiền",
            "Khoản thanh toán "
                + originPayment.getAmountVnd()
                + " VND cho "
                + targetLabel
                + " được cổng thanh toán xác nhận sau khi liên kết đã hết hạn. Quản trị viên đã được"
                + " thông báo để hoàn tiền thủ công cho bạn.",
            null));

    log.warn(
        "[VNPay IPN muộn] Đã tạo lệnh hoàn tiền thủ công {} cho giao dịch gốc {} (status={}).",
        savedRefund.getTransactionCode(),
        originPayment.getTransactionCode(),
        originPayment.getStatus());
    return VnPayIpnResponse.alreadyConfirmed();
  }

  /** AUD-07: kiểm tra read-only trạng thái đơn dịch vụ trước khi tạo lại link thanh toán. */
  private void ensureServiceOrderPayableForRetry(Long serviceOrderId) {
    if (jdbcTemplate == null || serviceOrderId == null) {
      return;
    }
    List<String> statuses =
        jdbcTemplate.queryForList(
            "SELECT status FROM service_orders WHERE id = :orderId",
            Map.of("orderId", serviceOrderId),
            String.class);
    if (statuses.isEmpty()) {
      return;
    }
    String orderStatus = statuses.get(0);
    if (!"AWAITING_PAYMENT".equals(orderStatus) && !"AWAITING_TOP_UP".equals(orderStatus)) {
      throw new BusinessException(
          ErrorCode.PAYMENT_INVALID_STATE,
          "Đơn hàng hiện ở trạng thái "
              + orderStatus
              + ", không thể tạo lại link thanh toán.");
    }
  }

  private List<Long> findActiveAdminAccountIds() {
    if (jdbcTemplate == null) {
      return List.of();
    }
    return jdbcTemplate.queryForList(
        "SELECT id FROM user_accounts WHERE role = 'ADMIN' AND status = 'ACTIVE'",
        Map.of(),
        Long.class);
  }

  private boolean executeInRequiresNew(BooleanSupplier action) {
    if (requiresNewTx == null) {
      return action.getAsBoolean();
    }
    Boolean result = requiresNewTx.execute(status -> action.getAsBoolean());
    return Boolean.TRUE.equals(result);
  }

  /** Return URL do FE gửi chỉ được dùng khi nằm trong allowlist cấu hình (P-06). */
  private void requireAllowedReturnUrl(String returnUrl) {
    if (returnUrl == null || returnUrl.isBlank()) {
      return;
    }
    if (!paymentGatewayClient.isAllowedReturnUrl(returnUrl)) {
      String message = "returnUrl không nằm trong danh sách được phép.";
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          message,
          Map.of("errors", List.of(Map.of("field", "returnUrl", "message", message))));
    }
  }

  private String buildActivePendingUrl(Payment payment, String clientIp) {
    if (payment == null
        || payment.getMethod() != PaymentMethod.VNPAY
        || payment.getDirection() != PaymentDirection.IN
        || payment.getStatus() != PaymentStatus.PENDING
        || payment.getPaymentUrlExpiresAt() == null
        || !payment.getPaymentUrlExpiresAt().isAfter(clock.instant())
        || !paymentGatewayClient.isConfigured()) {
      return null;
    }
    String safeIp = clientIp == null || clientIp.isBlank() ? "127.0.0.1" : clientIp;
    String orderInfo =
        payment.getServiceOrderId() != null
            ? "Thanh toan don hang FilmLink #" + payment.getServiceOrderId()
            : "Thanh toan mua thiet bi ky gui FilmLink #" + payment.getConsignmentSaleId();
    Instant createdAt =
        payment.getCreatedAt() != null ? payment.getCreatedAt() : clock.instant();
    return paymentGatewayClient.buildPaymentUrl(
        payment.getTransactionCode(),
        payment.getAmountVnd(),
        orderInfo,
        null,
        DEFAULT_LOCALE,
        safeIp,
        null,
        createdAt,
        payment.getPaymentUrlExpiresAt());
  }

  private void checkPaymentAccess(Payment payment, AuthenticatedAccount currentAccount) {
    if (currentAccount.role() == UserAccountRole.ADMIN) {
      return;
    }
    if (payment.getCounterpartyAccountId().equals(currentAccount.id())) {
      return;
    }
    throw new BusinessException(
        ErrorCode.ACCESS_DENIED, "Bạn không có quyền xem thông tin giao dịch này.");
  }

  /**
   * BR-32, UH-24: ràng buộc {@code ck_payments_recorder} yêu cầu giao dịch {@code PAY_AT_LAB} và
   * {@code BANK_TRANSFER} phải có {@code recorded_by_account_id}. Ưu tiên tài khoản đang thao tác,
   * sau đó tới người ghi nhận khoản gốc, và cuối cùng đối tác giao dịch để tránh vi phạm DB.
   */
  private Long resolveManualRefundRecorder(Payment originPayment) {
    Long recorderId =
        CurrentAccount.find()
            .map(AuthenticatedAccount::id)
            .orElse(originPayment.getRecordedByAccountId());
    if (recorderId == null) {
      recorderId = originPayment.getCounterpartyAccountId();
    }
    if (recorderId == null) {
      throw new BusinessException(
          ErrorCode.PAYMENT_INVALID_STATE,
          "Không xác định được tài khoản ghi nhận giao dịch hoàn tiền thủ công.");
    }
    return recorderId;
  }

  private static String generateTxnRef() {
    StringBuilder builder = new StringBuilder(TXN_REF_LENGTH);
    for (int i = 0; i < TXN_REF_LENGTH; i++) {
      builder.append(TXN_REF_ALPHABET.charAt(SECURE_RANDOM.nextInt(TXN_REF_ALPHABET.length())));
    }
    return builder.toString();
  }

  private static String toPayloadString(Map<String, String> map) {
    StringBuilder sb = new StringBuilder("{");
    boolean first = true;
    for (Map.Entry<String, String> entry : map.entrySet()) {
      if (!first) sb.append(", ");
      String rawValue =
          "vnp_securehash".equalsIgnoreCase(entry.getKey()) ? "<REDACTED>" : entry.getValue();
      sb.append("\"")
          .append(jsonEscape(entry.getKey()))
          .append("\": \"")
          .append(jsonEscape(rawValue))
          .append("\"");
      first = false;
    }
    sb.append("}");
    return sb.toString();
  }

  /** Cột {@code raw_payload} là jsonb: escape để payload lạ không làm hỏng câu INSERT. */
  private static String jsonEscape(String value) {
    if (value == null) {
      return "";
    }
    StringBuilder sb = new StringBuilder(value.length());
    for (char c : value.toCharArray()) {
      switch (c) {
        case '"' -> sb.append("\\\"");
        case '\\' -> sb.append("\\\\");
        default -> {
          if (c < 0x20) {
            sb.append(String.format("\\u%04x", (int) c));
          } else {
            sb.append(c);
          }
        }
      }
    }
    return sb.toString();
  }
}
