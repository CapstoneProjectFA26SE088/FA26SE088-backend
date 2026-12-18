package com.fa26se088.filmlink.service.community.impl;

import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.request.SaveExpertArticleRequest;
import com.fa26se088.filmlink.dto.community.response.ExpertArticleResponse;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.community.ExpertArticle;
import com.fa26se088.filmlink.entity.community.enums.ExpertArticleCategory;
import com.fa26se088.filmlink.entity.community.enums.ExpertArticleKbStatus;
import com.fa26se088.filmlink.entity.community.enums.ExpertArticleStatus;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.repository.community.ExpertArticleRepository;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.community.ExpertArticleService;
import com.fa26se088.filmlink.service.community.event.ExpertArticleKnowledgeBaseChangedEvent;
import com.fa26se088.filmlink.service.community.event.ExpertArticleKnowledgeBaseChangedEvent.Action;
import com.fa26se088.filmlink.utils.PageableUtils;
import java.time.Clock;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ExpertArticleServiceImpl implements ExpertArticleService {

  /** UC42: độ dài tối thiểu sau khi bỏ khoảng trắng hai đầu ({@code ck_expert_articles_title}). */
  static final int MIN_TITLE_LENGTH = 10;

  /** UC42: độ dài tối thiểu sau khi bỏ khoảng trắng ({@code ck_expert_articles_content}). */
  static final int MIN_CONTENT_LENGTH = 100;

  /** HD-02: tiêu đề bài tối đa 200 ký tự nên từ khoá dài hơn không bao giờ khớp. */
  static final int MAX_QUERY_LENGTH = 200;

  private final ExpertArticleRepository articleRepository;
  private final ExpertArticleResponseAssembler responseAssembler;
  private final AuditLogService auditLogService;
  private final ApplicationEventPublisher eventPublisher;
  private final Clock clock;

  /** BR-12: bài hiện công khai ngay, chưa vào Knowledge Base. */
  @Override
  @Transactional
  public ExpertArticleResponse create(
      AuthenticatedAccount account, SaveExpertArticleRequest request) {
    ExpertArticle article = new ExpertArticle();
    article.setAuthorAccountId(account.id());
    applyContent(article, request);
    articleRepository.saveAndFlush(article);
    return responseAssembler.toDetail(article, account);
  }

  /**
   * BR-12, BR-29: nội dung đã duyệt bị sửa thì bài tự về {@code PENDING_REVIEW} và rời Knowledge
   * Base cho tới khi duyệt lại. Bài đang bị ẩn hoặc đã gỡ → 404.
   */
  @Override
  @Transactional
  public ExpertArticleResponse update(
      AuthenticatedAccount account, Long articleId, SaveExpertArticleRequest request) {
    ExpertArticle article = requireOwnArticle(account.id(), articleId);
    if (article.getStatus() != ExpertArticleStatus.PUBLISHED) {
      throw articleNotFound();
    }
    applyContent(article, request);
    if (article.getKbStatus() == ExpertArticleKbStatus.APPROVED) {
      article.submitToKnowledgeBase(clock.instant());
      publishRemoved(articleId);
    }
    articleRepository.saveAndFlush(article);
    return responseAssembler.toDetail(article, account);
  }

  /** CR-15, BR-29: gỡ bằng cách đổi trạng thái; bài trong Knowledge Base thì rút luôn. */
  @Override
  @Transactional
  public void remove(Long accountId, Long articleId) {
    ExpertArticle article = requireOwnArticle(accountId, articleId);
    if (article.getStatus() == ExpertArticleStatus.REMOVED) {
      return;
    }
    Map<String, Object> before = statuses(article);
    article.setStatus(ExpertArticleStatus.REMOVED);
    if (article.getKbStatus() == ExpertArticleKbStatus.APPROVED) {
      article.reviewForKnowledgeBase(
          ExpertArticleKbStatus.WITHDRAWN,
          article.getKbReviewedByAccountId(),
          article.getKbReviewedAt(),
          null);
      publishRemoved(articleId);
    }
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.EXPERT_ARTICLE_REMOVED,
            AuditTargetType.EXPERT_ARTICLE,
            articleId,
            null,
            before,
            statuses(article)));
  }

  /** BR-12: chỉ bài đang hiển thị và không chờ duyệt / chưa ở trong Knowledge Base. */
  @Override
  @Transactional
  public ExpertArticleResponse submitToKnowledgeBase(
      AuthenticatedAccount account, Long articleId) {
    ExpertArticle article = requireOwnArticle(account.id(), articleId);
    if (article.getStatus() != ExpertArticleStatus.PUBLISHED
        || article.getKbStatus() == ExpertArticleKbStatus.PENDING_REVIEW
        || article.getKbStatus() == ExpertArticleKbStatus.APPROVED) {
      throw new BusinessException(
          ErrorCode.ARTICLE_KB_SUBMISSION_INVALID,
          "Chỉ đề xuất được bài đang hiển thị, không chờ duyệt và chưa ở trong Knowledge Base.");
    }
    article.submitToKnowledgeBase(clock.instant());
    articleRepository.saveAndFlush(article);
    return responseAssembler.toDetail(article, account);
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<ExpertArticleResponse> getMyArticles(
      AuthenticatedAccount account, Pageable pageable) {
    return responseAssembler.toPage(
        articleRepository.findByAuthor(account.id(), PageableUtils.unsorted(pageable)), account);
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<ExpertArticleResponse> getPublicArticles(
      AuthenticatedAccount viewer,
      ExpertArticleCategory category,
      String query,
      Pageable pageable) {
    return responseAssembler.toPage(
        articleRepository.search(
            ExpertArticleStatus.PUBLISHED,
            category,
            titlePattern(query),
            PageableUtils.unsorted(pageable)),
        viewer);
  }

  @Override
  @Transactional(readOnly = true)
  public ExpertArticleResponse getPublicArticle(AuthenticatedAccount viewer, Long articleId) {
    return articleRepository
        .findByIdAndStatus(articleId, ExpertArticleStatus.PUBLISHED)
        .map(article -> responseAssembler.toDetail(article, viewer))
        .orElseThrow(ExpertArticleServiceImpl::articleNotFound);
  }

  private ExpertArticle requireOwnArticle(Long accountId, Long articleId) {
    return articleRepository
        .findByIdForUpdate(articleId)
        .filter(article -> article.getAuthorAccountId().equals(accountId))
        .orElseThrow(ExpertArticleServiceImpl::articleNotFound);
  }

  private static void applyContent(ExpertArticle article, SaveExpertArticleRequest request) {
    article.setTitle(
        requireMinLength(
            "title", request.title(), MIN_TITLE_LENGTH, "Tiêu đề từ 10 tới 200 ký tự."));
    article.setCategory(request.category());
    article.setContent(
        requireMinLength(
            "content",
            request.content(),
            MIN_CONTENT_LENGTH,
            "Nội dung từ 100 tới 30000 ký tự."));
  }

  /** Đếm theo code point như {@code char_length} của PostgreSQL. */
  private static String requireMinLength(String field, String value, int min, String message) {
    String stripped = value.strip();
    if (stripped.codePointCount(0, stripped.length()) < min) {
      throw CommunityErrors.field(field, message);
    }
    return stripped;
  }

  private void publishRemoved(Long articleId) {
    eventPublisher.publishEvent(
        new ExpertArticleKnowledgeBaseChangedEvent(articleId, Action.REMOVE));
  }

  private static Map<String, Object> statuses(ExpertArticle article) {
    return Map.of(
        "status", article.getStatus().name(), "kbStatus", article.getKbStatus().name());
  }

  private static String titlePattern(String query) {
    if (query == null || query.isBlank()) {
      return "%";
    }
    if (query.length() > MAX_QUERY_LENGTH || query.indexOf('\0') >= 0) {
      throw CommunityErrors.field(
          "q", "Từ khoá tối đa " + MAX_QUERY_LENGTH + " ký tự và không có ký tự đặc biệt ẩn.");
    }
    String escaped =
        query
            .strip()
            .toLowerCase(Locale.ROOT)
            .replace("!", "!!")
            .replace("%", "!%")
            .replace("_", "!_");
    return "%" + escaped + "%";
  }

  private static BusinessException articleNotFound() {
    return new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Không tìm thấy bài viết.");
  }
}
