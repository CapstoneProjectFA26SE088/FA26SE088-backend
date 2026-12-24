package com.fa26se088.filmlink.service.payment.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.client.payment.PaymentGatewayClient;
import com.fa26se088.filmlink.client.payment.VnPayClient;
import com.fa26se088.filmlink.client.payment.VnPayProperties;
import com.fa26se088.filmlink.dto.payment.request.CreateVnPayPaymentUrlRequest;
import com.fa26se088.filmlink.dto.payment.response.PaymentLink;
import com.fa26se088.filmlink.dto.payment.response.PaymentReturnResponse;
import com.fa26se088.filmlink.dto.payment.response.VnPayIpnResponse;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.entity.payment.Payment;
import com.fa26se088.filmlink.entity.payment.PaymentGatewayEvent;
import com.fa26se088.filmlink.entity.payment.enums.PaymentDirection;
import com.fa26se088.filmlink.entity.payment.enums.PaymentMethod;
import com.fa26se088.filmlink.entity.payment.enums.PaymentPurpose;
import com.fa26se088.filmlink.entity.payment.enums.PaymentStatus;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.payment.PaymentMapper;
import com.fa26se088.filmlink.repository.payment.PaymentGatewayEventRepository;
import com.fa26se088.filmlink.repository.payment.PaymentRepository;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import com.fa26se088.filmlink.service.payment.event.PaymentSucceededEvent;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class PaymentServiceImplTest {

  private static final String PAY_URL = "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html";
  private static final Instant FIXED_NOW = Instant.parse("2026-11-12T10:00:00Z");
  private static final Clock CLOCK = Clock.fixed(FIXED_NOW, ZoneId.of("UTC"));

  @Mock private PaymentRepository paymentRepository;
  @Mock private PaymentGatewayEventRepository paymentGatewayEventRepository;
  @Mock private SystemParameterService systemParameterService;
  @Mock private PaymentGatewayClient paymentGatewayClient;
  @Mock private AuditLogService auditLogService;
  @Mock private ApplicationEventPublisher eventPublisher;
  @Mock private NamedParameterJdbcTemplate jdbcTemplate;

  private final PaymentMapper paymentMapper = new PaymentMapper();
  private VnPayClient vnPayClient;
  private PaymentServiceImpl service;

  private final AuthenticatedAccount photographerAuth =
      new AuthenticatedAccount(100L, "photographer@example.com", UserAccountRole.PHOTOGRAPHER);
  private final AuthenticatedAccount otherAuth =
      new AuthenticatedAccount(200L, "other@example.com", UserAccountRole.PHOTOGRAPHER);
  private final AuthenticatedAccount adminAuth =
      new AuthenticatedAccount(999L, "admin@example.com", UserAccountRole.ADMIN);

  @BeforeEach
  void setUp() {
    vnPayClient =
        new VnPayClient(
            new VnPayProperties("TESTCODE", "test-only-secret", PAY_URL, "http://localhost/r"),
            CLOCK);
    service =
        new PaymentServiceImpl(
            paymentRepository,
            paymentGatewayEventRepository,
            paymentGatewayClient,
            paymentMapper,
            auditLogService,
            systemParameterService,
            eventPublisher,
            CLOCK,
            vnPayClient,
            jdbcTemplate,
            null);
  }

  // -------------------------------------------------------------------------
  // 1. SPIKE Sandbox Tests (backward compatibility)
  // -------------------------------------------------------------------------

  @Test
  void notConfigured_returns503() {
    PaymentServiceImpl unconfiguredService =
        new PaymentServiceImpl(
            paymentRepository,
            paymentGatewayEventRepository,
            paymentGatewayClient,
            paymentMapper,
            auditLogService,
            systemParameterService,
            eventPublisher,
            CLOCK,
            new VnPayClient(new VnPayProperties("", "", PAY_URL, ""), CLOCK),
            jdbcTemplate,
            null);

    assertThatThrownBy(
            () ->
                unconfiguredService.createVnPaySandboxUrl(
                    new CreateVnPayPaymentUrlRequest(100_000L, null, null), "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.PAYMENT_GATEWAY_NOT_CONFIGURED);
  }

  @Test
  void configured_returnsSandboxUrlWithDefaultLocale() {
    String url =
        service
            .createVnPaySandboxUrl(
                new CreateVnPayPaymentUrlRequest(100_000L, null, null), "127.0.0.1")
            .paymentUrl();

    assertThat(url).startsWith(PAY_URL + "?").contains("vnp_Locale=vn").contains("vnp_SecureHash=");
  }

  // -------------------------------------------------------------------------
  // 2. Contract SPEC-00 §4.5: createOrderPayment / createOrderTopUp / netPaidForOrder / refund
  // -------------------------------------------------------------------------

  private void stubNewPaymentFlow(long amount) {
    when(paymentGatewayClient.isConfigured()).thenReturn(true);
    when(systemParameterService.getInteger(SystemParameterKey.PAYMENT_LINK_TTL_MINUTES))
        .thenReturn(15);
    when(paymentRepository.findReusablePending(
            eq(1L), any(PaymentPurpose.class), eq(PaymentStatus.PENDING), eq(amount), eq(FIXED_NOW)))
        .thenReturn(Optional.empty());
    when(paymentGatewayClient.buildPaymentUrl(
            anyString(), eq(amount), anyString(), any(), anyString(), anyString(), any(), any(), any()))
        .thenReturn(PAY_URL + "?token=mock");
    when(paymentRepository.save(any(Payment.class)))
        .thenAnswer(
            i -> {
              Payment p = i.getArgument(0);
              ReflectionTestUtils.setField(p, "id", 10L);
              return p;
            });
  }

  @Test
  @DisplayName("UC30: createOrderPayment tạo payment PENDING (IN, VNPAY) và trả URL, hạn = TTL tham số")
  void createOrderPayment_createsPendingAndUrl() {
    stubNewPaymentFlow(250_000L);

    PaymentLink link = service.createOrderPayment(1L, 100L, 250_000L, "127.0.0.1");

    ArgumentCaptor<Payment> captor = ArgumentCaptor.forClass(Payment.class);
    verify(paymentRepository).save(captor.capture());
    Payment saved = captor.getValue();
    assertThat(saved.getPurpose()).isEqualTo(PaymentPurpose.ORDER_PAYMENT);
    assertThat(saved.getDirection()).isEqualTo(PaymentDirection.IN);
    assertThat(saved.getMethod()).isEqualTo(PaymentMethod.VNPAY);
    assertThat(saved.getStatus()).isEqualTo(PaymentStatus.PENDING);
    assertThat(saved.getAmountVnd()).isEqualTo(250_000L);
    assertThat(saved.getServiceOrderId()).isEqualTo(1L);
    assertThat(saved.getCounterpartyAccountId()).isEqualTo(100L);
    assertThat(saved.getPaymentUrlExpiresAt()).isEqualTo(FIXED_NOW.plusSeconds(15 * 60));

    assertThat(link.paymentId()).isEqualTo(10L);
    assertThat(link.transactionCode()).isEqualTo(saved.getTransactionCode());
    assertThat(link.paymentUrl()).startsWith(PAY_URL);
    assertThat(link.expiresAt()).isEqualTo(FIXED_NOW.plusSeconds(15 * 60));

    verify(auditLogService)
        .recordSuccess(
            argThat(
                entry ->
                    entry.action() == AuditAction.PAYMENT_CREATED
                        && entry.targetType() == AuditTargetType.PAYMENT
                        && entry.targetId().equals(10L)));
  }

  @Test
  @DisplayName("UC30: gọi createOrderPayment lần 2 khi PENDING còn hạn trả lại cùng paymentId, không tạo mới")
  void createOrderPayment_secondCallWhilePending_returnsSamePayment() {
    Payment pending = createSamplePayment(10L, "TXN123456789", 250_000L, PaymentStatus.PENDING);
    Instant expiresAt = FIXED_NOW.plusSeconds(600);
    pending.setPaymentUrlExpiresAt(expiresAt);
    when(paymentGatewayClient.isConfigured()).thenReturn(true);
    when(paymentRepository.findReusablePending(
            1L, PaymentPurpose.ORDER_PAYMENT, PaymentStatus.PENDING, 250_000L, FIXED_NOW))
        .thenReturn(Optional.of(pending));
    when(paymentGatewayClient.buildPaymentUrl(
            eq("TXN123456789"),
            eq(250_000L),
            anyString(),
            any(),
            anyString(),
            anyString(),
            any(),
            any(),
            eq(expiresAt)))
        .thenReturn(PAY_URL + "?token=again");

    PaymentLink link = service.createOrderPayment(1L, 100L, 250_000L, "127.0.0.1");

    assertThat(link.paymentId()).isEqualTo(10L);
    assertThat(link.transactionCode()).isEqualTo("TXN123456789");
    assertThat(link.expiresAt()).isEqualTo(expiresAt);
    verify(paymentRepository, never()).save(any());
  }

  @Test
  @DisplayName("BR-18: createOrderTopUp tạo payment purpose ORDER_TOP_UP")
  void createOrderTopUp_createsTopUpPayment() {
    stubNewPaymentFlow(50_000L);

    service.createOrderTopUp(1L, 100L, 50_000L, "127.0.0.1");

    ArgumentCaptor<Payment> captor = ArgumentCaptor.forClass(Payment.class);
    verify(paymentRepository).save(captor.capture());
    assertThat(captor.getValue().getPurpose()).isEqualTo(PaymentPurpose.ORDER_TOP_UP);
    assertThat(captor.getValue().getDirection()).isEqualTo(PaymentDirection.IN);
  }

  @Test
  @DisplayName("UC30: số tiền <= 0 bị từ chối")
  void createOrderPayment_nonPositiveAmount_throws() {
    assertThatThrownBy(() -> service.createOrderPayment(1L, 100L, 0L, "127.0.0.1"))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.PAYMENT_INVALID_STATE));
  }

  @Test
  @DisplayName("Cổng thanh toán chưa cấu hình -> PAYMENT_GATEWAY_NOT_CONFIGURED")
  void createOrderPayment_gatewayNotConfigured_throws() {
    when(paymentGatewayClient.isConfigured()).thenReturn(false);

    assertThatThrownBy(() -> service.createOrderPayment(1L, 100L, 250_000L, "127.0.0.1"))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.PAYMENT_GATEWAY_NOT_CONFIGURED));
  }

  @Test
  @DisplayName("netPaidForOrder = tổng IN SUCCEEDED − tổng OUT SUCCEEDED (bỏ PENDING / FAILED)")
  void netPaidForOrder_succeededInMinusSucceededOut() {
    Payment paid = createSamplePayment(1L, "A", 250_000L, PaymentStatus.SUCCEEDED);
    Payment topUp = createSamplePayment(2L, "B", 50_000L, PaymentStatus.SUCCEEDED);
    topUp.setPurpose(PaymentPurpose.ORDER_TOP_UP);
    Payment pendingTopUp = createSamplePayment(3L, "C", 70_000L, PaymentStatus.PENDING);
    Payment failed = createSamplePayment(4L, "D", 90_000L, PaymentStatus.FAILED);
    Payment refund = createSamplePayment(5L, "E", 30_000L, PaymentStatus.SUCCEEDED);
    refund.setPurpose(PaymentPurpose.ORDER_REFUND);
    refund.setDirection(PaymentDirection.OUT);
    Payment manualRefund = createSamplePayment(6L, "F", 20_000L, PaymentStatus.AWAITING_MANUAL);
    manualRefund.setPurpose(PaymentPurpose.ORDER_REFUND);
    manualRefund.setDirection(PaymentDirection.OUT);
    when(paymentRepository.findByServiceOrderId(1L))
        .thenReturn(List.of(paid, topUp, pendingTopUp, failed, refund, manualRefund));

    assertThat(service.netPaidForOrder(1L)).isEqualTo(270_000L);
  }

  @Test
  @DisplayName("BR-38: createOrderRefund tạo ORDER_REFUND (OUT) liên kết khoản IN đã thành công")
  void createOrderRefund_gatewayAccepts_succeeded() {
    Payment origin = createSamplePayment(10L, "TXN123456789", 250_000L, PaymentStatus.SUCCEEDED);
    origin.setGatewayTransactionNo("VNPGW1");
    when(paymentRepository.findByServiceOrderId(1L)).thenReturn(List.of(origin));
    when(paymentRepository.findByServiceOrderIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(origin));
    when(paymentGatewayClient.refund("TXN123456789", "VNPGW1", 50_000L, "huy don"))
        .thenReturn(true);
    when(paymentRepository.save(any(Payment.class))).thenAnswer(i -> i.getArgument(0));

    service.createOrderRefund(1L, 50_000L, "huy don");

    ArgumentCaptor<Payment> captor = ArgumentCaptor.forClass(Payment.class);
    verify(paymentRepository).save(captor.capture());
    Payment refund = captor.getValue();
    assertThat(refund.getPurpose()).isEqualTo(PaymentPurpose.ORDER_REFUND);
    assertThat(refund.getDirection()).isEqualTo(PaymentDirection.OUT);
    assertThat(refund.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
    assertThat(refund.getRefundedPaymentId()).isEqualTo(10L);
    assertThat(refund.getCounterpartyAccountId()).isEqualTo(100L);
  }

  @Test
  @DisplayName("BR-39: cổng hoàn tiền lỗi -> refund AWAITING_MANUAL cho Admin")
  void createOrderRefund_gatewayError_awaitingManual() {
    Payment origin = createSamplePayment(10L, "TXN123456789", 250_000L, PaymentStatus.SUCCEEDED);
    when(paymentRepository.findByServiceOrderId(1L)).thenReturn(List.of(origin));
    when(paymentRepository.findByServiceOrderIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(origin));
    when(paymentGatewayClient.refund(anyString(), any(), anyLong(), anyString()))
        .thenThrow(new IllegalStateException("timeout"));
    when(paymentRepository.save(any(Payment.class))).thenAnswer(i -> i.getArgument(0));

    service.createOrderRefund(1L, 50_000L, "huy don");

    ArgumentCaptor<Payment> captor = ArgumentCaptor.forClass(Payment.class);
    verify(paymentRepository).save(captor.capture());
    assertThat(captor.getValue().getStatus()).isEqualTo(PaymentStatus.AWAITING_MANUAL);
  }

  @Test
  @DisplayName("createOrderRefund vượt quá số tiền thực nhận (netPaidForOrder) -> PAYMENT_INVALID_STATE")
  void createOrderRefund_exceedsNetPaid_throws() {
    Payment origin = createSamplePayment(10L, "TXN123456789", 250_000L, PaymentStatus.SUCCEEDED);
    when(paymentRepository.findByServiceOrderId(1L)).thenReturn(List.of(origin));

    assertThatThrownBy(() -> service.createOrderRefund(1L, 300_000L, "huy don"))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.PAYMENT_INVALID_STATE));
    verify(paymentRepository, never()).save(any());
  }

  @Test
  @DisplayName("createOrderRefund khi đơn chưa có khoản thanh toán thành công -> PAYMENT_INVALID_STATE")
  void createOrderRefund_noSucceededPayment_throws() {
    when(paymentRepository.findByServiceOrderId(1L)).thenReturn(List.of());

    assertThatThrownBy(() -> service.createOrderRefund(1L, 50_000L, "huy don"))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.PAYMENT_INVALID_STATE));
  }

  @Test
  @DisplayName("UC62: createSalePayment tạo payment SALE_PAYMENT (PENDING, IN, VNPAY) cho giao dịch ký gửi")
  void createSalePayment_createsPendingSalePaymentAndUrl() {
    when(paymentGatewayClient.isConfigured()).thenReturn(true);
    when(systemParameterService.getInteger(SystemParameterKey.PAYMENT_LINK_TTL_MINUTES))
        .thenReturn(15);
    when(paymentRepository.findReusableSalePending(
            eq(88L),
            eq(PaymentPurpose.SALE_PAYMENT),
            eq(PaymentStatus.PENDING),
            eq(3_000_000L),
            eq(FIXED_NOW)))
        .thenReturn(Optional.empty());
    when(paymentGatewayClient.buildPaymentUrl(
            anyString(),
            eq(3_000_000L),
            anyString(),
            any(),
            anyString(),
            anyString(),
            any(),
            any(),
            any()))
        .thenReturn(PAY_URL + "?sale=88");
    when(paymentRepository.save(any(Payment.class)))
        .thenAnswer(
            i -> {
              Payment p = i.getArgument(0);
              ReflectionTestUtils.setField(p, "id", 880L);
              return p;
            });

    PaymentLink link = service.createSalePayment(88L, 100L, 3_000_000L, "127.0.0.1");

    ArgumentCaptor<Payment> captor = ArgumentCaptor.forClass(Payment.class);
    verify(paymentRepository).save(captor.capture());
    Payment saved = captor.getValue();
    assertThat(saved.getPurpose()).isEqualTo(PaymentPurpose.SALE_PAYMENT);
    assertThat(saved.getDirection()).isEqualTo(PaymentDirection.IN);
    assertThat(saved.getMethod()).isEqualTo(PaymentMethod.VNPAY);
    assertThat(saved.getStatus()).isEqualTo(PaymentStatus.PENDING);
    assertThat(saved.getConsignmentSaleId()).isEqualTo(88L);
    assertThat(saved.getServiceOrderId()).isNull();
    assertThat(saved.getCounterpartyAccountId()).isEqualTo(100L);
    assertThat(link.paymentId()).isEqualTo(880L);
    assertThat(link.paymentUrl()).startsWith(PAY_URL);
  }

  @Test
  @DisplayName("by-order: người không phải counterparty bị PAYMENT_ACCESS_DENIED; Admin xem được")
  void getPaymentsByOrderId_accessByPaymentData() {
    Payment payment = createSamplePayment(10L, "TXN123456789", 250_000L, PaymentStatus.SUCCEEDED);
    when(paymentRepository.findByServiceOrderIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(payment));

    assertThat(service.getPaymentsByOrderId(1L, photographerAuth)).hasSize(1);
    assertThat(service.getPaymentsByOrderId(1L, adminAuth)).hasSize(1);
    assertThatThrownBy(() -> service.getPaymentsByOrderId(1L, otherAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.PAYMENT_ACCESS_DENIED));
  }

  // -------------------------------------------------------------------------
  // 3. processVnPayIpn (UC30, BR-09, Q9, Q10)
  // -------------------------------------------------------------------------

  @Test
  @DisplayName("PAY-03: IPN hợp lệ (RspCode 00) -> Payment SUCCEEDED, phát PaymentSucceededEvent")
  void processVnPayIpn_success_updatesPaymentAndPublishesEvent() {
    Payment payment = createSamplePayment(10L, "TXN123456789", 250_000L, PaymentStatus.PENDING);
    when(paymentGatewayClient.provider()).thenReturn("vnpay");
    when(paymentGatewayClient.verifySignature(any())).thenReturn(true);
    when(paymentRepository.findByTransactionCodeForUpdate("TXN123456789"))
        .thenReturn(Optional.of(payment));
    when(paymentRepository.save(any(Payment.class))).thenAnswer(i -> i.getArgument(0));

    Map<String, String> ipnParams = new HashMap<>();
    ipnParams.put("vnp_TxnRef", "TXN123456789");
    ipnParams.put("vnp_Amount", "25000000"); // 250,000 x 100
    ipnParams.put("vnp_ResponseCode", "00");
    ipnParams.put("vnp_TransactionNo", "VNPGW999888");
    ipnParams.put("vnp_BankCode", "NCB");

    VnPayIpnResponse response = service.processVnPayIpn(ipnParams);

    assertThat(response.rspCode()).isEqualTo("00");
    assertThat(payment.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
    assertThat(payment.getGatewayTransactionNo()).isEqualTo("VNPGW999888");
    assertThat(payment.getSucceededAt()).isEqualTo(FIXED_NOW);

    // Ghi audit log
    verify(auditLogService).recordSuccess(argThat(entry ->
        entry.action() == AuditAction.PAYMENT_SUCCEEDED
            && entry.targetType() == AuditTargetType.PAYMENT
            && entry.targetId().equals(10L)));

    // Phát sự kiện PaymentSucceededEvent đồng bộ trong cùng transaction
    ArgumentCaptor<PaymentSucceededEvent> eventCaptor = ArgumentCaptor.forClass(PaymentSucceededEvent.class);
    verify(eventPublisher).publishEvent(eventCaptor.capture());
    PaymentSucceededEvent event = eventCaptor.getValue();
    assertThat(event.paymentId()).isEqualTo(10L);
    assertThat(event.purpose()).isEqualTo(PaymentPurpose.ORDER_PAYMENT);
    assertThat(event.serviceOrderId()).isEqualTo(1L);
    assertThat(event.consignmentSaleId()).isNull();
    assertThat(event.amountVnd()).isEqualTo(250_000L);
    assertThat(event.succeededAt()).isEqualTo(FIXED_NOW);
  }

  @Test
  @DisplayName("PAY-04: IPN chữ ký sai -> Từ chối, trả RspCode 97")
  void processVnPayIpn_invalidSignature_returns97() {
    when(paymentGatewayClient.provider()).thenReturn("vnpay");
    when(paymentGatewayClient.verifySignature(any())).thenReturn(false);

    Map<String, String> ipnParams = Map.of(
        "vnp_TxnRef", "TXN123456789",
        "vnp_Amount", "25000000",
        "vnp_ResponseCode", "00");

    VnPayIpnResponse response = service.processVnPayIpn(ipnParams);

    assertThat(response.rspCode()).isEqualTo("97");
    verify(paymentRepository, never()).save(any());
    verify(eventPublisher, never()).publishEvent(any());
  }

  @Test
  @DisplayName("PAY-05: IPN gửi lại cùng mã giao dịch đã thành công -> Idempotent, trả RspCode 02")
  void processVnPayIpn_alreadyConfirmed_returns02() {
    Payment payment = createSamplePayment(10L, "TXN123456789", 250_000L, PaymentStatus.SUCCEEDED);
    when(paymentGatewayClient.provider()).thenReturn("vnpay");
    when(paymentGatewayClient.verifySignature(any())).thenReturn(true);
    when(paymentRepository.findByTransactionCodeForUpdate("TXN123456789"))
        .thenReturn(Optional.of(payment));

    Map<String, String> ipnParams = Map.of(
        "vnp_TxnRef", "TXN123456789",
        "vnp_Amount", "25000000",
        "vnp_ResponseCode", "00");

    VnPayIpnResponse response = service.processVnPayIpn(ipnParams);

    assertThat(response.rspCode()).isEqualTo("02");
    verify(paymentRepository, never()).save(any());
    verify(eventPublisher, never()).publishEvent(any());
  }

  @Test
  @DisplayName("PAY-05b: IPN cho giao dịch không ở trạng thái PENDING (VD: FAILED) -> Idempotent, trả RspCode 02")
  void processVnPayIpn_nonPendingStatus_returns02WithoutModifying() {
    Payment payment = createSamplePayment(10L, "TXN123456789", 250_000L, PaymentStatus.FAILED);
    when(paymentGatewayClient.provider()).thenReturn("vnpay");
    when(paymentGatewayClient.verifySignature(any())).thenReturn(true);
    when(paymentRepository.findByTransactionCodeForUpdate("TXN123456789"))
        .thenReturn(Optional.of(payment));

    Map<String, String> ipnParams = Map.of(
        "vnp_TxnRef", "TXN123456789",
        "vnp_Amount", "25000000",
        "vnp_ResponseCode", "00");

    VnPayIpnResponse response = service.processVnPayIpn(ipnParams);

    assertThat(response.rspCode()).isEqualTo("02");
    verify(paymentRepository, never()).save(any());
    verify(eventPublisher, never()).publishEvent(any());
  }

  @Test
  @DisplayName("PAY-07: IPN sai số tiền -> Đánh dấu FAILED, ghi audit, trả RspCode 04")
  void processVnPayIpn_wrongAmount_returns04() {
    Payment payment = createSamplePayment(10L, "TXN123456789", 250_000L, PaymentStatus.PENDING);
    when(paymentGatewayClient.provider()).thenReturn("vnpay");
    when(paymentGatewayClient.verifySignature(any())).thenReturn(true);
    when(paymentRepository.findByTransactionCodeForUpdate("TXN123456789"))
        .thenReturn(Optional.of(payment));
    when(paymentRepository.save(any(Payment.class))).thenAnswer(i -> i.getArgument(0));

    Map<String, String> ipnParams = Map.of(
        "vnp_TxnRef", "TXN123456789",
        "vnp_Amount", "10000000", // Sai số tiền (100k thay vì 250k)
        "vnp_ResponseCode", "00");

    VnPayIpnResponse response = service.processVnPayIpn(ipnParams);

    assertThat(response.rspCode()).isEqualTo("04");
    assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
    assertThat(payment.getFailureReason()).contains("250000");
    verify(paymentRepository).save(payment);
    verify(auditLogService).recordSuccess(argThat(entry ->
        entry.action() == AuditAction.PAYMENT_FAILED
            && entry.targetType() == AuditTargetType.PAYMENT
            && entry.targetId().equals(10L)));
    verify(eventPublisher, never()).publishEvent(any());
  }

  @Test
  @DisplayName("PAY-08: IPN mã giao dịch không tồn tại -> Trả RspCode 01")
  void processVnPayIpn_orderNotFound_returns01() {
    when(paymentGatewayClient.provider()).thenReturn("vnpay");
    when(paymentGatewayClient.verifySignature(any())).thenReturn(true);
    when(paymentRepository.findByTransactionCodeForUpdate("UNKNOWN_TXN"))
        .thenReturn(Optional.empty());

    Map<String, String> ipnParams = Map.of(
        "vnp_TxnRef", "UNKNOWN_TXN",
        "vnp_Amount", "25000000",
        "vnp_ResponseCode", "00");

    VnPayIpnResponse response = service.processVnPayIpn(ipnParams);

    assertThat(response.rspCode()).isEqualTo("01");
    verify(paymentRepository, never()).save(any());
  }

  @Test
  @DisplayName("PAY-09: IPN báo thất bại (ResponseCode != 00) -> Payment FAILED")
  void processVnPayIpn_failedResponseCode_marksPaymentFailed() {
    Payment payment = createSamplePayment(10L, "TXN123456789", 250_000L, PaymentStatus.PENDING);
    when(paymentGatewayClient.provider()).thenReturn("vnpay");
    when(paymentGatewayClient.verifySignature(any())).thenReturn(true);
    when(paymentRepository.findByTransactionCodeForUpdate("TXN123456789"))
        .thenReturn(Optional.of(payment));
    when(paymentRepository.save(any(Payment.class))).thenAnswer(i -> i.getArgument(0));

    Map<String, String> ipnParams = new HashMap<>();
    ipnParams.put("vnp_TxnRef", "TXN123456789");
    ipnParams.put("vnp_Amount", "25000000");
    ipnParams.put("vnp_ResponseCode", "24"); // Khách hủy giao dịch

    VnPayIpnResponse response = service.processVnPayIpn(ipnParams);

    assertThat(response.rspCode()).isEqualTo("00"); // Phản hồi cho VNPay là đã nhận tin
    assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
    assertThat(payment.getFailureReason()).contains("24");
    verify(eventPublisher, never()).publishEvent(any());
  }

  // -------------------------------------------------------------------------
  // 4. processVnPayReturn (SRS 4.1)
  // -------------------------------------------------------------------------

  @Test
  @DisplayName("PAY-12: Gọi return URL thành công không làm đổi trạng thái DB")
  void processVnPayReturn_validSignature_returnsResultWithoutChangingState() {
    Payment payment = createSamplePayment(10L, "TXN123456789", 250_000L, PaymentStatus.PENDING);
    when(paymentGatewayClient.verifySignature(any())).thenReturn(true);
    when(paymentRepository.findByTransactionCode("TXN123456789")).thenReturn(Optional.of(payment));

    Map<String, String> returnParams = Map.of(
        "vnp_TxnRef", "TXN123456789",
        "vnp_ResponseCode", "00",
        "vnp_Amount", "25000000");

    PaymentReturnResponse response = service.processVnPayReturn(returnParams);

    assertThat(response.success()).isTrue();
    assertThat(response.transactionCode()).isEqualTo("TXN123456789");
    assertThat(response.amountVnd()).isEqualTo(250_000L);
    assertThat(response.paymentStatus()).isEqualTo(PaymentStatus.PENDING);
    verify(paymentRepository, never()).save(any());
  }

  @Test
  @DisplayName("IPN trùng khoá uq_payment_gateway_events_dedup -> bỏ qua insert lặp, vẫn trả 02")
  void processVnPayIpn_duplicateGatewayEvent_skipsInsertAndReturns02() {
    Payment payment = createSamplePayment(10L, "TXN123456789", 250_000L, PaymentStatus.SUCCEEDED);
    when(paymentGatewayClient.provider()).thenReturn("vnpay");
    when(paymentGatewayClient.verifySignature(any())).thenReturn(true);
    when(paymentRepository.findByTransactionCodeForUpdate("TXN123456789"))
        .thenReturn(Optional.of(payment));
    when(paymentGatewayEventRepository.existsDuplicateEvent(any(), any(), any(), any(), any()))
        .thenReturn(true);

    VnPayIpnResponse response =
        service.processVnPayIpn(
            Map.of(
                "vnp_TxnRef", "TXN123456789",
                "vnp_Amount", "25000000",
                "vnp_ResponseCode", "00",
                "vnp_TransactionNo", "VNPGW999888"));

    assertThat(response.rspCode()).isEqualTo("02");
    verify(paymentGatewayEventRepository, never()).save(any());
  }

  @Test
  @DisplayName("SPEC-02 P-02: ResponseCode=00 nhưng TransactionStatus!=00 -> Payment FAILED")
  void processVnPayIpn_nonZeroTransactionStatus_marksFailed() {
    Payment payment = createSamplePayment(10L, "TXN123456789", 250_000L, PaymentStatus.PENDING);
    when(paymentGatewayClient.provider()).thenReturn("vnpay");
    when(paymentGatewayClient.verifySignature(any())).thenReturn(true);
    when(paymentRepository.findByTransactionCodeForUpdate("TXN123456789"))
        .thenReturn(Optional.of(payment));
    when(paymentRepository.save(any(Payment.class))).thenAnswer(i -> i.getArgument(0));

    VnPayIpnResponse response =
        service.processVnPayIpn(
            Map.of(
                "vnp_TxnRef", "TXN123456789",
                "vnp_Amount", "25000000",
                "vnp_ResponseCode", "00",
                "vnp_TransactionStatus", "02"));

    assertThat(response.rspCode()).isEqualTo("00");
    assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
    verify(eventPublisher, never()).publishEvent(any());
  }

  @Test
  @DisplayName("UC60: cancelPendingOrderPayments chuyển các giao dịch PENDING sang CANCELLED")
  void cancelPendingOrderPayments_cancelsOnlyPending() {
    Payment pending = createSamplePayment(10L, "TXN_PENDING", 220_000L, PaymentStatus.PENDING);
    Payment failed = createSamplePayment(11L, "TXN_FAILED", 220_000L, PaymentStatus.FAILED);
    when(paymentRepository.findByServiceOrderId(1L)).thenReturn(List.of(pending, failed));
    when(paymentRepository.save(any(Payment.class))).thenAnswer(i -> i.getArgument(0));

    service.cancelPendingOrderPayments(1L, "Khách huỷ đơn");

    assertThat(pending.getStatus()).isEqualTo(PaymentStatus.CANCELLED);
    assertThat(failed.getStatus()).isEqualTo(PaymentStatus.FAILED);
    verify(paymentRepository).save(pending);
  }

  // -------------------------------------------------------------------------
  // 5. Additional Unit Test Matrix Cases (Func01, Func02, Func03)
  // -------------------------------------------------------------------------

  @Test
  @DisplayName("Func01-UTCID05 createOrderPayment boundary amountVnd=1 creates PENDING payment")
  void createOrderPayment_minPositiveAmountOneVnd_createsPending() {
    stubNewPaymentFlow(1L);

    PaymentLink link = service.createOrderPayment(1L, 100L, 1L, "127.0.0.1");

    assertThat(link.paymentId()).isEqualTo(10L);
    assertThat(link.paymentUrl()).startsWith(PAY_URL);
  }

  @Test
  @DisplayName("Func01-UTCID06 createOrderPayment null serviceOrderId throws VALIDATION_ERROR")
  void createOrderPayment_nullServiceOrderId_throwsValidationError() {
    assertThatThrownBy(() -> service.createOrderPayment(null, 100L, 250_000L, "127.0.0.1"))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    verify(paymentRepository, never()).save(any());
  }

  @Test
  @DisplayName("Func01-UTCID07 createOrderPayment null payerAccountId throws VALIDATION_ERROR")
  void createOrderPayment_nullPayerAccountId_throwsValidationError() {
    assertThatThrownBy(() -> service.createOrderPayment(1L, null, 250_000L, "127.0.0.1"))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    verify(paymentRepository, never()).save(any());
  }

  @Test
  @DisplayName("Func01-UTCID08 createOrderPayment negative amountVnd throws PAYMENT_INVALID_STATE")
  void createOrderPayment_negativeAmount_throwsInvalidState() {
    assertThatThrownBy(() -> service.createOrderPayment(1L, 100L, -1_000L, "127.0.0.1"))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.PAYMENT_INVALID_STATE));
    verify(paymentRepository, never()).save(any());
  }

  @Test
  @DisplayName("Func01-UTCID09 createOrderPayment for distinct order creates independent payment")
  void createOrderPayment_distinctOrder_createsIndependentPayment() {
    when(paymentGatewayClient.isConfigured()).thenReturn(true);
    when(systemParameterService.getInteger(SystemParameterKey.PAYMENT_LINK_TTL_MINUTES))
        .thenReturn(15);
    when(paymentRepository.findReusablePending(
            eq(2L), eq(PaymentPurpose.ORDER_PAYMENT), eq(PaymentStatus.PENDING), eq(120_000L), eq(FIXED_NOW)))
        .thenReturn(Optional.empty());
    when(paymentGatewayClient.buildPaymentUrl(
            anyString(),
            eq(120_000L),
            anyString(),
            any(),
            anyString(),
            anyString(),
            any(),
            any(),
            any()))
        .thenReturn(PAY_URL + "?order=2");
    when(paymentRepository.save(any(Payment.class)))
        .thenAnswer(
            i -> {
              Payment p = i.getArgument(0);
              ReflectionTestUtils.setField(p, "id", 20L);
              return p;
            });

    PaymentLink link = service.createOrderPayment(2L, 100L, 120_000L, "10.0.0.1");

    assertThat(link.paymentId()).isEqualTo(20L);
    assertThat(link.paymentUrl()).contains("order=2");
  }

  @Test
  @DisplayName("Func02-UTCID10 processVnPayIpn with explicit TransactionStatus=00 succeeds")
  void processVnPayIpn_explicitZeroTransactionStatus_succeeds() {
    Payment payment = createSamplePayment(10L, "TXN123456789", 250_000L, PaymentStatus.PENDING);
    when(paymentGatewayClient.provider()).thenReturn("vnpay");
    when(paymentGatewayClient.verifySignature(any())).thenReturn(true);
    when(paymentRepository.findByTransactionCodeForUpdate("TXN123456789"))
        .thenReturn(Optional.of(payment));
    when(paymentRepository.save(any(Payment.class))).thenAnswer(i -> i.getArgument(0));

    VnPayIpnResponse response =
        service.processVnPayIpn(
            Map.of(
                "vnp_TxnRef", "TXN123456789",
                "vnp_Amount", "25000000",
                "vnp_ResponseCode", "00",
                "vnp_TransactionStatus", "00",
                "vnp_TransactionNo", "GW001"));

    assertThat(response.rspCode()).isEqualTo("00");
    assertThat(payment.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
    verify(eventPublisher).publishEvent(any(PaymentSucceededEvent.class));
  }

  @Test
  @DisplayName("Func02-UTCID11 processVnPayIpn for SALE_PAYMENT publishes consignmentSaleId event")
  void processVnPayIpn_salePaymentSuccess_publishesSaleEvent() {
    Payment payment = createSamplePayment(88L, "TXNSALE88888", 3_000_000L, PaymentStatus.PENDING);
    payment.setPurpose(PaymentPurpose.SALE_PAYMENT);
    payment.setServiceOrderId(null);
    payment.setConsignmentSaleId(55L);
    when(paymentGatewayClient.provider()).thenReturn("vnpay");
    when(paymentGatewayClient.verifySignature(any())).thenReturn(true);
    when(paymentRepository.findByTransactionCodeForUpdate("TXNSALE88888"))
        .thenReturn(Optional.of(payment));
    when(paymentRepository.save(any(Payment.class))).thenAnswer(i -> i.getArgument(0));

    VnPayIpnResponse response =
        service.processVnPayIpn(
            Map.of(
                "vnp_TxnRef", "TXNSALE88888",
                "vnp_Amount", "300000000",
                "vnp_ResponseCode", "00",
                "vnp_TransactionNo", "GWSALE1"));

    assertThat(response.rspCode()).isEqualTo("00");
    ArgumentCaptor<PaymentSucceededEvent> captor = ArgumentCaptor.forClass(PaymentSucceededEvent.class);
    verify(eventPublisher).publishEvent(captor.capture());
    assertThat(captor.getValue().purpose()).isEqualTo(PaymentPurpose.SALE_PAYMENT);
    assertThat(captor.getValue().consignmentSaleId()).isEqualTo(55L);
    assertThat(captor.getValue().serviceOrderId()).isNull();
  }

  @Test
  @DisplayName("Func02-UTCID12 processVnPayIpn boundary amount off by 1 VND returns 04 and FAILED")
  void processVnPayIpn_amountOffByOneVnd_marksFailedReturns04() {
    Payment payment = createSamplePayment(10L, "TXN123456789", 250_000L, PaymentStatus.PENDING);
    when(paymentGatewayClient.provider()).thenReturn("vnpay");
    when(paymentGatewayClient.verifySignature(any())).thenReturn(true);
    when(paymentRepository.findByTransactionCodeForUpdate("TXN123456789"))
        .thenReturn(Optional.of(payment));
    when(paymentRepository.save(any(Payment.class))).thenAnswer(i -> i.getArgument(0));

    VnPayIpnResponse response =
        service.processVnPayIpn(
            Map.of(
                "vnp_TxnRef", "TXN123456789",
                "vnp_Amount", "24999900",
                "vnp_ResponseCode", "00"));

    assertThat(response.rspCode()).isEqualTo("04");
    assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
    verify(eventPublisher, never()).publishEvent(any());
  }

  @Test
  @DisplayName("Func02-UTCID13 processVnPayIpn non-numeric vnp_Amount returns 04 without modifying payment")
  void processVnPayIpn_nonNumericAmount_returns04WithoutSaving() {
    Payment payment = createSamplePayment(10L, "TXN123456789", 250_000L, PaymentStatus.PENDING);
    when(paymentGatewayClient.provider()).thenReturn("vnpay");
    when(paymentGatewayClient.verifySignature(any())).thenReturn(true);
    when(paymentRepository.findByTransactionCodeForUpdate("TXN123456789"))
        .thenReturn(Optional.of(payment));

    VnPayIpnResponse response =
        service.processVnPayIpn(
            Map.of(
                "vnp_TxnRef", "TXN123456789",
                "vnp_Amount", "INVALID_NUM",
                "vnp_ResponseCode", "00"));

    assertThat(response.rspCode()).isEqualTo("04");
    assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PENDING);
    verify(paymentRepository, never()).save(any());
  }

  @Test
  @DisplayName("Func02-UTCID14 processVnPayIpn missing vnp_Amount marks payment FAILED and returns 04")
  void processVnPayIpn_missingAmount_marksFailedReturns04() {
    Payment payment = createSamplePayment(10L, "TXN123456789", 250_000L, PaymentStatus.PENDING);
    when(paymentGatewayClient.provider()).thenReturn("vnpay");
    when(paymentGatewayClient.verifySignature(any())).thenReturn(true);
    when(paymentRepository.findByTransactionCodeForUpdate("TXN123456789"))
        .thenReturn(Optional.of(payment));
    when(paymentRepository.save(any(Payment.class))).thenAnswer(i -> i.getArgument(0));

    VnPayIpnResponse response =
        service.processVnPayIpn(
            Map.of(
                "vnp_TxnRef", "TXN123456789",
                "vnp_ResponseCode", "00"));

    assertThat(response.rspCode()).isEqualTo("04");
    assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
  }

  @Test
  @DisplayName("Func02-UTCID15 processVnPayIpn for EXPIRED payment returns 02 and queues manual refund")
  void processVnPayIpn_expiredPayment_returns02Idempotent() {
    Payment payment = createSamplePayment(10L, "TXN123456789", 250_000L, PaymentStatus.EXPIRED);
    when(paymentGatewayClient.provider()).thenReturn("vnpay");
    when(paymentGatewayClient.verifySignature(any())).thenReturn(true);
    when(paymentRepository.findByTransactionCodeForUpdate("TXN123456789"))
        .thenReturn(Optional.of(payment));
    when(paymentRepository.existsByRefundedPaymentIdAndPurpose(10L, PaymentPurpose.ORDER_REFUND))
        .thenReturn(false);
    when(paymentRepository.save(any(Payment.class)))
        .thenAnswer(
            inv -> {
              Payment p = inv.getArgument(0);
              ReflectionTestUtils.setField(p, "id", 101L);
              return p;
            });

    VnPayIpnResponse response =
        service.processVnPayIpn(
            Map.of(
                "vnp_TxnRef", "TXN123456789",
                "vnp_Amount", "25000000",
                "vnp_ResponseCode", "00"));

    assertThat(response.rspCode()).isEqualTo("02");
    verify(paymentRepository)
        .save(
            argThat(
                p ->
                    p.getPurpose() == PaymentPurpose.ORDER_REFUND
                        && p.getStatus() == PaymentStatus.AWAITING_MANUAL
                        && p.getRefundedPaymentId().equals(10L)));
    verify(eventPublisher, never()).publishEvent(any(PaymentSucceededEvent.class));
  }

  @Test
  @DisplayName("Func03-UTCID05 createOrderRefund boundary amountVnd == netPaid full refund succeeds")
  void createOrderRefund_exactFullNetPaid_succeeds() {
    Payment origin = createSamplePayment(10L, "TXN123456789", 250_000L, PaymentStatus.SUCCEEDED);
    origin.setGatewayTransactionNo("VNPGW1");
    when(paymentRepository.findByServiceOrderId(1L)).thenReturn(List.of(origin));
    when(paymentRepository.findByServiceOrderIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(origin));
    when(paymentGatewayClient.refund("TXN123456789", "VNPGW1", 250_000L, "full refund"))
        .thenReturn(true);
    when(paymentRepository.save(any(Payment.class))).thenAnswer(i -> i.getArgument(0));

    service.createOrderRefund(1L, 250_000L, "full refund");

    ArgumentCaptor<Payment> captor = ArgumentCaptor.forClass(Payment.class);
    verify(paymentRepository).save(captor.capture());
    assertThat(captor.getValue().getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
    assertThat(captor.getValue().getAmountVnd()).isEqualTo(250_000L);
  }

  @Test
  @DisplayName("Func03-UTCID06 createOrderRefund boundary amountVnd=1 succeeds")
  void createOrderRefund_minOneVnd_succeeds() {
    Payment origin = createSamplePayment(10L, "TXN123456789", 250_000L, PaymentStatus.SUCCEEDED);
    origin.setGatewayTransactionNo("VNPGW1");
    when(paymentRepository.findByServiceOrderId(1L)).thenReturn(List.of(origin));
    when(paymentRepository.findByServiceOrderIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(origin));
    when(paymentGatewayClient.refund("TXN123456789", "VNPGW1", 1L, "min refund")).thenReturn(true);
    when(paymentRepository.save(any(Payment.class))).thenAnswer(i -> i.getArgument(0));

    service.createOrderRefund(1L, 1L, "min refund");

    ArgumentCaptor<Payment> captor = ArgumentCaptor.forClass(Payment.class);
    verify(paymentRepository).save(captor.capture());
    assertThat(captor.getValue().getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
    assertThat(captor.getValue().getAmountVnd()).isEqualTo(1L);
  }

  @Test
  @DisplayName("Func03-UTCID07 createOrderRefund when VNPay rejects refund sets AWAITING_MANUAL")
  void createOrderRefund_gatewayRejects_setsAwaitingManual() {
    Payment origin = createSamplePayment(10L, "TXN123456789", 250_000L, PaymentStatus.SUCCEEDED);
    origin.setGatewayTransactionNo("VNPGW1");
    when(paymentRepository.findByServiceOrderId(1L)).thenReturn(List.of(origin));
    when(paymentRepository.findByServiceOrderIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(origin));
    when(paymentGatewayClient.refund("TXN123456789", "VNPGW1", 50_000L, "huy don"))
        .thenReturn(false);
    when(paymentRepository.save(any(Payment.class))).thenAnswer(i -> i.getArgument(0));

    service.createOrderRefund(1L, 50_000L, "huy don");

    ArgumentCaptor<Payment> captor = ArgumentCaptor.forClass(Payment.class);
    verify(paymentRepository).save(captor.capture());
    assertThat(captor.getValue().getStatus()).isEqualTo(PaymentStatus.AWAITING_MANUAL);
    assertThat(captor.getValue().getFailureReason()).contains("từ chối hoàn tiền tự động");
  }

  @Test
  @DisplayName("Func03-UTCID08 createOrderRefund for PAY_AT_LAB origin sets AWAITING_MANUAL without gateway call")
  void createOrderRefund_payAtLabOrigin_setsAwaitingManual() {
    Payment origin = createSamplePayment(10L, "PL12345678", 250_000L, PaymentStatus.SUCCEEDED);
    origin.setMethod(PaymentMethod.PAY_AT_LAB);
    when(paymentRepository.findByServiceOrderId(1L)).thenReturn(List.of(origin));
    when(paymentRepository.findByServiceOrderIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(origin));
    when(paymentRepository.save(any(Payment.class))).thenAnswer(i -> i.getArgument(0));

    service.createOrderRefund(1L, 50_000L, "hoan tien mat");

    ArgumentCaptor<Payment> captor = ArgumentCaptor.forClass(Payment.class);
    verify(paymentRepository).save(captor.capture());
    assertThat(captor.getValue().getStatus()).isEqualTo(PaymentStatus.AWAITING_MANUAL);
    verify(paymentGatewayClient, never()).refund(anyString(), any(), anyLong(), anyString());
  }

  @Test
  @DisplayName("Func03-UTCID09 createOrderRefund non-positive amount throws PAYMENT_INVALID_STATE")
  void createOrderRefund_zeroOrNegativeAmount_throws() {
    assertThatThrownBy(() -> service.createOrderRefund(1L, 0L, "huy don"))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.PAYMENT_INVALID_STATE));
    verify(paymentRepository, never()).save(any());
  }

  @Test
  @DisplayName("Wave OTP-2 AUD-02: IPN 00/00 muộn cho ORDER_PAYMENT EXPIRED tạo 1 ORDER_REFUND AWAITING_MANUAL, audit, báo Admin")
  void lateSuccessIpnOnExpiredOrderPayment_queuesSingleManualRefundAndNotifiesAdmin() {
    Payment expiredOrderPayment =
        createSamplePayment(55L, "TXN_LATE_ORD", 220_000L, PaymentStatus.EXPIRED);
    Map<String, String> params = new HashMap<>();
    params.put("vnp_TxnRef", "TXN_LATE_ORD");
    params.put("vnp_Amount", "22000000");
    params.put("vnp_ResponseCode", "00");
    params.put("vnp_TransactionStatus", "00");
    params.put("vnp_TransactionNo", "14999999");
    params.put("vnp_SecureHash", "deadbeefsecret");

    when(paymentGatewayClient.provider()).thenReturn("VNPAY");
    when(paymentGatewayClient.verifySignature(params)).thenReturn(true);
    when(paymentRepository.findByTransactionCodeForUpdate("TXN_LATE_ORD"))
        .thenReturn(Optional.of(expiredOrderPayment));
    when(paymentRepository.existsByRefundedPaymentIdAndPurpose(55L, PaymentPurpose.ORDER_REFUND))
        .thenReturn(false);
    when(paymentRepository.save(any(Payment.class)))
        .thenAnswer(
            inv -> {
              Payment p = inv.getArgument(0);
              ReflectionTestUtils.setField(p, "id", 550L);
              return p;
            });
    when(jdbcTemplate.queryForList(
            anyString(), eq(Map.of()), eq(Long.class)))
        .thenReturn(List.of(999L));

    VnPayIpnResponse resp = service.processVnPayIpn(params);

    assertThat(resp.rspCode()).isEqualTo("02");
    ArgumentCaptor<Payment> refundCaptor = ArgumentCaptor.forClass(Payment.class);
    verify(paymentRepository).save(refundCaptor.capture());
    Payment refund = refundCaptor.getValue();
    assertThat(refund.getPurpose()).isEqualTo(PaymentPurpose.ORDER_REFUND);
    assertThat(refund.getDirection()).isEqualTo(PaymentDirection.OUT);
    assertThat(refund.getMethod()).isEqualTo(PaymentMethod.VNPAY);
    assertThat(refund.getStatus()).isEqualTo(PaymentStatus.AWAITING_MANUAL);
    assertThat(refund.getAmountVnd()).isEqualTo(220_000L);
    assertThat(refund.getRefundedPaymentId()).isEqualTo(55L);

    ArgumentCaptor<PaymentGatewayEvent> eventCaptor =
        ArgumentCaptor.forClass(PaymentGatewayEvent.class);
    verify(paymentGatewayEventRepository).save(eventCaptor.capture());
    assertThat(eventCaptor.getValue().getRawPayload())
        .contains("\"vnp_SecureHash\": \"<REDACTED>\"")
        .doesNotContain("deadbeefsecret");

    verify(auditLogService)
        .recordSuccess(argThat(e -> e.action() == AuditAction.PAYMENT_LATE_IPN_REFUND_QUEUED));
    verify(eventPublisher, never()).publishEvent(any(PaymentSucceededEvent.class));
    ArgumentCaptor<Object> publishedEvents = ArgumentCaptor.forClass(Object.class);
    verify(eventPublisher, org.mockito.Mockito.atLeastOnce())
        .publishEvent(publishedEvents.capture());
    assertThat(publishedEvents.getAllValues())
        .anySatisfy(
            ev -> {
              assertThat(ev).isInstanceOf(NotificationEvent.class);
              assertThat(((NotificationEvent) ev).accountId()).isEqualTo(999L);
            });
  }

  @Test
  @DisplayName("Wave OTP-2 AUD-02: IPN 00/00 muộn cho SALE_PAYMENT EXPIRED là idempotent khi gửi lại")
  void lateSuccessIpnOnExpiredSalePayment_duplicateRetryCreatesZeroExtraRefunds() {
    Payment expiredSalePayment = new Payment();
    ReflectionTestUtils.setField(expiredSalePayment, "id", 66L);
    expiredSalePayment.setTransactionCode("TXN_LATE_SALE");
    expiredSalePayment.setPurpose(PaymentPurpose.SALE_PAYMENT);
    expiredSalePayment.setDirection(PaymentDirection.IN);
    expiredSalePayment.setMethod(PaymentMethod.VNPAY);
    expiredSalePayment.setStatus(PaymentStatus.EXPIRED);
    expiredSalePayment.setAmountVnd(3_000_000L);
    expiredSalePayment.setConsignmentSaleId(88L);
    expiredSalePayment.setCounterpartyAccountId(100L);

    Map<String, String> params = new HashMap<>();
    params.put("vnp_TxnRef", "TXN_LATE_SALE");
    params.put("vnp_Amount", "300000000");
    params.put("vnp_ResponseCode", "00");
    params.put("vnp_TransactionStatus", "00");
    params.put("vnp_TransactionNo", "14999998");
    params.put("vnp_SecureHash", "topsecrethash");

    when(paymentGatewayClient.provider()).thenReturn("VNPAY");
    when(paymentGatewayClient.verifySignature(params)).thenReturn(true);
    when(paymentRepository.findByTransactionCodeForUpdate("TXN_LATE_SALE"))
        .thenReturn(Optional.of(expiredSalePayment));
    when(paymentRepository.existsByRefundedPaymentIdAndPurpose(66L, PaymentPurpose.SALE_REFUND))
        .thenReturn(false, true);
    when(paymentRepository.save(any(Payment.class)))
        .thenAnswer(
            inv -> {
              Payment p = inv.getArgument(0);
              ReflectionTestUtils.setField(p, "id", 660L);
              return p;
            });
    when(jdbcTemplate.queryForList(anyString(), eq(Map.of()), eq(Long.class)))
        .thenReturn(List.of(999L));

    service.processVnPayIpn(params);
    service.processVnPayIpn(params);

    verify(paymentRepository).save(any(Payment.class));
    verify(eventPublisher, never()).publishEvent(any(PaymentSucceededEvent.class));
  }

  @Test
  @DisplayName("Wave OTP-2 AUD-07: recreateOrderPaymentLink từ chối đơn hàng đang SUSPENDED (409)")
  void recreateOrderPaymentLink_rejectsSuspendedOrder() {
    Payment expired = createSamplePayment(70L, "TXN_EXP", 220_000L, PaymentStatus.EXPIRED);
    when(paymentRepository.findByServiceOrderIdOrderByCreatedAtDesc(1L))
        .thenReturn(List.of(expired));
    when(jdbcTemplate.queryForList(
            anyString(), eq(Map.of("orderId", 1L)), eq(String.class)))
        .thenReturn(List.of("SUSPENDED"));

    assertThatThrownBy(() -> service.recreateOrderPaymentLink(1L, photographerAuth, "127.0.0.1"))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.PAYMENT_INVALID_STATE));
    verify(paymentRepository, never()).save(any());
  }

  @Test
  @DisplayName("Wave OTP-2 AUD-07: expireStalePendingPayments cô lập lỗi từng bản ghi trong batch")
  void expireStalePendingPayments_isolatesPerRecordFailures() {
    Payment second = createSamplePayment(2L, "TXN_OK", 100_000L, PaymentStatus.PENDING);
    second.setPaymentUrlExpiresAt(FIXED_NOW.minusSeconds(60));

    when(paymentRepository.findStalePendingIds(
            eq(PaymentStatus.PENDING),
            eq(PaymentDirection.IN),
            any(),
            eq(FIXED_NOW)))
        .thenReturn(List.of(1L, 2L));
    when(paymentRepository.findByIdForUpdate(1L)).thenThrow(new RuntimeException("Lock timeout"));
    when(paymentRepository.findByIdForUpdate(2L)).thenReturn(Optional.of(second));
    when(paymentRepository.save(second)).thenReturn(second);

    int expired = service.expireStalePendingPayments();

    assertThat(expired).isEqualTo(1);
    assertThat(second.getStatus()).isEqualTo(PaymentStatus.EXPIRED);
  }

  @Test
  @DisplayName("B1-01 createOrderRefund PAY_AT_LAB sets recordedByAccountId from CurrentAccount")
  void createOrderRefund_payAtLab_setsRecordedByFromCurrentAccount() {
    Payment origin = createSamplePayment(10L, "PL12345678", 250_000L, PaymentStatus.SUCCEEDED);
    origin.setMethod(PaymentMethod.PAY_AT_LAB);
    origin.setRecordedByAccountId(55L);
    when(paymentRepository.findByServiceOrderId(1L)).thenReturn(List.of(origin));
    when(paymentRepository.findByServiceOrderIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(origin));
    when(paymentRepository.save(any(Payment.class))).thenAnswer(i -> i.getArgument(0));

    SecurityContextHolder.getContext()
        .setAuthentication(new UsernamePasswordAuthenticationToken(adminAuth, null, List.of()));
    try {
      service.createOrderRefund(1L, 50_000L, "hoan khieu nai");
    } finally {
      SecurityContextHolder.clearContext();
    }

    ArgumentCaptor<Payment> captor = ArgumentCaptor.forClass(Payment.class);
    verify(paymentRepository).save(captor.capture());
    assertThat(captor.getValue().getStatus()).isEqualTo(PaymentStatus.AWAITING_MANUAL);
    assertThat(captor.getValue().getMethod()).isEqualTo(PaymentMethod.PAY_AT_LAB);
    assertThat(captor.getValue().getRecordedByAccountId()).isEqualTo(adminAuth.id());
    verify(paymentGatewayClient, never()).refund(anyString(), any(), anyLong(), anyString());
  }

  @Test
  @DisplayName(
      "B1-02 createOrderRefund BANK_TRANSFER falls back to origin recordedByAccountId when no auth")
  void createOrderRefund_bankTransfer_fallsBackToOriginRecorder() {
    Payment origin = createSamplePayment(11L, "BT12345678", 300_000L, PaymentStatus.SUCCEEDED);
    origin.setMethod(PaymentMethod.BANK_TRANSFER);
    origin.setRecordedByAccountId(77L);
    when(paymentRepository.findByServiceOrderId(1L)).thenReturn(List.of(origin));
    when(paymentRepository.findByServiceOrderIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(origin));
    when(paymentRepository.save(any(Payment.class))).thenAnswer(i -> i.getArgument(0));

    SecurityContextHolder.clearContext();
    service.createOrderRefund(1L, 100_000L, "hoan chuyen khoan");

    ArgumentCaptor<Payment> captor = ArgumentCaptor.forClass(Payment.class);
    verify(paymentRepository).save(captor.capture());
    assertThat(captor.getValue().getStatus()).isEqualTo(PaymentStatus.AWAITING_MANUAL);
    assertThat(captor.getValue().getMethod()).isEqualTo(PaymentMethod.BANK_TRANSFER);
    assertThat(captor.getValue().getRecordedByAccountId()).isEqualTo(77L);
    verify(paymentGatewayClient, never()).refund(anyString(), any(), anyLong(), anyString());
  }

  @Test
  @DisplayName("B1-03 createSaleRefund PAY_AT_LAB and BANK_TRANSFER set recordedByAccountId")
  void createSaleRefund_nonVnpay_setsRecordedByAndAwaitingManual() {
    Payment origin = createSamplePayment(20L, "SP12345678", 1_500_000L, PaymentStatus.SUCCEEDED);
    origin.setPurpose(PaymentPurpose.SALE_PAYMENT);
    origin.setServiceOrderId(null);
    origin.setConsignmentSaleId(42L);
    origin.setMethod(PaymentMethod.PAY_AT_LAB);
    origin.setRecordedByAccountId(88L);
    when(paymentRepository.findByConsignmentSaleId(42L)).thenReturn(List.of(origin));
    when(paymentRepository.save(any(Payment.class))).thenAnswer(i -> i.getArgument(0));

    SecurityContextHolder.getContext()
        .setAuthentication(new UsernamePasswordAuthenticationToken(adminAuth, null, List.of()));
    try {
      service.createSaleRefund(42L, 1_500_000L, "hoan tra hang ky gui");
    } finally {
      SecurityContextHolder.clearContext();
    }

    ArgumentCaptor<Payment> captor = ArgumentCaptor.forClass(Payment.class);
    verify(paymentRepository).save(captor.capture());
    assertThat(captor.getValue().getStatus()).isEqualTo(PaymentStatus.AWAITING_MANUAL);
    assertThat(captor.getValue().getMethod()).isEqualTo(PaymentMethod.PAY_AT_LAB);
    assertThat(captor.getValue().getRecordedByAccountId()).isEqualTo(adminAuth.id());
    verify(paymentGatewayClient, never()).refund(anyString(), any(), anyLong(), anyString());
  }

  // -------------------------------------------------------------------------
  // Helper methods
  // -------------------------------------------------------------------------

  private Payment createSamplePayment(Long id, String txnRef, Long amount, PaymentStatus status) {
    Payment payment = new Payment();
    ReflectionTestUtils.setField(payment, "id", id);
    payment.setTransactionCode(txnRef);
    payment.setPurpose(PaymentPurpose.ORDER_PAYMENT);
    payment.setDirection(PaymentDirection.IN);
    payment.setMethod(PaymentMethod.VNPAY);
    payment.setStatus(status);
    payment.setAmountVnd(amount);
    payment.setServiceOrderId(1L);
    payment.setCounterpartyAccountId(100L);
    return payment;
  }
}
