package com.fa26se088.filmlink.service.moderation.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.dto.moderation.request.ResolveComplaintRequest;
import com.fa26se088.filmlink.dto.moderation.request.SubmitComplaintRequest;
import com.fa26se088.filmlink.dto.moderation.response.ComplaintDetailResponse;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.entity.moderation.Complaint;
import com.fa26se088.filmlink.entity.moderation.enums.ComplaintConclusion;
import com.fa26se088.filmlink.entity.moderation.enums.ComplaintStatus;
import com.fa26se088.filmlink.entity.moderation.enums.ComplaintType;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.repository.moderation.ComplaintEvidenceFileRepository;
import com.fa26se088.filmlink.repository.moderation.ComplaintRepository;
import com.fa26se088.filmlink.repository.moderation.ComplaintStatementRepository;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import com.fa26se088.filmlink.service.moderation.impl.ComplaintEvidenceReader.OrderContext;
import com.fa26se088.filmlink.service.payment.CommissionService;
import com.fa26se088.filmlink.service.payment.PaymentService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

@ExtendWith(MockitoExtension.class)
class ComplaintServiceImplTest {

  private static final Instant FIXED_NOW = Instant.parse("2026-12-24T10:00:00Z");

  @Mock private ComplaintRepository complaintRepository;
  @Mock private ComplaintStatementRepository statementRepository;
  @Mock private ComplaintEvidenceFileRepository evidenceFileRepository;
  @Mock private ComplaintEvidenceReader evidenceReader;
  @Mock private SystemParameterService systemParameterService;
  @Mock private PaymentService paymentService;
  @Mock private CommissionService commissionService;
  @Mock private StorageClient storageClient;
  @Mock private AuditLogService auditLogService;
  @Mock private ApplicationEventPublisher eventPublisher;
  @Mock private PlatformTransactionManager transactionManager;

  private ComplaintServiceImpl service;

  @BeforeEach
  void setUp() {
    service =
        new ComplaintServiceImpl(
            complaintRepository,
            statementRepository,
            evidenceFileRepository,
            evidenceReader,
            systemParameterService,
            paymentService,
            commissionService,
            storageClient,
            auditLogService,
            eventPublisher,
            transactionManager,
            Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
  }

  @Test
  @DisplayName("P03-01 submitOrderComplaint từ chối COMMISSION_STATEMENT với 400 VALIDATION_ERROR")
  void submitOrderComplaint_disallowedType_throws400() {
    assertThatThrownBy(
            () ->
                service.submitOrderComplaint(
                    10L,
                    new SubmitComplaintRequest(
                        100L,
                        ComplaintType.COMMISSION_STATEMENT,
                        "Mô tả khiếu nại đủ dài trên hai mươi ký tự hợp lệ."),
                    List.of()))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.VALIDATION_ERROR);
  }

  @Test
  @DisplayName("P03-02 submitOrderComplaint file 11MB trả 400 COMPLAINT_EVIDENCE_INVALID trước khi gọi StorageClient")
  void submitOrderComplaint_oversizedFile11Mb_throws400BeforeStorage() {
    byte[] oversized = new byte[11 * 1024 * 1024];
    oversized[0] = '%';
    oversized[1] = 'P';
    oversized[2] = 'D';
    oversized[3] = 'F';
    oversized[4] = '-';
    MockMultipartFile file =
        new MockMultipartFile("evidence", "big.pdf", "application/pdf", oversized);

    assertThatThrownBy(
            () ->
                service.submitOrderComplaint(
                    10L,
                    new SubmitComplaintRequest(
                        100L,
                        ComplaintType.DAMAGED_FILM,
                        "Cuộn phim bị trầy nặng sau khi nhận lại từ lab."),
                    List.of(file)))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.COMPLAINT_EVIDENCE_INVALID);

