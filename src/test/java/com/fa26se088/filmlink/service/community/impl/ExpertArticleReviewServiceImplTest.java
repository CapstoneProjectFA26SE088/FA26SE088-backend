package com.fa26se088.filmlink.service.community.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.community.request.ApproveExpertArticleRequest;
import com.fa26se088.filmlink.dto.community.request.RejectExpertArticleRequest;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.community.ExpertArticle;
import com.fa26se088.filmlink.entity.community.enums.ExpertArticleKbStatus;
import com.fa26se088.filmlink.entity.community.enums.ExpertArticleStatus;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.repository.community.ExpertArticleRepository;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.community.event.ExpertArticleKnowledgeBaseChangedEvent;
import com.fa26se088.filmlink.service.community.event.ExpertArticleKnowledgeBaseChangedEvent.Action;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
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
 * UC44, BR-12, BR-29: Moderator duyệt bài vào Knowledge Base ({@link
 * ExpertArticleReviewServiceImpl#approve}, Report 5: Func135) hoặc từ chối ({@link
 * ExpertArticleReviewServiceImpl#reject}, Func136). Mọi dependency là mock.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ExpertArticleReviewServiceImplTest {

  private static final Instant NOW = Instant.parse("2026-12-23T03:00:00Z");
  private static final long AUTHOR_ID = 15L;
  private static final long MODERATOR_ID = 40L;
  private static final long ARTICLE_ID = 500L;
  private static final int VERSION = 3;
  private static final String REASON = "Thiếu nguồn cho số liệu push phim";
  private static final AuthenticatedAccount MODERATOR =
      new AuthenticatedAccount(MODERATOR_ID, "moderator@example.com", UserAccountRole.MODERATOR);

  @Mock private ExpertArticleRepository articleRepository;
  @Mock private ExpertArticleResponseAssembler responseAssembler;
  @Mock private AuditLogService auditLogService;
  @Mock private ApplicationEventPublisher eventPublisher;

  private ExpertArticleReviewServiceImpl service;
  private ExpertArticle article;

  @BeforeEach
  void setUp() {
    service =
        new ExpertArticleReviewServiceImpl(
            articleRepository,
            responseAssembler,
            auditLogService,
            eventPublisher,
            Clock.fixed(NOW, ZoneOffset.UTC));
    article = new ExpertArticle();
    ReflectionTestUtils.setField(article, "id", ARTICLE_ID);
    ReflectionTestUtils.setField(article, "version", VERSION);
    article.setAuthorAccountId(AUTHOR_ID);
    article.setTitle("Hướng dẫn push phim đen trắng");
    article.submitToKnowledgeBase(NOW.minusSeconds(3600));
    when(articleRepository.findByIdForUpdate(ARTICLE_ID)).thenReturn(Optional.of(article));
  }

  // ---------------------------------------------------------------- Func135 approve

  @Test
  @DisplayName("Func135-UTCID01 approve a pending article indexes it and notifies the author")
  void approve_pendingArticle_indexesAndNotifies() {
    approve(ARTICLE_ID, VERSION);

    assertReviewed(ExpertArticleKbStatus.APPROVED, null);
    AuditEntry audit = singleAudit();
    assertThat(audit.action()).isEqualTo(AuditAction.EXPERT_ARTICLE_KB_APPROVED);
    assertThat(audit.before()).containsEntry("kbStatus", "PENDING_REVIEW");
    assertThat(audit.after()).containsEntry("kbStatus", "APPROVED");
    assertThat(publishedEvents())
        .hasSize(2)
        .contains(new ExpertArticleKnowledgeBaseChangedEvent(ARTICLE_ID, Action.INDEX));
    assertThat(authorNotification().title()).contains("đã được duyệt");
  }

  @Test
  @DisplayName("Func135-UTCID02 approve an article at version 0 is allowed")
  void approve_versionZero_isAllowed() {
    ReflectionTestUtils.setField(article, "version", 0);

    approve(ARTICLE_ID, 0);

    assertReviewed(ExpertArticleKbStatus.APPROVED, null);
  }

  @Test
  @DisplayName("Func135-UTCID03 approve an article that does not exist is RESOURCE_NOT_FOUND")
  void approve_articleMissing_isNotFound() {
    assertRefused(
        () -> approve(999L, VERSION),
        ErrorCode.RESOURCE_NOT_FOUND,
        ExpertArticleKbStatus.PENDING_REVIEW);
  }

  @Test
  @DisplayName("Func135-UTCID04 approve an article edited after it was opened is refused")
  void approve_staleVersion_isRefused() {
    assertRefused(
        () -> approve(ARTICLE_ID, VERSION - 1),
        ErrorCode.ARTICLE_KB_REVIEW_INVALID,
        ExpertArticleKbStatus.PENDING_REVIEW);
  }

  @Test
  @DisplayName("Func135-UTCID05 approve an already approved article is refused")
  void approve_alreadyApproved_isRefused() {
    ReflectionTestUtils.setField(article, "kbStatus", ExpertArticleKbStatus.APPROVED);

    assertRefused(
        () -> approve(ARTICLE_ID, VERSION),
        ErrorCode.ARTICLE_KB_REVIEW_INVALID,
        ExpertArticleKbStatus.APPROVED);
  }

  @Test
  @DisplayName("Func135-UTCID06 approve a pending article that was hidden is refused")
  void approve_hiddenArticle_isRefused() {
    article.setStatus(ExpertArticleStatus.HIDDEN);

    assertRefused(
        () -> approve(ARTICLE_ID, VERSION),
        ErrorCode.ARTICLE_KB_REVIEW_INVALID,
        ExpertArticleKbStatus.PENDING_REVIEW);
  }

  // ---------------------------------------------------------------- Func136 reject

  @Test
  @DisplayName("Func136-UTCID01 reject a pending article saves the reason and notifies")
  void reject_pendingArticle_savesReasonAndNotifies() {
    reject(ARTICLE_ID, VERSION, "  " + REASON + "  ");

    assertReviewed(ExpertArticleKbStatus.REJECTED, REASON);
    assertThat(article.getStatus()).isEqualTo(ExpertArticleStatus.PUBLISHED);
    AuditEntry audit = singleAudit();
    assertThat(audit.action()).isEqualTo(AuditAction.EXPERT_ARTICLE_KB_REJECTED);
    assertThat(audit.after())
        .containsEntry("kbStatus", "REJECTED")
        .containsEntry("rejectionReason", REASON);
    assertThat(publishedEvents()).hasSize(1);
    assertThat(authorNotification().title()).contains("chưa được duyệt");
  }

  @Test
  @DisplayName("Func136-UTCID02 reject with a 10 character reason after trimming is allowed")
  void reject_tenCharacterReason_isAllowed() {
    reject(ARTICLE_ID, VERSION, " 1234567890 ");

    assertReviewed(ExpertArticleKbStatus.REJECTED, "1234567890");
  }

  @Test
  @DisplayName("Func136-UTCID03 reject with a 9 character reason after trimming is refused")
  void reject_nineCharacterReason_isInvalid() {
    assertRefused(
        () -> reject(ARTICLE_ID, VERSION, " 123456789 "),
        ErrorCode.VALIDATION_ERROR,
        ExpertArticleKbStatus.PENDING_REVIEW);
  }

  @Test
  @DisplayName("Func136-UTCID04 reject an article that does not exist is RESOURCE_NOT_FOUND")
  void reject_articleMissing_isNotFound() {
    assertRefused(
        () -> reject(999L, VERSION, REASON),
        ErrorCode.RESOURCE_NOT_FOUND,
        ExpertArticleKbStatus.PENDING_REVIEW);
  }

  @Test
  @DisplayName("Func136-UTCID05 reject an article edited after it was opened is refused")
  void reject_staleVersion_isRefused() {
    assertRefused(
        () -> reject(ARTICLE_ID, VERSION - 1, REASON),
        ErrorCode.ARTICLE_KB_REVIEW_INVALID,
        ExpertArticleKbStatus.PENDING_REVIEW);
  }

  @Test
  @DisplayName("Func136-UTCID06 reject an article that is no longer pending is refused")
  void reject_alreadyApproved_isRefused() {
    ReflectionTestUtils.setField(article, "kbStatus", ExpertArticleKbStatus.APPROVED);

    assertRefused(
        () -> reject(ARTICLE_ID, VERSION, REASON),
        ErrorCode.ARTICLE_KB_REVIEW_INVALID,
        ExpertArticleKbStatus.APPROVED);
  }

  // --- helpers ---

  private void approve(long articleId, int version) {
    service.approve(MODERATOR, articleId, new ApproveExpertArticleRequest(version));
  }

  private void reject(long articleId, int version, String reason) {
    service.reject(MODERATOR, articleId, new RejectExpertArticleRequest(version, reason));
  }

  private void assertReviewed(ExpertArticleKbStatus expected, String rejectionReason) {
    assertThat(article.getKbStatus()).isEqualTo(expected);
    assertThat(article.getKbReviewedByAccountId()).isEqualTo(MODERATOR_ID);
    assertThat(article.getKbReviewedAt()).isEqualTo(NOW);
    assertThat(article.getKbRejectionReason()).isEqualTo(rejectionReason);
    verify(articleRepository).saveAndFlush(article);
  }

  private void assertRefused(
      Runnable call, ErrorCode expected, ExpertArticleKbStatus unchanged) {
    assertThatThrownBy(call::run)
        .isInstanceOfSatisfying(
            BusinessException.class, ex -> assertThat(ex.getErrorCode()).isEqualTo(expected));
    assertThat(article.getKbStatus()).isEqualTo(unchanged);
    verify(articleRepository, never()).saveAndFlush(any());
    verifyNoInteractions(auditLogService, eventPublisher);
  }

  private AuditEntry singleAudit() {
    ArgumentCaptor<AuditEntry> audit = ArgumentCaptor.forClass(AuditEntry.class);
    verify(auditLogService).recordSuccess(audit.capture());
    return audit.getValue();
  }

  private List<Object> publishedEvents() {
    ArgumentCaptor<Object> events = ArgumentCaptor.forClass(Object.class);
    verify(eventPublisher, atLeast(0)).publishEvent(events.capture());
    return events.getAllValues();
  }

  private NotificationEvent authorNotification() {
    List<NotificationEvent> found =
        publishedEvents().stream()
            .filter(NotificationEvent.class::isInstance)
            .map(NotificationEvent.class::cast)
            .toList();
    assertThat(found).hasSize(1);
    assertThat(found.getFirst().accountId()).isEqualTo(AUTHOR_ID);
    return found.getFirst();
  }
}
