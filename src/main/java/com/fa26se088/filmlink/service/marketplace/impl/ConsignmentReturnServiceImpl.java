package com.fa26se088.filmlink.service.marketplace.impl;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.client.storage.StoragePurpose;
import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.marketplace.request.CreateConsignmentReturnRequest;
import com.fa26se088.filmlink.dto.marketplace.request.RejectConsignmentReturnRequest;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentReturnPhotoResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentReturnRequestResponse;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.lab.FilmLab;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentItem;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentListing;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentReturnRequest;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentReturnRequestPhoto;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentSale;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentClosingReason;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentItemStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentReturnRequestStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentSaleStatus;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentItemRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentListingRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentReturnRequestPhotoRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentReturnRequestRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentSaleRepository;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.marketplace.ConsignmentReturnService;
import com.fa26se088.filmlink.service.marketplace.event.ConsignmentReturnEscalatedEvent;
import com.fa26se088.filmlink.service.marketplace.event.ConsignmentSaleReturnedEvent;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import com.fa26se088.filmlink.service.payment.CommissionService;
import com.fa26se088.filmlink.service.payment.PaymentService;
import com.fa26se088.filmlink.service.payment.PayoutService;
import com.fa26se088.filmlink.utils.PageableUtils;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

/** Triển khai UC66, BR-56: yêu cầu trả hàng ký gửi trong cửa sổ 7 ngày sau khi nhận thiết bị. */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConsignmentReturnServiceImpl implements ConsignmentReturnService {

  private static final int MIN_RETURN_PHOTOS = 2;
  private static final int MAX_RETURN_PHOTOS = 10;
  private static final long MAX_PHOTO_BYTES = 10L * 1024L * 1024L;
  private static final int DEFAULT_COLLECTION_DAYS = 7;

  private final ConsignmentReturnRequestRepository returnRequestRepository;
  private final ConsignmentReturnRequestPhotoRepository returnPhotoRepository;
  private final ConsignmentSaleRepository saleRepository;
  private final ConsignmentListingRepository listingRepository;
  private final ConsignmentItemRepository itemRepository;
  private final PaymentService paymentService;
  private final CommissionService commissionService;
  private final PayoutService payoutService;
  private final FilmLabService filmLabService;
  private final LabAccessService labAccessService;
  private final SystemParameterService systemParameterService;
  private final StorageClient storageClient;
  private final AuditLogService auditLogService;
  private final ApplicationEventPublisher eventPublisher;
  private final NamedParameterJdbcTemplate jdbcTemplate;
  private final Clock clock;

  private record ValidatedPhoto(String fileName, byte[] bytes) {}

  @Override
  @Transactional
  public ConsignmentReturnRequestResponse createReturnRequest(
      Long saleId,
      CreateConsignmentReturnRequest request,
      List<MultipartFile> photos,
      AuthenticatedAccount buyerAccount) {
    String trimmedReason = request.reason() == null ? "" : request.reason().strip();
    if (trimmedReason.length() < 20 || trimmedReason.length() > 2000) {
      throw BusinessException.ofField(
          ErrorCode.VALIDATION_ERROR, "reason", "Lý do trả hàng phải từ 20 đến 2000 ký tự.");
    }

    List<ValidatedPhoto> validatedPhotos = validatePhotos(photos);

    ConsignmentSale sale =
        saleRepository
            .findByIdForUpdate(saleId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_SALE_NOT_FOUND,
                        "Không tìm thấy giao dịch mua ký gửi."));
    if (!Objects.equals(sale.getBuyerAccountId(), buyerAccount.id())) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_SALE_NOT_FOUND, "Không tìm thấy giao dịch mua ký gửi.");
    }
    if (sale.getStatus() != ConsignmentSaleStatus.COMPLETED) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Chỉ được gửi yêu cầu trả hàng sau khi giao dịch ký gửi đã hoàn tất bàn giao (COMPLETED).");
    }

    Instant now = clock.instant();
    if (sale.getReturnWindowEndsAt() == null || now.isAfter(sale.getReturnWindowEndsAt())) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_RETURN_WINDOW_EXPIRED,
          "Đã quá thời hạn 7 ngày yêu cầu trả hàng kể từ thời điểm nhận thiết bị.");
    }

    if (returnRequestRepository.existsByConsignmentSaleId(sale.getId())) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Giao dịch ký gửi này đã có yêu cầu trả hàng trước đó.");
    }

    ConsignmentReturnRequest entity = new ConsignmentReturnRequest();
    entity.setConsignmentSaleId(sale.getId());
    entity.setReason(trimmedReason);
    entity.setStatus(ConsignmentReturnRequestStatus.PENDING);
    ConsignmentReturnRequest saved = returnRequestRepository.saveAndFlush(entity);

    List<String> uploadedBlobKeys = new ArrayList<>();
    registerRollbackCleanup(uploadedBlobKeys);

    List<ConsignmentReturnRequestPhoto> savedPhotos = new ArrayList<>();
    for (int i = 0; i < validatedPhotos.size(); i++) {
      ValidatedPhoto photo = validatedPhotos.get(i);
      String blobKey =
          storageClient.upload(
              StoragePurpose.CONSIGNMENT_RETURN_PHOTO,
              photo.fileName(),
              new ByteArrayInputStream(photo.bytes()),
              photo.bytes().length);
      uploadedBlobKeys.add(blobKey);

      ConsignmentReturnRequestPhoto photoEntity = new ConsignmentReturnRequestPhoto();
      photoEntity.setConsignmentReturnRequestId(saved.getId());
      photoEntity.setBlobKey(blobKey);
      photoEntity.setDisplayOrder((short) (i + 1));
      savedPhotos.add(returnPhotoRepository.save(photoEntity));
    }

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.CONSIGNMENT_RETURN_REQUESTED,
            AuditTargetType.CONSIGNMENT_RETURN_REQUEST,
            saved.getId(),
            "Người mua gửi yêu cầu trả hàng cho giao dịch " + sale.getSaleCode(),
            null,
            Map.of(
                "consignmentSaleId", sale.getId(),
                "status", saved.getStatus().name(),
                "photoCount", savedPhotos.size())));

    Long labOwnerId = filmLabService.getLabForOrdering(sale.getFilmLabId()).ownerAccountId();
    eventPublisher.publishEvent(
        new NotificationEvent(
            labOwnerId,
            NotificationType.MARKETPLACE,
            "Yêu cầu trả hàng ký gửi mới " + sale.getSaleCode(),
            "Người mua đã gửi yêu cầu trả hàng cho giao dịch "
                + sale.getSaleCode()
                + ". Vui lòng kiểm tra và phản hồi.",
            null));

    return toResponse(saved, sale, savedPhotos);
  }

  @Override
  @Transactional(readOnly = true)
  public Page<ConsignmentReturnRequestResponse> listLabReturnRequests(
      ConsignmentReturnRequestStatus status, Pageable pageable, AuthenticatedAccount ownerAccount) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccount.id());
    Page<ConsignmentReturnRequest> page =
        returnRequestRepository.findByFilmLabIdAndOptionalStatus(
            lab.getId(), status, PageableUtils.unsorted(pageable));
    if (page.isEmpty()) {
      return page.map(r -> null);
    }

    List<Long> requestIds = page.getContent().stream().map(ConsignmentReturnRequest::getId).toList();
    List<Long> saleIds =
        page.getContent().stream().map(ConsignmentReturnRequest::getConsignmentSaleId).toList();
    Map<Long, ConsignmentSale> salesById =
        saleRepository.findAllById(saleIds).stream()
            .collect(Collectors.toMap(ConsignmentSale::getId, Function.identity()));
    Map<Long, List<ConsignmentReturnRequestPhoto>> photosByRequestId =
        returnPhotoRepository
            .findByConsignmentReturnRequestIdInOrderByDisplayOrderAsc(requestIds)
            .stream()
            .collect(Collectors.groupingBy(ConsignmentReturnRequestPhoto::getConsignmentReturnRequestId));

    return page.map(
        req ->
            toResponse(
                req,
                salesById.get(req.getConsignmentSaleId()),
                photosByRequestId.getOrDefault(req.getId(), List.of())));
  }

  @Override
  @Transactional
  public ConsignmentReturnRequestResponse acceptReturnRequest(
      Long returnRequestId, AuthenticatedAccount ownerAccount) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccount.id());
    ConsignmentReturnRequest entity = requireReturnRequestForUpdate(returnRequestId);
    ConsignmentSale sale = requireOwnedSaleForUpdate(entity.getConsignmentSaleId(), lab.getId());
    if (entity.getStatus() != ConsignmentReturnRequestStatus.PENDING) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Chỉ có thể chấp nhận yêu cầu trả hàng đang ở trạng thái PENDING.");
    }

    applyAcceptedReturn(
        entity,
        sale,
        sale.getTotalVnd(),
        null,
        "Film Lab chấp nhận yêu cầu trả hàng ký gửi (BR-56)");

    List<ConsignmentReturnRequestPhoto> photos =
        returnPhotoRepository.findByConsignmentReturnRequestIdOrderByDisplayOrderAsc(
            entity.getId());
    return toResponse(entity, sale, photos);
  }

  @Override
  @Transactional
  public ConsignmentReturnRequestResponse rejectReturnRequest(
      Long returnRequestId,
      RejectConsignmentReturnRequest request,
      AuthenticatedAccount ownerAccount) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccount.id());
    ConsignmentReturnRequest entity = requireReturnRequestForUpdate(returnRequestId);
    ConsignmentSale sale = requireOwnedSaleForUpdate(entity.getConsignmentSaleId(), lab.getId());
    if (entity.getStatus() != ConsignmentReturnRequestStatus.PENDING) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Chỉ có thể từ chối yêu cầu trả hàng đang ở trạng thái PENDING.");
    }

    String trimmedNote = request.note() == null ? "" : request.note().strip();
    if (trimmedNote.length() < 10 || trimmedNote.length() > 1000) {
      throw BusinessException.ofField(
          ErrorCode.VALIDATION_ERROR, "note", "Ghi chú từ chối phải từ 10 đến 1000 ký tự.");
    }

    Instant now = clock.instant();
    entity.setStatus(ConsignmentReturnRequestStatus.ESCALATED);
    entity.setLabResponseNote(trimmedNote);
    entity.setRespondedAt(now);
    ConsignmentReturnRequest saved = returnRequestRepository.saveAndFlush(entity);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.CONSIGNMENT_RETURN_ESCALATED,
            AuditTargetType.CONSIGNMENT_RETURN_REQUEST,
            saved.getId(),
            "Film Lab từ chối yêu cầu trả hàng giao dịch "
                + sale.getSaleCode()
                + ", chuyển Admin phân xử",
            Map.of("status", ConsignmentReturnRequestStatus.PENDING.name()),
            Map.of(
                "status", saved.getStatus().name(),
                "labResponseNote", trimmedNote)));

    eventPublisher.publishEvent(
        new ConsignmentReturnEscalatedEvent(
            saved.getId(),
            sale.getId(),
            sale.getBuyerAccountId(),
            ownerAccount.id(),
            saved.getReason(),
            trimmedNote));

    eventPublisher.publishEvent(
        new NotificationEvent(
            sale.getBuyerAccountId(),
            NotificationType.MARKETPLACE,
            "Yêu cầu trả hàng " + sale.getSaleCode() + " đã chuyển Admin xử lý",
            "Film Lab không đồng ý yêu cầu trả hàng của bạn. Hệ thống đã mở khiếu nại để Admin phân xử.",
            null));

    List<ConsignmentReturnRequestPhoto> photos =
        returnPhotoRepository.findByConsignmentReturnRequestIdOrderByDisplayOrderAsc(
            saved.getId());
    return toResponse(saved, sale, photos);
  }

  @Override
  @Transactional
  public ConsignmentReturnRequestResponse completeReturnRequest(
      Long returnRequestId, AuthenticatedAccount ownerAccount) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccount.id());
    ConsignmentReturnRequest entity = requireReturnRequestForUpdate(returnRequestId);
    ConsignmentSale sale = requireOwnedSaleForUpdate(entity.getConsignmentSaleId(), lab.getId());
    if (entity.getStatus() != ConsignmentReturnRequestStatus.ACCEPTED) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Chỉ có thể hoàn tất yêu cầu trả hàng đang ở trạng thái ACCEPTED.");
    }

    Instant now = clock.instant();
    entity.setStatus(ConsignmentReturnRequestStatus.COMPLETED);
    entity.setRespondedAt(now);
    ConsignmentReturnRequest saved = returnRequestRepository.saveAndFlush(entity);

    ConsignmentListing listing =
        listingRepository
            .findById(sale.getConsignmentListingId())
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_LISTING_NOT_FOUND, "Không tìm thấy tin đăng ký gửi."));
    ConsignmentItem item =
        itemRepository
            .findByIdWithBooking(listing.getConsignmentItemId())
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_ITEM_NOT_FOUND, "Không tìm thấy thiết bị ký gửi."));

    int collectionDays =
        intParam(SystemParameterKey.CONSIGNMENT_COLLECTION_DAYS, DEFAULT_COLLECTION_DAYS);
    item.setStatus(ConsignmentItemStatus.AWAITING_COLLECTION);
    item.setClosingReason(ConsignmentClosingReason.RETURNED_BY_BUYER);
    item.setCollectionDueAt(now.plus(Duration.ofDays(collectionDays)));
    itemRepository.save(item);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.CONSIGNMENT_RETURN_COMPLETED,
            AuditTargetType.CONSIGNMENT_RETURN_REQUEST,
            saved.getId(),
            "Film Lab xác nhận đã nhận lại thiết bị trả hàng cho giao dịch " + sale.getSaleCode(),
            Map.of("status", ConsignmentReturnRequestStatus.ACCEPTED.name()),
            Map.of(
                "status", saved.getStatus().name(),
                "itemStatus", item.getStatus().name())));

    eventPublisher.publishEvent(
        new NotificationEvent(
            item.getBooking().getSellerAccountId(),
            NotificationType.MARKETPLACE,
            "Thiết bị " + item.getItemName() + " đã được trả lại Lab",
            "Thiết bị ký gửi của bạn đã được người mua hoàn trả về Film Lab. Vui lòng tới Lab nhận lại trong vòng "
                + collectionDays
                + " ngày.",
            null));

    List<ConsignmentReturnRequestPhoto> photos =
        returnPhotoRepository.findByConsignmentReturnRequestIdOrderByDisplayOrderAsc(
            saved.getId());
    return toResponse(saved, sale, photos);
  }

  @Override
  @Transactional
  public void handleComplaintResolved(
      Long consignmentSaleId,
      boolean upheld,
      Long refundAmountVnd,
      String resolutionReason,
      Long adminAccountId) {
    ConsignmentReturnRequest entity =
        returnRequestRepository.findByConsignmentSaleIdForUpdate(consignmentSaleId).orElse(null);
    if (entity == null || entity.getStatus() != ConsignmentReturnRequestStatus.ESCALATED) {
      return;
    }

    ConsignmentSale sale = saleRepository.findByIdForUpdate(consignmentSaleId).orElse(null);
    if (sale == null) {
      return;
    }

    if (upheld) {
      long refundAmount =
          refundAmountVnd != null && refundAmountVnd > 0L ? refundAmountVnd : sale.getTotalVnd();
      applyAcceptedReturn(
          entity,
          sale,
          refundAmount,
          null,
          "Admin chấp nhận yêu cầu trả hàng ký gửi theo phán quyết khiếu nại: " + resolutionReason);
    } else {
      entity.setStatus(ConsignmentReturnRequestStatus.REJECTED);
      entity.setRespondedAt(clock.instant());
      returnRequestRepository.saveAndFlush(entity);
    }
  }

  private void applyAcceptedReturn(
      ConsignmentReturnRequest entity,
      ConsignmentSale sale,
      long refundAmountVnd,
      Long complaintId,
      String reason) {
    Instant now = clock.instant();
    ConsignmentReturnRequestStatus previousStatus = entity.getStatus();

    entity.setStatus(ConsignmentReturnRequestStatus.ACCEPTED);
    entity.setRespondedAt(now);
    returnRequestRepository.saveAndFlush(entity);

    sale.setStatus(ConsignmentSaleStatus.RETURNED);
    saleRepository.saveAndFlush(sale);

    paymentService.createSaleRefund(sale.getId(), refundAmountVnd, reason);
    commissionService.waiveSaleCommissionForReturn(
        sale.getId(), entity.getId(), complaintId, reason);
    List<Long> alreadyPaidPayoutIds = payoutService.cancelUnpaidPayoutsForReturnedSale(sale.getId());

    Map<String, Object> after = new java.util.LinkedHashMap<>();
    after.put("status", ConsignmentReturnRequestStatus.ACCEPTED.name());
    after.put("saleStatus", ConsignmentSaleStatus.RETURNED.name());
    after.put("refundAmountVnd", refundAmountVnd);
    if (!alreadyPaidPayoutIds.isEmpty()) {
      after.put("alreadyPaidPayoutIds", alreadyPaidPayoutIds);
    }
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.CONSIGNMENT_RETURN_ACCEPTED,
            AuditTargetType.CONSIGNMENT_RETURN_REQUEST,
            entity.getId(),
            alreadyPaidPayoutIds.isEmpty()
                ? "Chấp nhận trả hàng ký gửi cho giao dịch " + sale.getSaleCode()
                : "Chấp nhận trả hàng ký gửi cho giao dịch "
                    + sale.getSaleCode()
                    + " (CẢNH BÁO: đã có payout PAID cần Admin điều chỉnh: "
                    + alreadyPaidPayoutIds
                    + ")",
            Map.of("status", previousStatus.name()),
            after));

    eventPublisher.publishEvent(
        new ConsignmentSaleReturnedEvent(sale.getId(), entity.getId(), now));

    if (!alreadyPaidPayoutIds.isEmpty()) {
      List<Long> adminIds =
          jdbcTemplate.queryForList(
              "SELECT id FROM user_accounts WHERE role = 'ADMIN' AND status = 'ACTIVE'",
              Map.of(),
              Long.class);
      for (Long adminId : adminIds) {
        eventPublisher.publishEvent(
            new NotificationEvent(
                adminId,
                NotificationType.PAYMENT,
                "Cảnh báo điều chỉnh giải ngân ký gửi " + sale.getSaleCode(),
                "Giao dịch "
                    + sale.getSaleCode()
                    + " được chấp nhận trả hàng sau khi các đợt giải ngân "
                    + alreadyPaidPayoutIds
                    + " đã ở trạng thái PAID. Vui lòng đối soát điều chỉnh thủ công.",
                null));
      }
    }

    eventPublisher.publishEvent(
        new NotificationEvent(
            sale.getBuyerAccountId(),
            NotificationType.MARKETPLACE,
            "Yêu cầu trả hàng " + sale.getSaleCode() + " đã được chấp nhận",
            "Yêu cầu trả hàng của bạn đã được chấp nhận với mức hoàn tiền "
                + refundAmountVnd
                + " VND. Vui lòng hoàn trả thiết bị cho Film Lab.",
            null));

    listingRepository
        .findById(sale.getConsignmentListingId())
        .flatMap(l -> itemRepository.findByIdWithBooking(l.getConsignmentItemId()))
        .ifPresent(
            item ->
                eventPublisher.publishEvent(
                    new NotificationEvent(
                        item.getBooking().getSellerAccountId(),
                        NotificationType.MARKETPLACE,
                        "Giao dịch " + sale.getSaleCode() + " được chấp nhận trả hàng",
                        "Người mua đã được chấp nhận trả lại thiết bị "
                            + item.getItemName()
                            + ". Film Lab sẽ thông báo khi nhận lại thiết bị để bạn đến lấy.",
                        null)));
  }

  private ConsignmentReturnRequest requireReturnRequestForUpdate(Long returnRequestId) {
    return returnRequestRepository
        .findByIdForUpdate(returnRequestId)
        .orElseThrow(
            () ->
                new BusinessException(
                    ErrorCode.RESOURCE_NOT_FOUND, "Không tìm thấy yêu cầu trả hàng ký gửi."));
  }

  private ConsignmentSale requireOwnedSaleForUpdate(Long saleId, Long filmLabId) {
    ConsignmentSale sale =
        saleRepository
            .findByIdForUpdate(saleId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.RESOURCE_NOT_FOUND, "Không tìm thấy yêu cầu trả hàng ký gửi."));
    if (!Objects.equals(sale.getFilmLabId(), filmLabId)) {
      throw new BusinessException(
          ErrorCode.RESOURCE_NOT_FOUND, "Không tìm thấy yêu cầu trả hàng ký gửi.");
    }
    return sale;
  }

  private List<ValidatedPhoto> validatePhotos(List<MultipartFile> photos) {
    List<MultipartFile> list =
        photos == null
            ? List.of()
            : photos.stream().filter(f -> f != null && !f.isEmpty()).toList();
    if (list.size() < MIN_RETURN_PHOTOS || list.size() > MAX_RETURN_PHOTOS) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          "Yêu cầu trả hàng phải đính kèm từ "
              + MIN_RETURN_PHOTOS
              + " đến "
              + MAX_RETURN_PHOTOS
              + " ảnh bằng chứng (JPEG hoặc PNG).");
    }

    List<ValidatedPhoto> result = new ArrayList<>(list.size());
    for (MultipartFile file : list) {
      if (file.getSize() <= 0 || file.getSize() > MAX_PHOTO_BYTES) {
        throw new BusinessException(
            ErrorCode.VALIDATION_ERROR, "Mỗi ảnh bằng chứng không được vượt quá 10 MB.");
      }
      byte[] bytes;
      try {
        bytes = file.getBytes();
      } catch (IOException ex) {
        throw new BusinessException(
            ErrorCode.VALIDATION_ERROR, "Không thể đọc tệp ảnh tải lên.");
      }
      if (bytes.length == 0 || bytes.length > MAX_PHOTO_BYTES) {
        throw new BusinessException(
            ErrorCode.VALIDATION_ERROR, "Mỗi ảnh bằng chứng không được vượt quá 10 MB.");
      }
      if (!isJpegOrPng(bytes)) {
        throw new BusinessException(
            ErrorCode.VALIDATION_ERROR, "Chỉ chấp nhận ảnh bằng chứng định dạng JPEG hoặc PNG.");
      }
      String fileName =
          file.getOriginalFilename() != null && !file.getOriginalFilename().isBlank()
              ? file.getOriginalFilename().trim()
              : "return-photo.jpg";
      result.add(new ValidatedPhoto(fileName, bytes));
    }
    return result;
  }

  private static boolean isJpegOrPng(byte[] bytes) {
    boolean jpeg =
        bytes.length >= 3
            && (bytes[0] & 0xFF) == 0xFF
            && (bytes[1] & 0xFF) == 0xD8
            && (bytes[2] & 0xFF) == 0xFF;
    boolean png =
        bytes.length >= 8
            && (bytes[0] & 0xFF) == 0x89
            && bytes[1] == 0x50
            && bytes[2] == 0x4E
            && bytes[3] == 0x47
            && bytes[4] == 0x0D
            && bytes[5] == 0x0A
            && bytes[6] == 0x1A
            && bytes[7] == 0x0A;
    return jpeg || png;
  }

  private void registerRollbackCleanup(List<String> uploadedBlobKeys) {
    if (!TransactionSynchronizationManager.isSynchronizationActive()) {
      return;
    }
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCompletion(int status) {
            if (status != STATUS_COMMITTED) {
              for (String blobKey : uploadedBlobKeys) {
                try {
                  storageClient.delete(blobKey);
                } catch (RuntimeException ex) {
                  log.warn("Không thể xoá ảnh trả hàng {} sau rollback", blobKey, ex);
                }
              }
            }
          }
        });
  }

  private ConsignmentReturnRequestResponse toResponse(
      ConsignmentReturnRequest entity,
      ConsignmentSale sale,
      List<ConsignmentReturnRequestPhoto> photos) {
    List<ConsignmentReturnPhotoResponse> photoDtos =
        photos.stream()
            .map(
                p -> {
                  URI url = null;
                  try {
                    url = storageClient.signedUrl(p.getBlobKey());
                  } catch (RuntimeException ex) {
                    log.warn("Không ký được URL cho ảnh trả hàng {}", p.getBlobKey(), ex);
                  }
                  return new ConsignmentReturnPhotoResponse(p.getId(), url, p.getDisplayOrder());
                })
            .toList();
    return new ConsignmentReturnRequestResponse(
        entity.getId(),
        entity.getConsignmentSaleId(),
        sale != null ? sale.getSaleCode() : null,
        sale != null ? sale.getBuyerAccountId() : null,
        sale != null ? sale.getFilmLabId() : null,
        entity.getReason(),
        entity.getStatus(),
        entity.getLabResponseNote(),
        entity.getRespondedAt(),
        entity.getCreatedAt(),
        photoDtos);
  }

  private int intParam(SystemParameterKey key, int fallback) {
    Integer val = systemParameterService.getInteger(key);
    return val != null ? val : fallback;
  }
}