    verify(storageClient, never()).upload(any(), any(), any(), any(Long.class));
  }

  @Test
  @DisplayName("P03-03 submitOrderComplaint quá 30 ngày sau CLOSED trả 422 COMPLAINT_WINDOW_EXPIRED")
  void submitOrderComplaint_after30DaysClosed_throws422() {
    OrderContext closedOrder =
        new OrderContext(
            100L,
            "SO261101ABCDEF",
            "CLOSED",
            "ONLINE",
            FIXED_NOW.minus(Duration.ofDays(31)),
            10L,
            50L,
            "Lab A",
            20L);
    when(evidenceReader.findOrderContext(100L)).thenReturn(Optional.of(closedOrder));
    when(systemParameterService.getInteger(SystemParameterKey.COMPLAINT_WINDOW_DAYS))
        .thenReturn(30);

    assertThatThrownBy(
            () ->
                service.submitOrderComplaint(
                    10L,
                    new SubmitComplaintRequest(
                        100L,
                        ComplaintType.SCAN_QUALITY,
                        "Chất lượng scan không đạt yêu cầu đã cam kết."),
                    List.of()))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.COMPLAINT_WINDOW_EXPIRED);
  }

  @Test
  @DisplayName("P03-04 resolveComplaint DISMISSED lưu refundAmountVnd = NULL và từ chối refund > 0")
  void resolveComplaint_dismissedStoresNullRefund() {
    Complaint complaint = openComplaint(500L, 100L);
    when(complaintRepository.findByIdForUpdate(500L)).thenReturn(Optional.of(complaint));
    when(complaintRepository.saveAndFlush(any(Complaint.class)))
        .thenAnswer(inv -> inv.getArgument(0));
    when(statementRepository.findByComplaintIdOrderByCreatedAtAscIdAsc(500L)).thenReturn(List.of());
    when(evidenceFileRepository.findByComplaintIdOrderByCreatedAtAscIdAsc(500L))
        .thenReturn(List.of());
    when(evidenceReader.findOrderContext(100L)).thenReturn(Optional.empty());
    when(evidenceReader.findSaleContext(null)).thenReturn(Optional.empty());

    assertThatThrownBy(
            () ->
                service.resolveComplaint(
                    500L,
                    new ResolveComplaintRequest(
                        ComplaintConclusion.DISMISSED,
                        "Không đủ căn cứ xác nhận lỗi thuộc về Film Lab.",
                        10_000L,
                        false),
                    1L))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.VALIDATION_ERROR);

    ComplaintDetailResponse res =
        service.resolveComplaint(
            500L,
            new ResolveComplaintRequest(
                ComplaintConclusion.DISMISSED,
                "Không đủ căn cứ xác nhận lỗi thuộc về Film Lab.",
                0L,
                false),
            1L);

    assertThat(res.status()).isEqualTo(ComplaintStatus.RESOLVED);
    assertThat(res.refundAmountVnd()).isNull();
    verify(paymentService, never()).createOrderRefund(any(), any(Long.class), any());
  }

  @Test
  @DisplayName("P03-05 resolveComplaint hoàn tiền vượt số đã trả trả 422 COMPLAINT_REFUND_EXCEEDS_PAID")
  void resolveComplaint_refundExceedsPaid_throws422() {
    Complaint complaint = openComplaint(501L, 100L);
    when(complaintRepository.findByIdForUpdate(501L)).thenReturn(Optional.of(complaint));
    when(evidenceReader.calculateNetPaidForOrder(100L)).thenReturn(150_000L);

    assertThatThrownBy(
            () ->
                service.resolveComplaint(
                    501L,
                    new ResolveComplaintRequest(
                        ComplaintConclusion.FULLY_UPHELD,
                        "Chấp nhận khiếu nại hoàn lại toàn bộ chi phí đơn hàng.",
                        200_000L,
                        true),
                    1L))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.COMPLAINT_REFUND_EXCEEDS_PAID);
  }

  @Test
  @DisplayName("P03-06 resolveComplaint FULLY_UPHELD gọi createOrderRefund và waiveOrderCommissionForComplaint")
  void resolveComplaint_upheldCallsRefundAndWaiveCommission() {
    Complaint complaint = openComplaint(502L, 100L);
    when(complaintRepository.findByIdForUpdate(502L)).thenReturn(Optional.of(complaint));
    when(evidenceReader.calculateNetPaidForOrder(100L)).thenReturn(220_000L);
    when(complaintRepository.saveAndFlush(any(Complaint.class)))
        .thenAnswer(inv -> inv.getArgument(0));
    when(statementRepository.findByComplaintIdOrderByCreatedAtAscIdAsc(502L)).thenReturn(List.of());
    when(evidenceFileRepository.findByComplaintIdOrderByCreatedAtAscIdAsc(502L))
        .thenReturn(List.of());
    when(evidenceReader.findOrderContext(100L)).thenReturn(Optional.empty());
    when(evidenceReader.findSaleContext(null)).thenReturn(Optional.empty());

    ComplaintDetailResponse res =
        service.resolveComplaint(
            502L,
            new ResolveComplaintRequest(
                ComplaintConclusion.PARTIALLY_UPHELD,
                "Lỗi một phần do lab xử lý sai quy trình, hoàn 100k và miễn hoa hồng.",
                100_000L,
                true),
            1L);

    assertThat(res.status()).isEqualTo(ComplaintStatus.RESOLVED);
    assertThat(res.refundAmountVnd()).isEqualTo(100_000L);
    assertThat(res.commissionWaived()).isTrue();
    verify(paymentService).createOrderRefund(eq(100L), eq(100_000L), any());
    verify(commissionService).waiveOrderCommissionForComplaint(eq(100L), eq(502L), any());
  }

  private static Complaint openComplaint(Long id, Long orderId) {
    Complaint c = new Complaint();
    ReflectionTestUtils.setField(c, "id", id);
    c.setComplaintCode("CMP261224TEST" + id);
    c.setRaisedByAccountId(10L);
    c.setServiceOrderId(orderId);
    c.setComplaintType(ComplaintType.DAMAGED_FILM);
    c.setDescription("Mô tả khiếu nại đủ dài trên hai mươi ký tự.");
    c.setStatus(ComplaintStatus.OPEN);
    return c;
  }
}
