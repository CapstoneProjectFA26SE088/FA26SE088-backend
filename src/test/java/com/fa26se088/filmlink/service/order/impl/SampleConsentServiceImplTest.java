package com.fa26se088.filmlink.service.order.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.dto.lab.response.OrderingFilmLabResponse;
import com.fa26se088.filmlink.dto.order.request.UpdateSampleConsentsRequest;
import com.fa26se088.filmlink.entity.order.FilmRoll;
import com.fa26se088.filmlink.entity.order.ServiceOrder;
import com.fa26se088.filmlink.entity.order.enums.FilmRollStatus;
import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.repository.order.FilmRollRepository;
import com.fa26se088.filmlink.repository.order.ServiceOrderRepository;
import com.fa26se088.filmlink.service.archive.ArchiveService;
import com.fa26se088.filmlink.service.archive.ScanUsageConsentService;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.LongStream;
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

/**
 * UC74, BR-66: cấp / thu hồi quyền dùng ảnh scan làm ảnh mẫu ({@link
 * SampleConsentServiceImpl#updateConsents}). Report 5: Func127. Mọi dependency là mock.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SampleConsentServiceImplTest {

  private static final long PHOTOGRAPHER_ID = 10L;
  private static final long OTHER_USER_ID = 20L;
  private static final long OWNER_ID = 30L;
  private static final long LAB_ID = 7L;
  private static final long ORDER_A = 112L;
  private static final long ORDER_B = 118L;

  @Mock private FilmRollRepository filmRollRepository;
  @Mock private ServiceOrderRepository serviceOrderRepository;
  @Mock private ArchiveService archiveService;
  @Mock private ScanUsageConsentService scanUsageConsentService;
  @Mock private FilmLabService filmLabService;
  @Mock private ApplicationEventPublisher eventPublisher;

  private SampleConsentServiceImpl service;

  /** Khung → cuộn; mỗi đơn có một cuộn cùng id với đơn. */
  private final Map<Long, Long> rollByFrame = new HashMap<>();

  private final Map<Long, FilmRoll> rolls = new HashMap<>();
  private final Map<Long, ServiceOrder> orders = new HashMap<>();

  @BeforeEach
  void setUp() {
    service =
        new SampleConsentServiceImpl(
            filmRollRepository,
            serviceOrderRepository,
            archiveService,
            scanUsageConsentService,
            filmLabService,
            eventPublisher);
    when(scanUsageConsentService.lockCurrentFrames(anyCollection())).thenReturn(rollByFrame);
    when(filmRollRepository.findAllById(any())).thenAnswer(inv -> pick(rolls, inv.getArgument(0)));
    when(serviceOrderRepository.findAllById(any()))
        .thenAnswer(inv -> pick(orders, inv.getArgument(0)));
    when(scanUsageConsentService.grant(anyLong(), anyLong(), anyCollection()))
        .thenAnswer(inv -> inv.<Collection<Long>>getArgument(2).size());
    when(filmLabService.getLabForOrdering(LAB_ID))
        .thenReturn(new OrderingFilmLabResponse(LAB_ID, OWNER_ID, "Lab Phim Sài Gòn", true));
  }

  @Test
  @DisplayName("Func127-UTCID01 updateConsents grants 2 frames and notifies the lab owner once")
  void updateConsents_grantTwoFrames_notifiesLabOnce() {
    givenOrder(ORDER_A, ServiceOrderStatus.DELIVERED, 901L, 902L);

    update(List.of(901L, 902L), List.of());

    verify(scanUsageConsentService).grant(LAB_ID, PHOTOGRAPHER_ID, List.of(901L, 902L));
    assertThat(notifications()).hasSize(1);
    assertThat(notifications().getFirst().accountId()).isEqualTo(OWNER_ID);
    assertThat(notifications().getFirst().body()).contains("2 khung ảnh", "SO261223112");
  }

  @Test
  @DisplayName("Func127-UTCID02 updateConsents revokes a frame of a closed order silently")
  void updateConsents_revoke_doesNotNotify() {
    givenOrder(ORDER_A, ServiceOrderStatus.CLOSED, 901L);

    update(List.of(), List.of(901L));

    verify(scanUsageConsentService).revoke(List.of(901L));
    verify(scanUsageConsentService, never()).grant(anyLong(), anyLong(), any());
    assertThat(notifications()).isEmpty();
  }

  @Test
  @DisplayName("Func127-UTCID03 updateConsents of frames in 2 orders notifies once per order")
  void updateConsents_twoOrders_notifiesPerOrder() {
    givenOrder(ORDER_A, ServiceOrderStatus.DELIVERED, 901L);
    givenOrder(ORDER_B, ServiceOrderStatus.CLOSED, 911L);

    update(List.of(901L, 911L), List.of());

    verify(scanUsageConsentService).grant(LAB_ID, PHOTOGRAPHER_ID, List.of(901L));
    verify(scanUsageConsentService).grant(LAB_ID, PHOTOGRAPHER_ID, List.of(911L));
    assertThat(notifications()).hasSize(2);
  }

  @Test
  @DisplayName("Func127-UTCID04 updateConsents with 50 frames, the maximum, is allowed")
  void updateConsents_fiftyFrames_isAllowed() {
    List<Long> frames = frames(50);
    givenOrder(ORDER_A, ServiceOrderStatus.DELIVERED, frames.toArray(Long[]::new));

    update(frames, List.of());

    verify(scanUsageConsentService).grant(LAB_ID, PHOTOGRAPHER_ID, frames);
  }

  @Test
  @DisplayName("Func127-UTCID05 updateConsents of an already granted frame does not notify again")
  void updateConsents_alreadyGranted_doesNotNotify() {
    givenOrder(ORDER_A, ServiceOrderStatus.DELIVERED, 901L);
    when(scanUsageConsentService.grant(anyLong(), anyLong(), anyCollection())).thenReturn(0);

    update(List.of(901L), List.of());

    assertThat(notifications()).isEmpty();
  }

  @Test
  @DisplayName("Func127-UTCID06 updateConsents can revoke a consent while the order is suspended")
  void updateConsents_revokeWhileSuspended_isAllowed() {
    givenOrder(ORDER_A, ServiceOrderStatus.SUSPENDED, 901L);
    when(scanUsageConsentService.getConsentedFrameIds(List.of(901L))).thenReturn(Set.of(901L));

    update(List.of(), List.of(901L));

    verify(scanUsageConsentService).revoke(List.of(901L));
  }

  @Test
  @DisplayName("Func127-UTCID07 updateConsents without any frame is VALIDATION_ERROR")
  void updateConsents_noFrames_isInvalid() {
    assertRefused(List.of(), List.of(), ErrorCode.VALIDATION_ERROR);
  }

  @Test
  @DisplayName("Func127-UTCID08 updateConsents with 51 frames in total is VALIDATION_ERROR")
  void updateConsents_fiftyOneFrames_isInvalid() {
    assertRefused(frames(50), List.of(951L), ErrorCode.VALIDATION_ERROR);
  }

  @Test
  @DisplayName("Func127-UTCID09 updateConsents with a frame in both lists is VALIDATION_ERROR")
  void updateConsents_frameInBothLists_isInvalid() {
    assertRefused(List.of(901L, 902L), List.of(902L), ErrorCode.VALIDATION_ERROR);
  }

  @Test
  @DisplayName("Func127-UTCID10 updateConsents on another photographer's frame is 404")
  void updateConsents_frameOfOtherPhotographer_isNotFound() {
    givenOrder(ORDER_A, ServiceOrderStatus.DELIVERED, 901L);
    orders.get(ORDER_A).setPhotographerAccountId(OTHER_USER_ID);

    assertRefused(List.of(901L), List.of(), ErrorCode.ARCHIVE_ROLL_NOT_FOUND);
  }

  @Test
  @DisplayName("Func127-UTCID11 updateConsents on a frame that does not exist is 404")
  void updateConsents_unknownFrame_isNotFound() {
    givenOrder(ORDER_A, ServiceOrderStatus.DELIVERED, 901L);

    assertRefused(List.of(901L, 999L), List.of(), ErrorCode.ARCHIVE_ROLL_NOT_FOUND);
  }

  @Test
  @DisplayName("Func127-UTCID12 updateConsents before the film is returned is not allowed")
  void updateConsents_orderNotDelivered_isNotAllowed() {
    givenOrder(ORDER_A, ServiceOrderStatus.DELIVERED, 901L);
    givenOrder(ORDER_B, ServiceOrderStatus.READY_FOR_HANDOVER, 911L);

    BusinessException error =
        assertRefused(List.of(901L, 911L), List.of(), ErrorCode.SCAN_CONSENT_NOT_ALLOWED);

    assertThat(error.getProperties()).containsEntry("scanFileIds", List.of(911L));
  }

  // --- helpers ---

  private void update(List<Long> grant, List<Long> revoke) {
    service.updateConsents(PHOTOGRAPHER_ID, new UpdateSampleConsentsRequest(grant, revoke));
  }

  /** Lỗi đúng mã, không cấp, không thu hồi, không báo ai. */
  private BusinessException assertRefused(
      List<Long> grant, List<Long> revoke, ErrorCode expected) {
    BusinessException[] caught = new BusinessException[1];
    assertThatThrownBy(() -> update(grant, revoke))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> {
              assertThat(ex.getErrorCode()).isEqualTo(expected);
              caught[0] = ex;
            });
    verify(scanUsageConsentService, never()).grant(anyLong(), anyLong(), any());
    verify(scanUsageConsentService, never()).revoke(any());
    verifyNoInteractions(eventPublisher);
    return caught[0];
  }

  private List<NotificationEvent> notifications() {
    ArgumentCaptor<Object> events = ArgumentCaptor.forClass(Object.class);
    verify(eventPublisher, atLeast(0)).publishEvent(events.capture());
    return events.getAllValues().stream().map(NotificationEvent.class::cast).toList();
  }

  private void givenOrder(long orderId, ServiceOrderStatus status, Long... frameIds) {
    ServiceOrder order = new ServiceOrder();
    ReflectionTestUtils.setField(order, "id", orderId);
    order.setOrderCode("SO261223" + orderId);
    order.setPhotographerAccountId(PHOTOGRAPHER_ID);
    order.setFilmLabId(LAB_ID);
    order.setStatus(status);
    orders.put(orderId, order);

    FilmRoll roll = new FilmRoll();
    ReflectionTestUtils.setField(roll, "id", orderId);
    roll.setServiceOrderId(orderId);
    roll.setStatus(FilmRollStatus.RECEIVED);
    rolls.put(orderId, roll);
    for (Long frameId : frameIds) {
      rollByFrame.put(frameId, orderId);
    }
  }

  private static List<Long> frames(int count) {
    return LongStream.rangeClosed(901, 900 + count).boxed().toList();
  }

  private static <T> List<T> pick(Map<Long, T> source, Iterable<Long> ids) {
    List<T> found = new ArrayList<>();
    ids.forEach(
        id -> {
          if (source.containsKey(id)) {
            found.add(source.get(id));
          }
        });
    return found;
  }
}
