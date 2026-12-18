package com.fa26se088.filmlink.service.order.impl;

import com.fa26se088.filmlink.dto.lab.response.OrderingFilmLabResponse;
import com.fa26se088.filmlink.dto.order.request.UpdateSampleConsentsRequest;
import com.fa26se088.filmlink.dto.order.response.RollSampleConsentsResponse;
import com.fa26se088.filmlink.dto.order.response.UpdateSampleConsentsResponse;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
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
import com.fa26se088.filmlink.service.order.SampleConsentService;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class SampleConsentServiceImpl implements SampleConsentService {

  /** UC74: tổng số khung của hai danh sách trong một request. */
  static final int MAX_FRAMES = 50;

  private static final Set<ServiceOrderStatus> CONSENT_STATUSES =
      Set.of(ServiceOrderStatus.DELIVERED, ServiceOrderStatus.CLOSED);

  private final FilmRollRepository filmRollRepository;
  private final ServiceOrderRepository serviceOrderRepository;
  private final ArchiveService archiveService;
  private final ScanUsageConsentService scanUsageConsentService;
  private final FilmLabService filmLabService;
  private final ApplicationEventPublisher eventPublisher;

  /** UC74, CR-14: cuộn của người khác và cuộn không tồn tại trả cùng một 404. */
  @Override
  @Transactional(readOnly = true)
  public RollSampleConsentsResponse getRollConsents(
      Long photographerAccountId, Long archiveRollId) {
    Long filmRollId =
        archiveService
            .findFilmRollId(archiveRollId)
            .orElseThrow(SampleConsentServiceImpl::notFound);
    ServiceOrder order = ownedOrders(photographerAccountId, List.of(filmRollId)).get(filmRollId);
    if (order == null) {
      throw notFound();
    }
    if (!CONSENT_STATUSES.contains(order.getStatus())) {
      throw notAllowed(Map.of());
    }
    OrderingFilmLabResponse lab = filmLabService.getLabForOrdering(order.getFilmLabId());
    return new RollSampleConsentsResponse(
        archiveRollId,
        new RollSampleConsentsResponse.LabRefResponse(lab.id(), lab.labName()),
        scanUsageConsentService.getRollFrames(filmRollId));
  }

  /**
   * UC74, BR-66: kiểm mọi khung trước khi ghi. Đơn chưa {@code DELIVERED} / {@code CLOSED} → 409,
   * trừ khung đang có consent trong danh sách thu hồi: BR-66 cho thu hồi bất cứ lúc nào, kể cả khi
   * đơn bị tạm dừng sau khi giao. Consent cấp cho lab đã xử lý đơn; báo chủ lab mỗi đơn một thông
   * báo, chỉ khi có khung mới được cấp.
   */
  @Override
  @Transactional
  public UpdateSampleConsentsResponse updateConsents(
      Long photographerAccountId, UpdateSampleConsentsRequest request) {
    Set<Long> frameIds = validFrameIds(request);
    Map<Long, ServiceOrder> orderByFrame = ownedOrdersByFrame(photographerAccountId, frameIds);

    Set<Long> revocable = scanUsageConsentService.getConsentedFrameIds(request.revoke());
    List<Long> refused =
        frameIds.stream()
            .filter(id -> !CONSENT_STATUSES.contains(orderByFrame.get(id).getStatus()))
            .filter(id -> !revocable.contains(id))
            .toList();
    if (!refused.isEmpty()) {
      throw notAllowed(Map.of("scanFileIds", refused));
    }

    Map<Long, List<Long>> grantsByOrder =
        request.grant().stream()
            .distinct()
            .collect(Collectors.groupingBy(id -> orderByFrame.get(id).getId()));
    grantsByOrder.forEach(
        (orderId, ids) -> {
          ServiceOrder order = orderByFrame.get(ids.getFirst());
          int granted =
              scanUsageConsentService.grant(order.getFilmLabId(), photographerAccountId, ids);
          if (granted > 0) {
            notifyLab(order, granted);
          }
        });
    scanUsageConsentService.revoke(request.revoke());
    return new UpdateSampleConsentsResponse(scanUsageConsentService.getFrames(frameIds));
  }

  private static Set<Long> validFrameIds(UpdateSampleConsentsRequest request) {
    Set<Long> frameIds = new LinkedHashSet<>(request.grant());
    if (request.revoke().stream().anyMatch(frameIds::contains)) {
      throw BusinessException.ofField(
          ErrorCode.VALIDATION_ERROR,
          "revoke",
          "Một khung không được nằm trong cả hai danh sách cấp và thu hồi.");
    }
    frameIds.addAll(request.revoke());
    if (frameIds.isEmpty() || frameIds.size() > MAX_FRAMES) {
      throw BusinessException.ofField(
          ErrorCode.VALIDATION_ERROR,
          "grant",
          "Mỗi lần cập nhật từ 1 tới " + MAX_FRAMES + " khung.");
    }
    return frameIds;
  }

  /** Khoá các khung rồi tìm đơn của từng khung; thiếu khung nào → 404. */
  private Map<Long, ServiceOrder> ownedOrdersByFrame(
      Long photographerAccountId, Set<Long> frameIds) {
    Map<Long, Long> rollByFrame = scanUsageConsentService.lockCurrentFrames(frameIds);
    Map<Long, ServiceOrder> orderByRoll =
        ownedOrders(photographerAccountId, Set.copyOf(rollByFrame.values()));
    Map<Long, ServiceOrder> orderByFrame = new HashMap<>();
    for (Long frameId : frameIds) {
      ServiceOrder order = orderByRoll.get(rollByFrame.get(frameId));
      if (order == null) {
        throw notFound();
      }
      orderByFrame.put(frameId, order);
    }
    return orderByFrame;
  }

  /**
   * Đơn theo {@code film_roll_id}, chỉ với cuộn {@code RECEIVED} thuộc đơn của Photographer (cùng
   * điều kiện cuộn với Digital Film Archive, UC28).
   */
  private Map<Long, ServiceOrder> ownedOrders(
      Long photographerAccountId, Collection<Long> filmRollIds) {
    List<FilmRoll> rolls =
        filmRollRepository.findAllById(filmRollIds).stream()
            .filter(roll -> roll.getStatus() == FilmRollStatus.RECEIVED)
            .toList();
    Map<Long, ServiceOrder> owned =
        serviceOrderRepository
            .findAllById(rolls.stream().map(FilmRoll::getServiceOrderId).distinct().toList())
            .stream()
            .filter(
                order -> Objects.equals(order.getPhotographerAccountId(), photographerAccountId))
            .collect(Collectors.toMap(ServiceOrder::getId, Function.identity()));
    return rolls.stream()
        .filter(roll -> owned.containsKey(roll.getServiceOrderId()))
        .collect(Collectors.toMap(FilmRoll::getId, roll -> owned.get(roll.getServiceOrderId())));
  }

  private void notifyLab(ServiceOrder order, int grantedFrames) {
    eventPublisher.publishEvent(
        new NotificationEvent(
            filmLabService.getLabForOrdering(order.getFilmLabId()).ownerAccountId(),
            NotificationType.ORDER_STATUS,
            "Khách cho phép dùng ảnh của đơn " + order.getOrderCode() + " làm ảnh mẫu",
            "Khách đã cho phép dùng "
                + grantedFrames
                + " khung ảnh của đơn "
                + order.getOrderCode()
                + " làm ảnh mẫu. Ảnh hiển thị trên trang lab và tự gỡ khi khách thu hồi.",
            null));
  }

  private static BusinessException notFound() {
    return new BusinessException(
        ErrorCode.ARCHIVE_ROLL_NOT_FOUND, "Không tìm thấy ảnh trong kho phim số.");
  }

  private static BusinessException notAllowed(Map<String, Object> properties) {
    return new BusinessException(
        ErrorCode.SCAN_CONSENT_NOT_ALLOWED,
        "Chỉ cho phép dùng làm ảnh mẫu khi đơn đã trả phim hoặc đã đóng.",
        properties);
  }
}
