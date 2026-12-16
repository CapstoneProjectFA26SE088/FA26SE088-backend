package com.fa26se088.filmlink.service.community.impl;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.client.storage.StoragePurpose;
import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.request.CreateLabReviewRequest;
import com.fa26se088.filmlink.dto.community.request.ReplyLabReviewRequest;
import com.fa26se088.filmlink.dto.community.request.UpdateLabReviewRequest;
import com.fa26se088.filmlink.dto.community.response.CommunityPhotoResponse;
import com.fa26se088.filmlink.dto.community.response.LabReviewAuthorResponse;
import com.fa26se088.filmlink.dto.community.response.LabReviewResponse;
import com.fa26se088.filmlink.dto.community.response.LabReviewSummaryResponse;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.community.LabReview;
import com.fa26se088.filmlink.entity.community.LabReviewPhoto;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fa26se088.filmlink.entity.lab.FilmLab;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.community.LabReviewMapper;
import com.fa26se088.filmlink.repository.community.LabReviewPhotoRepository;
import com.fa26se088.filmlink.repository.community.LabReviewRepository;
import com.fa26se088.filmlink.repository.community.LabReviewRepository.RatingCount;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.community.LabReviewService;
import com.fa26se088.filmlink.service.community.impl.CommunityProfileReader.AuthorProfile;
import com.fa26se088.filmlink.service.community.impl.CommunityProfileReader.LabProfile;
import com.fa26se088.filmlink.service.community.impl.ReviewableOrderReader.ReviewableOrder;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@RequiredArgsConstructor
public class LabReviewServiceImpl implements LabReviewService {

  /** UC37: tối đa 5 ảnh mỗi đánh giá ({@code ck_lab_review_photos_order}). */
  static final int MAX_PHOTOS = 5;

  /** UC37: nội dung tối thiểu 20 ký tự sau khi bỏ khoảng trắng hai đầu. */
  static final int MIN_CONTENT_LENGTH = 20;

  private static final String PHOTOS = "photos";

  private final LabReviewRepository labReviewRepository;
  private final LabReviewPhotoRepository labReviewPhotoRepository;
  private final ReviewableOrderReader orderReader;
  private final CommunityProfileReader profileReader;
  private final CommunityImageStore imageStore;
  private final StorageClient storageClient;
  private final LabReviewMapper labReviewMapper;
  private final LabAccessService labAccessService;
  private final FilmLabService filmLabService;
  private final SystemParameterService systemParameterService;
  private final AuditLogService auditLogService;
  private final ApplicationEventPublisher eventPublisher;
  private final Clock clock;

