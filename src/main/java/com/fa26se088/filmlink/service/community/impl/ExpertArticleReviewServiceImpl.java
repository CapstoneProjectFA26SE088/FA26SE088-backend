package com.fa26se088.filmlink.service.community.impl;

import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.request.ApproveExpertArticleRequest;
import com.fa26se088.filmlink.dto.community.request.RejectExpertArticleRequest;
import com.fa26se088.filmlink.dto.community.response.ExpertArticleResponse;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.community.ExpertArticle;
import com.fa26se088.filmlink.entity.community.enums.ExpertArticleKbStatus;
import com.fa26se088.filmlink.entity.community.enums.ExpertArticleStatus;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.repository.community.ExpertArticleRepository;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.community.ExpertArticleReviewService;
import com.fa26se088.filmlink.service.community.event.ExpertArticleKnowledgeBaseChangedEvent;
import com.fa26se088.filmlink.service.community.event.ExpertArticleKnowledgeBaseChangedEvent.Action;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ExpertArticleReviewServiceImpl implements ExpertArticleReviewService {

  /** UC44: lý do từ chối tối thiểu 10 ký tự sau khi bỏ khoảng trắng hai đầu. */
  static final int MIN_REASON_LENGTH = 10;

  private final ExpertArticleRepository articleRepository;
  private final ExpertArticleResponseAssembler responseAssembler;
  private final AuditLogService auditLogService;
  private final ApplicationEventPublisher eventPublisher;
  private final Clock clock;

  /** CR-02: thứ tự do câu truy vấn quyết định, bỏ qua {@code sort} của client. */
  @Override
  @Transactional(readOnly = true)
  public PageResponse<ExpertArticleResponse> getQueue(
      AuthenticatedAccount moderator, ExpertArticleKbStatus kbStatus, Pageable pageable) {
    return responseAssembler.toPage(
        articleRepository.findKnowledgeBaseQueue(
            ExpertArticleStatus.PUBLISHED,
            kbStatus,
            PageRequest.of(pageable.getPageNumber(), pageable.getPageSize())),
        moderator);
  }

  /** BR-12, BR-29: chỉ bài đang hiển thị và chờ duyệt; domain ai lập chỉ mục sau khi commit. */
  @Override
  @Transactional
  public ExpertArticleResponse approve(
      AuthenticatedAccount moderator, Long articleId, ApproveExpertArticleRequest request) {
    ExpertArticle article = requirePending(articleId, request.version());
    review(
        article,
        moderator,
        ExpertArticleKbStatus.APPROVED,
        null,
        AuditAction.EXPERT_ARTICLE_KB_APPROVED);
    eventPublisher.publishEvent(
        new ExpertArticleKnowledgeBaseChangedEvent(articleId, Action.INDEX));
    notifyAuthor(
        article,
        "Bài viết đã được duyệt vào Knowledge Base",
        "Bài \"" + article.getTitle() + "\" đã được duyệt, chatbot có thể trích dẫn bài này.");
    return responseAssembler.toDetail(article, moderator);
  }

  @Override
  @Transactional
  public ExpertArticleResponse reject(
      AuthenticatedAccount moderator, Long articleId, RejectExpertArticleRequest request) {
    String reason = request.reason().strip();
    if (reason.codePointCount(0, reason.length()) < MIN_REASON_LENGTH) {
      throw CommunityErrors.field("reason", "Lý do từ chối từ 10 tới 500 ký tự.");
    }
    ExpertArticle article = requirePending(articleId, request.version());
    review(
        article,
        moderator,
        ExpertArticleKbStatus.REJECTED,
        reason,
        AuditAction.EXPERT_ARTICLE_KB_REJECTED);
    notifyAuthor(
        article,
        "Bài viết chưa được duyệt vào Knowledge Base",
        "Bài \""
            + article.getTitle()
            + "\" chưa được duyệt vào Knowledge Base. Bài vẫn hiển thị công khai; bạn có thể xem lý"
            + " do trong danh sách bài của mình, sửa và đề xuất lại.");
    return responseAssembler.toDetail(article, moderator);
  }

  /** BR-29: bài rút khỏi Knowledge Base thì chatbot không còn trích. */
  @Override
  @Transactional
  public ExpertArticleResponse withdraw(AuthenticatedAccount moderator, Long articleId) {
    ExpertArticle article = requireArticle(articleId);
    if (article.getKbStatus() != ExpertArticleKbStatus.APPROVED) {
      throw invalidState("Chỉ rút được bài đang ở trong Knowledge Base.");
    }
    review(
        article,
        moderator,
        ExpertArticleKbStatus.WITHDRAWN,
        null,
        AuditAction.EXPERT_ARTICLE_KB_WITHDRAWN);
    eventPublisher.publishEvent(
        new ExpertArticleKnowledgeBaseChangedEvent(articleId, Action.REMOVE));
    return responseAssembler.toDetail(article, moderator);
  }

  private ExpertArticle requireArticle(Long articleId) {
    return articleRepository
        .findByIdForUpdate(articleId)
        .orElseThrow(
            () ->
                new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Không tìm thấy bài viết."));
  }

  /**
   * Bài còn chờ duyệt và đúng bản Moderator đã đọc. Dòng đang bị khoá nên tác giả không sửa chen
   * vào được sau khi so {@code version}.
   */
  private ExpertArticle requirePending(Long articleId, Integer version) {
    ExpertArticle article = requireArticle(articleId);
    if (article.getStatus() != ExpertArticleStatus.PUBLISHED
        || article.getKbStatus() != ExpertArticleKbStatus.PENDING_REVIEW) {
      throw invalidState("Bài viết không còn chờ duyệt vào Knowledge Base.");
    }
    if (!article.getVersion().equals(version)) {
      throw invalidState(
          "Bài viết đã được tác giả sửa sau khi bạn mở. Vui lòng tải lại và đọc bản mới.");
    }
    return article;
  }

  /** BR-32: đổi trạng thái và ghi audit trong cùng transaction. */
  private void review(
      ExpertArticle article,
      AuthenticatedAccount moderator,
      ExpertArticleKbStatus result,
      String reason,
      AuditAction auditAction) {
    Map<String, Object> before = Map.of("kbStatus", article.getKbStatus().name());
    article.reviewForKnowledgeBase(result, moderator.id(), clock.instant(), reason);
    articleRepository.saveAndFlush(article);
    Map<String, Object> after = new HashMap<>();
    after.put("kbStatus", result.name());
    if (reason != null) {
      after.put("rejectionReason", reason);
    }
    auditLogService.recordSuccess(
        new AuditEntry(
            auditAction, AuditTargetType.EXPERT_ARTICLE, article.getId(), null, before, after));
  }

  private void notifyAuthor(ExpertArticle article, String title, String body) {
    eventPublisher.publishEvent(
        new NotificationEvent(
            article.getAuthorAccountId(), NotificationType.COMMUNITY, title, body, null));
  }

  private static BusinessException invalidState(String message) {
    return new BusinessException(ErrorCode.ARTICLE_KB_REVIEW_INVALID, message);
  }
}
