package com.fa26se088.filmlink.service.archive.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.dto.archive.request.ConfirmScanCopyDeletionsRequest;
import com.fa26se088.filmlink.dto.archive.response.ScanCopyDeletionResponse;
import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.entity.archive.ScanCopyDeletion;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.lab.FilmLab;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.repository.archive.ScanCopyDeletionRepository;
import com.fa26se088.filmlink.service.archive.impl.ScanCopyDeletionReader.DeletionRow;
import com.fa26se088.filmlink.service.archive.impl.ScanCopyDeletionReader.LabOrder;
import com.fa26se088.filmlink.service.archive.impl.ScanCopyDeletionServiceImpl.NotConfirmableOrder;
import com.fa26se088.filmlink.service.archive.impl.ScanCopyDeletionServiceImpl.NotConfirmableReason;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * UC75, BR-65, BR-25, BR-32: chủ lab xác nhận đã xoá bản sao scan ({@link
 * ScanCopyDeletionServiceImpl#confirm}). Report 5: Func116. Repository, reader, audit và event
 * publisher đều là mock.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ScanCopyDeletionServiceImplTest {

  private static final Instant NOW = Instant.parse("2026-12-23T03:00:00Z");
  private static final long OWNER_ID = 30L;
  private static final long LAB_ID = 7L;
  private static final long ORDER_A = 112L;
  private static final long ORDER_B = 118L;

  @Mock private ScanCopyDeletionRepository scanCopyDeletionRepository;
  @Mock private ScanCopyDeletionReader scanCopyDeletionReader;
  @Mock private LabAccessService labAccessService;
  @Mock private SystemParameterService systemParameterService;
  @Mock private AuditLogService auditLogService;
  @Mock private ApplicationEventPublisher eventPublisher;
  @Mock private TransactionTemplate transactionTemplate;

  private ScanCopyDeletionServiceImpl service;

  /** Dòng nghĩa vụ xoá theo đơn và đơn của lab theo id, trả từ mock. */
  private final List<ScanCopyDeletion> deletions = new ArrayList<>();

  private final Map<Long, LabOrder> labOrders = new HashMap<>();

  @BeforeEach
  void setUp() {
    service =
        new ScanCopyDeletionServiceImpl(
            scanCopyDeletionRepository,
            scanCopyDeletionReader,
            labAccessService,
            systemParameterService,
            auditLogService,
            eventPublisher,
            transactionTemplate,
            Clock.fixed(NOW, ZoneOffset.UTC));
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);
    when(scanCopyDeletionRepository.findByLabAndOrdersForUpdate(anyLong(), anyCollection()))
        .thenAnswer(
            inv -> {
              Collection<Long> ids = inv.getArgument(1);
              return deletions.stream().filter(d -> ids.contains(d.getServiceOrderId())).toList();
            });
    when(scanCopyDeletionReader.findLabOrders(anyLong(), anyCollection())).thenReturn(labOrders);
    when(scanCopyDeletionReader.findByOrders(anyCollection()))
        .thenAnswer(
            inv -> {
              Collection<Long> ids = inv.getArgument(0);
              return ids.stream().map(this::row).toList();
            });
  }

  @Test
  @DisplayName("Func116-UTCID01 confirm 2 overdue orders sets confirmedAt and writes 2 audits")
  void confirm_twoDueOrders_confirmsAndAudits() {
    ScanCopyDeletion a = givenDeletion(ORDER_A, NOW.minus(Duration.ofDays(3)), null);
    ScanCopyDeletion b = givenDeletion(ORDER_B, NOW.minus(Duration.ofDays(1)), null);

    List<ScanCopyDeletionResponse> result =
        service.confirm(
            OWNER_ID,
            new ConfirmScanCopyDeletionsRequest(List.of(ORDER_A, ORDER_B), "Đã xoá trên ổ cứng."));

    assertThat(List.of(a, b))
        .allSatisfy(
            deletion -> {
              assertThat(deletion.getConfirmedAt()).isEqualTo(NOW);
              assertThat(deletion.getConfirmedByAccountId()).isEqualTo(OWNER_ID);
            });
    verify(scanCopyDeletionRepository).saveAllAndFlush(anyCollection());
    ArgumentCaptor<AuditEntry> audits = ArgumentCaptor.forClass(AuditEntry.class);
    verify(auditLogService, times(2)).recordSuccess(audits.capture());
    assertThat(audits.getAllValues())
        .allSatisfy(
            entry -> {
              assertThat(entry.action()).isEqualTo(AuditAction.SCAN_COPY_DELETION_CONFIRMED);
              assertThat(entry.targetType()).isEqualTo(AuditTargetType.SERVICE_ORDER);
              assertThat(entry.reason()).isEqualTo("Đã xoá trên ổ cứng.");
              assertThat(entry.after()).containsEntry("filmLabId", LAB_ID);
            })
        .extracting(AuditEntry::targetId)
        .containsExactlyInAnyOrder(ORDER_A, ORDER_B);
    assertThat(result).extracting(ScanCopyDeletionResponse::orderId).containsExactly(ORDER_A, ORDER_B);
    verifyNoInteractions(eventPublisher);
  }

  @Test
  @DisplayName("Func116-UTCID02 confirm an order whose due time is exactly now is allowed")
  void confirm_dueExactlyNow_isAllowed() {
    ScanCopyDeletion a = givenDeletion(ORDER_A, NOW, null);

    service.confirm(OWNER_ID, new ConfirmScanCopyDeletionsRequest(List.of(ORDER_A), null));

    assertThat(a.getConfirmedAt()).isEqualTo(NOW);
    verify(auditLogService).recordSuccess(any(AuditEntry.class));
  }

  @Test
  @DisplayName("Func116-UTCID03 confirm with a repeated order id confirms and audits it once")
  void confirm_duplicateIds_countedOnce() {
    givenDeletion(ORDER_A, NOW.minus(Duration.ofDays(2)), null);

    List<ScanCopyDeletionResponse> result =
        service.confirm(
            OWNER_ID, new ConfirmScanCopyDeletionsRequest(List.of(ORDER_A, ORDER_A), null));

    verify(scanCopyDeletionRepository).findByLabAndOrdersForUpdate(LAB_ID, List.of(ORDER_A));
    verify(auditLogService, times(1)).recordSuccess(any(AuditEntry.class));
    assertThat(result).hasSize(1);
  }

  @Test
  @DisplayName("Func116-UTCID04 confirm an order of another lab is refused as NOT_FOUND")
  void confirm_orderOfOtherLab_isNotFound() {
    assertNotConfirmable(List.of(ORDER_A), new NotConfirmableOrder(ORDER_A, null, NotConfirmableReason.NOT_FOUND));
  }

  @Test
  @DisplayName("Func116-UTCID05 confirm 1 second before the due time is refused as NOT_DUE")
  void confirm_oneSecondBeforeDue_isNotDue() {
    givenDeletion(ORDER_A, NOW.plusSeconds(1), null);

    assertNotConfirmable(
        List.of(ORDER_A), new NotConfirmableOrder(ORDER_A, code(ORDER_A), NotConfirmableReason.NOT_DUE));
  }

  @Test
  @DisplayName("Func116-UTCID06 confirm an order without deletion obligation is NOT_DUE")
  void confirm_withoutObligation_isNotDue() {
    labOrders.put(ORDER_A, new LabOrder(code(ORDER_A), false));

    assertNotConfirmable(
        List.of(ORDER_A), new NotConfirmableOrder(ORDER_A, code(ORDER_A), NotConfirmableReason.NOT_DUE));
  }

  @Test
  @DisplayName("Func116-UTCID07 confirm an already confirmed order is ALREADY_CONFIRMED")
  void confirm_alreadyConfirmed_isRefused() {
    givenDeletion(ORDER_A, NOW.minus(Duration.ofDays(5)), NOW.minus(Duration.ofDays(1)));

    assertNotConfirmable(
        List.of(ORDER_A),
        new NotConfirmableOrder(ORDER_A, code(ORDER_A), NotConfirmableReason.ALREADY_CONFIRMED));
  }

  @Test
  @DisplayName("Func116-UTCID08 confirm an order with an open complaint is OPEN_COMPLAINT")
  void confirm_openComplaint_isRefused() {
    givenDeletion(ORDER_A, NOW.minus(Duration.ofDays(5)), null);
    labOrders.put(ORDER_A, new LabOrder(code(ORDER_A), true));

    assertNotConfirmable(
        List.of(ORDER_A),
        new NotConfirmableOrder(ORDER_A, code(ORDER_A), NotConfirmableReason.OPEN_COMPLAINT));
  }

  @Test
  @DisplayName("Func116-UTCID09 confirm a batch with 1 invalid order confirms none of them")
  void confirm_mixedBatch_confirmsNothing() {
    ScanCopyDeletion valid = givenDeletion(ORDER_A, NOW.minus(Duration.ofDays(2)), null);
    givenDeletion(ORDER_B, NOW.plus(Duration.ofDays(2)), null);

    assertNotConfirmable(
        List.of(ORDER_A, ORDER_B),
        new NotConfirmableOrder(ORDER_B, code(ORDER_B), NotConfirmableReason.NOT_DUE));
    assertThat(valid.getConfirmedAt()).isNull();
    assertThat(valid.getConfirmedByAccountId()).isNull();
  }

  @Test
  @DisplayName("Func116-UTCID10 confirm by an account that owns no lab is LAB_NOT_FOUND")
  void confirm_callerWithoutLab_isLabNotFound() {
    when(labAccessService.requireOwnedLab(99L))
        .thenThrow(new BusinessException(ErrorCode.LAB_NOT_FOUND, "Không tìm thấy Film Lab."));

    assertThatThrownBy(
            () ->
                service.confirm(99L, new ConfirmScanCopyDeletionsRequest(List.of(ORDER_A), null)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.LAB_NOT_FOUND));
    verifyNoInteractions(scanCopyDeletionRepository, scanCopyDeletionReader, auditLogService);
  }

  @Test
  @DisplayName("Func116-UTCID11 confirm with a blank note writes the audit without a reason")
  void confirm_blankNote_auditHasNoReason() {
    givenDeletion(ORDER_A, NOW.minus(Duration.ofDays(1)), null);

    service.confirm(OWNER_ID, new ConfirmScanCopyDeletionsRequest(List.of(ORDER_A), "   "));

    ArgumentCaptor<AuditEntry> audit = ArgumentCaptor.forClass(AuditEntry.class);
    verify(auditLogService).recordSuccess(audit.capture());
    assertThat(audit.getValue().reason()).isNull();
  }

  // --- helpers ---

  /** Gọi confirm, kiểm lỗi 409 liệt kê đúng đơn sai, và không ghi gì. */
  private void assertNotConfirmable(List<Long> orderIds, NotConfirmableOrder expected) {
    assertThatThrownBy(
            () -> service.confirm(OWNER_ID, new ConfirmScanCopyDeletionsRequest(orderIds, null)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> {
              assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.SCAN_DELETION_NOT_CONFIRMABLE);
              assertThat(ex.getProperties()).containsEntry("orders", List.of(expected));
            });
    verify(scanCopyDeletionRepository, never()).saveAllAndFlush(any());
    verify(auditLogService, never()).recordSuccess(any());
  }

  /** Đơn của lab mình, không có khiếu nại mở, có nghĩa vụ xoá hạn {@code dueAt}. */
  private ScanCopyDeletion givenDeletion(long orderId, Instant dueAt, Instant confirmedAt) {
    ScanCopyDeletion deletion = new ScanCopyDeletion();
    ReflectionTestUtils.setField(deletion, "id", orderId + 1000);
    deletion.setServiceOrderId(orderId);
    deletion.setFilmLabId(LAB_ID);
    deletion.setDueAt(dueAt);
    deletion.setConfirmedAt(confirmedAt);
    deletions.add(deletion);
    labOrders.put(orderId, new LabOrder(code(orderId), false));
    return deletion;
  }

  private DeletionRow row(Long orderId) {
    return new DeletionRow(
        orderId,
        code(orderId),
        LAB_ID,
        "Lab Phim Sài Gòn",
        NOW.minus(Duration.ofDays(40)),
        NOW.minus(Duration.ofDays(1)),
        1,
        NOW,
        0,
        false);
  }

  private static String code(long orderId) {
    return "SO2612" + orderId;
  }
}