  /**
   * BR-33: chỉ chủ đơn, đơn {@code CLOSED}, mỗi đơn một đánh giá. Hai request cùng lúc thì {@code
   * uq_lab_reviews_order} chặn request sau. Báo cho chủ lab (loại {@code COMMUNITY}).
   */
  @Override
  @Transactional
  public LabReviewResponse create(
      Long accountId, Long orderId, CreateLabReviewRequest request, List<MultipartFile> photos) {
    ReviewableOrder order = requireOwnedOrder(accountId, orderId);
    if (reasonNotEligible(order) != null) {
      throw new BusinessException(
          ErrorCode.REVIEW_ORDER_NOT_ELIGIBLE, "Chỉ đánh giá được đơn đã hoàn tất.");
    }
    if (labReviewRepository.existsByServiceOrderId(orderId)) {
      throw alreadyExists();
    }
    List<MultipartFile> files = photos == null ? List.of() : photos;
    requirePhotoCount(files.size());

    LabReview review = new LabReview();
    review.setServiceOrderId(orderId);
    review.setFilmLabId(order.filmLabId());
    review.setAuthorAccountId(accountId);
    review.setRating(request.rating().shortValue());
    review.setContent(normalizeContent(request.content()));
    try {
      labReviewRepository.saveAndFlush(review);
    } catch (DataIntegrityViolationException ex) {
      throw alreadyExists();
    }
    addPhotos(review.getId(), files, 0);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.LAB_REVIEW_CREATED,
            AuditTargetType.LAB_REVIEW,
            review.getId(),
            null,
            null,
            Map.of(
                "serviceOrderId", orderId,
                "filmLabId", order.filmLabId(),
                "rating", request.rating(),
                "photoCount", files.size())));
    LabProfile lab = profileReader.findLabs(List.of(order.filmLabId())).get(order.filmLabId());
    eventPublisher.publishEvent(
        new NotificationEvent(
            lab.ownerAccountId(),
            NotificationType.COMMUNITY,
            "Film Lab có đánh giá mới " + request.rating() + " sao",
            "Khách hàng vừa đánh giá "
                + request.rating()
                + "/5 sao cho đơn "
                + order.orderCode()
                + " của "
                + lab.name()
                + ". Bạn có thể trả lời đánh giá này.",
            null));
    return toResponse(review);
  }

  @Override
  @Transactional(readOnly = true)
  public LabReviewResponse getByOrder(Long accountId, Long orderId) {
    ReviewableOrder order = requireOwnedOrder(accountId, orderId);
    return labReviewRepository
        .findByServiceOrderId(orderId)
        .map(this::toResponse)
        .orElseThrow(() -> new LabReviewNotFoundException(reasonNotEligible(order)));
  }

  /**
   * UC37: chỉ người viết, trong {@code LAB_REVIEW_EDIT_DAYS} ngày kể từ lúc tạo. Đánh giá đang bị
   * ẩn / gỡ thì không sửa được, để nội dung Moderator đã xét không bị đổi.
   */
  @Override
  @Transactional
  public LabReviewResponse update(
      Long accountId, Long reviewId, UpdateLabReviewRequest request, List<MultipartFile> photos) {
    LabReview review =
        labReviewRepository
            .findByIdForUpdate(reviewId)
            .filter(found -> Objects.equals(found.getAuthorAccountId(), accountId))
            .orElseThrow(LabReviewServiceImpl::reviewNotFound);
    if (review.getStatus() != ContentStatus.VISIBLE) {
      throw new BusinessException(
          ErrorCode.REVIEW_NOT_VISIBLE, "Đánh giá đang bị ẩn hoặc đã gỡ nên không sửa được.");
    }
    Duration editWindow = editWindow();
    if (clock.instant().isAfter(review.getCreatedAt().plus(editWindow))) {
      throw new BusinessException(
          ErrorCode.REVIEW_EDIT_WINDOW_EXPIRED,
          "Đã quá " + editWindow.toDays() + " ngày nên không sửa được đánh giá.");
    }

    List<MultipartFile> files = photos == null ? List.of() : photos;
    List<LabReviewPhoto> current =
        labReviewPhotoRepository.findByLabReviewIdInOrderByDisplayOrderAsc(List.of(reviewId));
    List<LabReviewPhoto> kept = keptPhotos(current, request.keepPhotoIds());
    requirePhotoCount(kept.size() + files.size());

    String content = normalizeContent(request.content());
    Map<String, Object> before =
        Map.of("rating", review.getRating(), "photoCount", current.size());
    boolean contentChanged = !review.getContent().equals(content);
    review.setRating(request.rating().shortValue());
    review.setContent(content);
    replacePhotos(reviewId, current, kept, files);
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.LAB_REVIEW_UPDATED,
            AuditTargetType.LAB_REVIEW,
            reviewId,
            null,
            before,
            Map.of(
                "rating", request.rating(),
                "photoCount", kept.size() + files.size(),
                "contentChanged", contentChanged)));
    labReviewRepository.touch(reviewId, clock.instant());
    return toResponse(
        labReviewRepository.findById(reviewId).orElseThrow(LabReviewServiceImpl::reviewNotFound));
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<LabReviewResponse> getMyReviews(Long accountId, Pageable pageable) {
    return toPage(labReviewRepository.findByAuthor(accountId, unsorted(pageable)), false);
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<LabReviewResponse> getPublicReviews(
      Long filmLabId, Integer rating, Pageable pageable) {
    if (rating != null && (rating < 1 || rating > 5)) {
      throw CommunityErrors.field("rating", "Số sao từ 1 tới 5.");
    }
    filmLabService.getLabForOrdering(filmLabId);
    return toPage(
        labReviewRepository.findByLabAndStatus(
            filmLabId,
            ContentStatus.VISIBLE,
            rating == null ? null : rating.shortValue(),
            unsorted(pageable)),
        true);
  }

  /** UC37 / UC50: đánh giá HIDDEN hoặc REMOVED không tính vào điểm trung bình. */
  @Override
  @Transactional(readOnly = true)
  public LabReviewSummaryResponse getPublicSummary(Long filmLabId) {
    filmLabService.getLabForOrdering(filmLabId);
    Map<String, Long> distribution = new LinkedHashMap<>();
    for (int star = 1; star <= 5; star++) {
      distribution.put(String.valueOf(star), 0L);
    }
    long count = 0;
    long sum = 0;
    for (RatingCount row : labReviewRepository.countByRating(filmLabId, ContentStatus.VISIBLE)) {
      distribution.put(String.valueOf(row.getRating()), row.getTotal());
      count += row.getTotal();
      sum += row.getRating() * row.getTotal();
    }
    Double average =
        count == 0
            ? null
            : BigDecimal.valueOf(sum)
                .divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP)
                .doubleValue();
    return new LabReviewSummaryResponse(average, count, distribution);
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<LabReviewResponse> getLabReviews(
      Long ownerAccountId, Boolean replied, Pageable pageable) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccountId);
    return toPage(
        labReviewRepository.findForLabOwner(lab.getId(), replied, unsorted(pageable)), false);
  }

  /**
   * UC38: một câu trả lời mỗi đánh giá, gọi lại là sửa. Chỉ lần trả lời đầu báo cho người viết, sửa
   * câu trả lời không báo lại. Đánh giá của lab khác → 404.
   */
  @Override
  @Transactional
  public LabReviewResponse reply(
      Long ownerAccountId, Long reviewId, ReplyLabReviewRequest request) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccountId);
    LabReview review =
        labReviewRepository
            .findByIdForUpdate(reviewId)
            .filter(found -> Objects.equals(found.getFilmLabId(), lab.getId()))
            .orElseThrow(LabReviewServiceImpl::reviewNotFound);
    if (review.getStatus() != ContentStatus.VISIBLE) {
      throw new BusinessException(
          ErrorCode.REVIEW_NOT_VISIBLE, "Đánh giá đang bị ẩn hoặc đã gỡ nên không trả lời được.");
    }
    boolean firstReply = review.getLabReply() == null;
    review.setLabReply(request.reply().strip());
    review.setLabRepliedAt(clock.instant());
    labReviewRepository.saveAndFlush(review);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.LAB_REVIEW_REPLIED,
            AuditTargetType.LAB_REVIEW,
            reviewId,
            null,
            Map.of("replied", !firstReply),
            Map.of("replied", true)));
    if (firstReply) {
      eventPublisher.publishEvent(
          new NotificationEvent(
              review.getAuthorAccountId(),
              NotificationType.COMMUNITY,
              "Film Lab đã trả lời đánh giá của bạn",
              lab.getLabName() + " vừa trả lời đánh giá của bạn.",
              null));
    }
    return toResponse(review);
  }

  // ---------------------------------------------------------------- điều kiện

  private ReviewableOrder requireOwnedOrder(Long accountId, Long orderId) {
    return orderReader
        .findOwned(orderId, accountId)
        .orElseThrow(
            () -> new BusinessException(ErrorCode.ORDER_NOT_FOUND, "Không tìm thấy đơn."));
  }

  /** BR-33: lý do đơn chưa đánh giá được; null khi đánh giá được. */
  private static String reasonNotEligible(ReviewableOrder order) {
    if (order.status() == ServiceOrderStatus.CLOSED) {
      return null;
    }
    return order.status() == ServiceOrderStatus.CANCELLED ? "ORDER_CANCELLED" : "ORDER_NOT_CLOSED";
  }

  /**
   * Đếm theo code point như {@code char_length} của PostgreSQL ({@code ck_lab_reviews_content}).
   */
  private static String normalizeContent(String content) {
    String stripped = content.strip();
    if (stripped.codePointCount(0, stripped.length()) < MIN_CONTENT_LENGTH) {
      throw CommunityErrors.field("content", "Nội dung đánh giá từ 20 tới 2000 ký tự.");
    }
    return stripped;
  }

  private static void requirePhotoCount(int count) {
    if (count > MAX_PHOTOS) {
      throw CommunityErrors.field(PHOTOS, "Mỗi đánh giá tối đa " + MAX_PHOTOS + " ảnh.");
    }
  }

  private Duration editWindow() {
    return Duration.ofDays(
        systemParameterService.getInteger(SystemParameterKey.LAB_REVIEW_EDIT_DAYS));
  }

  // ---------------------------------------------------------------- ảnh

  private static List<LabReviewPhoto> keptPhotos(List<LabReviewPhoto> current, List<Long> keepIds) {
    if (keepIds == null) {
      return current;
    }
    Set<Long> wanted = new HashSet<>(keepIds);
    List<LabReviewPhoto> kept =
        current.stream().filter(photo -> wanted.contains(photo.getId())).toList();
    if (kept.size() != wanted.size()) {
      throw CommunityErrors.field("keepPhotoIds", "Có ảnh không thuộc đánh giá này.");
    }
    return kept;
  }

  /**
   * Bỏ ảnh không giữ, dồn thứ tự ảnh giữ lại về 1..k rồi thêm ảnh mới phía sau. {@code
   * uq_lab_review_photos_order} không hoãn được nên phải flush từng bước: thứ tự mới luôn nhỏ hơn
   * hoặc bằng thứ tự cũ và đi từ nhỏ tới lớn, nên không đụng dòng khác.
   */
  private void replacePhotos(
      Long reviewId,
      List<LabReviewPhoto> current,
      List<LabReviewPhoto> kept,
      List<MultipartFile> files) {
    List<LabReviewPhoto> dropped =
        current.stream().filter(photo -> !kept.contains(photo)).toList();
    if (!dropped.isEmpty()) {
      labReviewPhotoRepository.deleteAllInBatch(dropped);
      imageStore.deleteAfterCommit(dropped.stream().map(LabReviewPhoto::getBlobKey).toList());
    }
    short order = 1;
    for (LabReviewPhoto photo : kept) {
      photo.setDisplayOrder(order++);
      labReviewPhotoRepository.saveAndFlush(photo);
    }
    addPhotos(reviewId, files, kept.size());
  }

  private void addPhotos(Long reviewId, List<MultipartFile> files, int offset) {
    if (files.isEmpty()) {
      return;
    }
    int order = offset;
    for (String blobKey : imageStore.uploadAll(StoragePurpose.LAB_REVIEW_PHOTO, PHOTOS, files)) {
      LabReviewPhoto photo = new LabReviewPhoto();
      photo.setLabReviewId(reviewId);
      photo.setBlobKey(blobKey);
      photo.setDisplayOrder((short) ++order);
      labReviewPhotoRepository.save(photo);
    }
  }

  // ---------------------------------------------------------------- response

  private LabReviewResponse toResponse(LabReview review) {
    return toResponses(List.of(review), false).getFirst();
  }

  private PageResponse<LabReviewResponse> toPage(Page<LabReview> page, boolean publicView) {
    return new PageResponse<>(
        toResponses(page.getContent(), publicView),
        page.getNumber(),
        page.getSize(),
        page.getTotalElements(),
        page.getTotalPages(),
        page.hasNext());
  }

  /**
   * Nạp ảnh, mã đơn, tên lab, tác giả một lần cho cả trang. {@code publicView}: bỏ id tác giả,
   * id và mã đơn.
   */
  private List<LabReviewResponse> toResponses(List<LabReview> reviews, boolean publicView) {
    if (reviews.isEmpty()) {
      return List.of();
    }
    Duration editWindow = editWindow();
    Map<Long, List<CommunityPhotoResponse>> photos =
        labReviewPhotoRepository
            .findByLabReviewIdInOrderByDisplayOrderAsc(
                reviews.stream().map(LabReview::getId).toList())
            .stream()
            .collect(
                Collectors.groupingBy(
                    LabReviewPhoto::getLabReviewId,
                    Collectors.mapping(
                        photo ->
                            new CommunityPhotoResponse(
                                photo.getId(),
                                photo.getDisplayOrder(),
                                storageClient.signedUrl(photo.getBlobKey())),
                        Collectors.toList())));
    Map<Long, String> orderCodes =
        publicView
            ? Map.of()
            : orderReader.findOrderCodes(
                reviews.stream().map(LabReview::getServiceOrderId).toList());
    Map<Long, LabProfile> labs =
        profileReader.findLabs(
            reviews.stream().map(LabReview::getFilmLabId).collect(Collectors.toSet()));
    Map<Long, AuthorProfile> authors =
        profileReader.findAuthors(
            reviews.stream().map(LabReview::getAuthorAccountId).collect(Collectors.toSet()));
    return reviews.stream()
        .map(
            review -> {
              AuthorProfile author = authors.get(review.getAuthorAccountId());
              return labReviewMapper.toResponse(
                  review,
                  publicView,
                  orderCodes.get(review.getServiceOrderId()),
                  labs.get(review.getFilmLabId()).name(),
                  new LabReviewAuthorResponse(
                      publicView ? null : author.id(), author.displayName(), author.avatarUrl()),
                  photos.getOrDefault(review.getId(), List.of()),
                  review.getCreatedAt().plus(editWindow));
            })
        .toList();
  }

  /** CR-02: thứ tự do câu truy vấn quyết định, bỏ qua {@code sort} của client. */
  private static Pageable unsorted(Pageable pageable) {
    return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize());
  }

  private static BusinessException alreadyExists() {
    return new BusinessException(ErrorCode.REVIEW_ALREADY_EXISTS, "Đơn này đã có đánh giá.");
  }

  private static BusinessException reviewNotFound() {
    return new BusinessException(ErrorCode.REVIEW_NOT_FOUND, "Không tìm thấy đánh giá.");
  }
}
