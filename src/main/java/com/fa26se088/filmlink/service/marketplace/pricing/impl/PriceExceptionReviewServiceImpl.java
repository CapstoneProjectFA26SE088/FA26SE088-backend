package com.fa26se088.filmlink.service.marketplace.pricing.impl;

import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.marketplace.pricing.request.ReviewPriceExceptionRequest;
import com.fa26se088.filmlink.dto.marketplace.pricing.response.PriceExceptionReviewResponse;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.marketplace.pricing.PriceExceptionReview;
import com.fa26se088.filmlink.entity.marketplace.pricing.ReferencePriceSnapshot;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceExceptionReviewStatus;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.marketplace.pricing.ReferencePriceMapper;
import com.fa26se088.filmlink.repository.marketplace.pricing.PriceExceptionReviewRepository;
import com.fa26se088.filmlink.repository.marketplace.pricing.ReferencePriceSnapshotRepository;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.marketplace.pricing.PriceExceptionReviewService;
import jakarta.persistence.criteria.Predicate;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Triển khai {@link PriceExceptionReviewService}: tra cứu phân trang (batch-load snapshot tránh
 * N+1) và xử lý rà soát ngoại lệ giá ({@code PR-02}, {@code PR-08}) có audit log.
 */
@Service
@RequiredArgsConstructor
public class PriceExceptionReviewServiceImpl implements PriceExceptionReviewService {

  private final PriceExceptionReviewRepository reviewRepository;
  private final ReferencePriceSnapshotRepository snapshotRepository;
  private final ReferencePriceMapper referencePriceMapper;
  private final AuditLogService auditLogService;
  private final Clock clock;

  /** Liệt kê phân trang hàng đợi rà soát ngoại lệ giá cho Admin (V4 Algo 6). */
  @Override
  @Transactional(readOnly = true)
  public PageResponse<PriceExceptionReviewResponse> listReviews(
      PriceExceptionReviewStatus status, String triggerRuleCode, Pageable pageable) {
    Specification<PriceExceptionReview> spec = buildSpecification(status, triggerRuleCode);
    Page<PriceExceptionReview> page = reviewRepository.findAll(spec, pageable);
    if (page.isEmpty()) {
      return PageResponse.from(page.map(r -> null));
    }

    Set<Long> snapshotIds =
        page.getContent().stream()
            .map(PriceExceptionReview::getReferenceSnapshotId)
            .collect(Collectors.toSet());
    Map<Long, ReferencePriceSnapshot> snapshotsById =
        snapshotRepository.findAllById(snapshotIds).stream()
            .collect(Collectors.toMap(ReferencePriceSnapshot::getId, Function.identity()));

    Page<PriceExceptionReviewResponse> mapped =
        page.map(
            review ->
                referencePriceMapper.toExceptionReviewResponse(
                    review, snapshotsById.get(review.getReferenceSnapshotId())));
    return PageResponse.from(mapped);
  }

  /** Xem chi tiết một bản ghi rà soát ngoại lệ giá kèm ngữ cảnh snapshot bất biến. */
  @Override
  @Transactional(readOnly = true)
  public PriceExceptionReviewResponse getReview(Long reviewId) {
    PriceExceptionReview review = requireReview(reviewId);
    ReferencePriceSnapshot snapshot =
        snapshotRepository.findById(review.getReferenceSnapshotId()).orElse(null);
    return referencePriceMapper.toExceptionReviewResponse(review, snapshot);
  }

  /** Admin rà soát và kết luận một bản ghi ngoại lệ giá ({@code ACKNOWLEDGED} / {@code FLAGGED}). */
  @Override
  @Transactional
  public PriceExceptionReviewResponse reviewException(
      Long reviewId, ReviewPriceExceptionRequest request, Long adminAccountId) {
    if (request.status() == PriceExceptionReviewStatus.PENDING) {
      throw BusinessException.ofField(
          ErrorCode.VALIDATION_ERROR,
          "status",
          "Trạng thái kết luận rà soát phải là ACKNOWLEDGED hoặc FLAGGED.");
    }

    PriceExceptionReview review = requireReview(reviewId);
    Map<String, Object> auditBefore = new LinkedHashMap<>();
    auditBefore.put("status", review.getStatus().name());
    if (review.getAdminNotes() != null) {
      auditBefore.put("adminNotes", review.getAdminNotes());
    }
    if (review.getReviewedByAccountId() != null) {
      auditBefore.put("reviewedByAccountId", review.getReviewedByAccountId());
    }
    if (review.getReviewedAt() != null) {
      auditBefore.put("reviewedAt", review.getReviewedAt().toString());
    }

    Instant now = clock.instant();
    String trimmedNotes = stripToNull(request.adminNotes());
    review.setStatus(request.status());
    review.setAdminNotes(trimmedNotes);
    review.setReviewedByAccountId(adminAccountId);
    review.setReviewedAt(now);
    PriceExceptionReview saved = reviewRepository.save(review);

    Map<String, Object> auditAfter = new LinkedHashMap<>();
    auditAfter.put("status", saved.getStatus().name());
    auditAfter.put("triggerRuleCode", saved.getTriggerRuleCode());
    auditAfter.put("referenceSnapshotId", saved.getReferenceSnapshotId());
    if (saved.getPriceOfferId() != null) {
      auditAfter.put("priceOfferId", saved.getPriceOfferId());
    }
    if (trimmedNotes != null) {
      auditAfter.put("adminNotes", trimmedNotes);
    }
    if (adminAccountId != null) {
      auditAfter.put("reviewedByAccountId", adminAccountId);
    }
    auditAfter.put("reviewedAt", now.toString());

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.PRICE_EXCEPTION_REVIEWED,
            AuditTargetType.PRICE_EXCEPTION_REVIEW,
            saved.getId(),
            "Admin rà soát ngoại lệ giá #"
                + saved.getId()
                + " ("
                + saved.getTriggerRuleCode()
                + ") -> "
                + saved.getStatus().name(),
            auditBefore,
            auditAfter));

    ReferencePriceSnapshot snapshot =
        snapshotRepository.findById(saved.getReferenceSnapshotId()).orElse(null);
    return referencePriceMapper.toExceptionReviewResponse(saved, snapshot);
  }

  private PriceExceptionReview requireReview(Long reviewId) {
    return reviewRepository
        .findById(reviewId)
        .orElseThrow(
            () ->
                new BusinessException(
                    ErrorCode.PRICE_EXCEPTION_REVIEW_NOT_FOUND,
                    "Không tìm thấy bản ghi rà soát ngoại lệ giá #" + reviewId + "."));
  }

  private Specification<PriceExceptionReview> buildSpecification(
      PriceExceptionReviewStatus status, String triggerRuleCode) {
    return (root, query, cb) -> {
      List<Predicate> predicates = new ArrayList<>();
      if (status != null) {
        predicates.add(cb.equal(root.get("status"), status));
      }
      if (triggerRuleCode != null && !triggerRuleCode.isBlank()) {
        String normalizedCode = triggerRuleCode.strip().toUpperCase(Locale.ROOT);
        predicates.add(cb.equal(root.get("triggerRuleCode"), normalizedCode));
      }
      return cb.and(predicates.toArray(new Predicate[0]));
    };
  }

  private static String stripToNull(String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    return raw.strip();
  }
}
