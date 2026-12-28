package com.fa26se088.filmlink.service.community.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.client.storage.StoragePurpose;
import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.community.request.CreateLabReviewRequest;
import com.fa26se088.filmlink.dto.community.request.ReplyLabReviewRequest;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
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
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.community.impl.CommunityProfileReader.AuthorProfile;
import com.fa26se088.filmlink.service.community.impl.CommunityProfileReader.LabProfile;
import com.fa26se088.filmlink.service.community.impl.ReviewableOrderReader.ReviewableOrder;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.multipart.MultipartFile;

/**
 * UC37, BR-33: đánh giá lab ({@link LabReviewServiceImpl#create}, Report 5: Func133); UC38: chủ lab
 * trả lời ({@link LabReviewServiceImpl#reply}, Func134). Mọi dependency là mock.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LabReviewServiceImplTest {

  private static final Instant NOW = Instant.parse("2026-12-23T03:00:00Z");
  private static final long PHOTOGRAPHER_ID = 10L;
  private static final long OTHER_USER_ID = 20L;
  private static final long OWNER_ID = 30L;
  private static final long LAB_ID = 7L;
  private static final long ORDER_ID = 112L;
  private static final long REVIEW_ID = 400L;
  private static final String CONTENT = "Scan rất nét, màu đẹp, trả phim đúng hẹn.";

  @Mock private LabReviewRepository labReviewRepository;
  @Mock private LabReviewPhotoRepository labReviewPhotoRepository;
  @Mock private ReviewableOrderReader orderReader;
  @Mock private CommunityProfileReader profileReader;
  @Mock private CommunityImageStore imageStore;
  @Mock private StorageClient storageClient;
  @Mock private LabReviewMapper labReviewMapper;
  @Mock private LabAccessService labAccessService;
  @Mock private FilmLabService filmLabService;
  @Mock private SystemParameterService systemParameterService;
  @Mock private AuditLogService auditLogService;
  @Mock private ApplicationEventPublisher eventPublisher;

  private LabReviewServiceImpl service;

  @BeforeEach
  void setUp() {
    service =
        new LabReviewServiceImpl(
            labReviewRepository,
            labReviewPhotoRepository,
            orderReader,
            profileReader,
            imageStore,
            storageClient,
            labReviewMapper,
            labAccessService,
            filmLabService,
            systemParameterService,
            auditLogService,
            eventPublisher,
            Clock.fixed(NOW, ZoneOffset.UTC));
    givenOrder(ServiceOrderStatus.CLOSED);
    when(labReviewRepository.saveAndFlush(any(LabReview.class)))
        .thenAnswer(
            inv -> {
              LabReview review = inv.getArgument(0);
              ReflectionTestUtils.setField(review, "id", REVIEW_ID);
              ReflectionTestUtils.setField(review, "createdAt", NOW);
              return review;
            });
    when(imageStore.uploadAll(eq(StoragePurpose.LAB_REVIEW_PHOTO), anyString(), anyList()))
        .thenAnswer(
            inv ->
                IntStream.rangeClosed(1, inv.<List<?>>getArgument(2).size())
                    .mapToObj(i -> "review/" + i + ".jpg")
                    .toList());
    when(profileReader.findLabs(anyCollection()))
        .thenReturn(Map.of(LAB_ID, new LabProfile(LAB_ID, "Lab Phim Sài Gòn", OWNER_ID)));
    when(profileReader.findAuthors(anyCollection()))
        .thenReturn(
            Map.of(
                PHOTOGRAPHER_ID,
                new AuthorProfile(
                    PHOTOGRAPHER_ID,
                    "Test Photographer",
                    null,
                    UserAccountRole.PHOTOGRAPHER,
                    true)));
    when(systemParameterService.getInteger(SystemParameterKey.LAB_REVIEW_EDIT_DAYS))
        .thenReturn(7);
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    lab.setLabName("Lab Phim Sài Gòn");
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);
  }

  // ---------------------------------------------------------------- Func133 create

  @Test
  @DisplayName("Func133-UTCID01 create a 5 star review with 2 photos and notify the lab owner")
  void create_fiveStarsWithPhotos_savesAuditsAndNotifies() {
    create(5, CONTENT, photos(2));

    LabReview review = savedReview();
    assertThat(review.getServiceOrderId()).isEqualTo(ORDER_ID);
    assertThat(review.getFilmLabId()).isEqualTo(LAB_ID);
    assertThat(review.getAuthorAccountId()).isEqualTo(PHOTOGRAPHER_ID);
    assertThat(review.getRating()).isEqualTo((short) 5);
    assertThat(review.getContent()).isEqualTo(CONTENT);
    assertThat(savedPhotos())
        .extracting(LabReviewPhoto::getDisplayOrder)
        .containsExactly((short) 1, (short) 2);
    assertThat(singleAudit().action()).isEqualTo(AuditAction.LAB_REVIEW_CREATED);
    assertThat(singleAudit().after()).containsEntry("rating", 5).containsEntry("photoCount", 2);
    assertThat(singleNotification().accountId()).isEqualTo(OWNER_ID);
    assertThat(singleNotification().type()).isEqualTo(NotificationType.COMMUNITY);
    assertThat(singleNotification().body()).contains("5/5 sao", "SO261223112");
  }

  @Test
  @DisplayName("Func133-UTCID02 create a 1 star review without photos stores no photo")
  void create_oneStarWithoutPhotos_storesNoPhoto() {
    create(1, CONTENT, null);

    assertThat(savedReview().getRating()).isEqualTo((short) 1);
    verifyNoInteractions(imageStore);
    verify(labReviewPhotoRepository, never()).save(any());
    assertThat(singleNotification().title()).contains("1 sao");
  }

  @Test
  @DisplayName("Func133-UTCID03 create with exactly 20 characters after trimming is allowed")
  void create_twentyCharacters_isAllowed() {
    create(4, "  " + "a".repeat(20) + "  ", List.of());

    assertThat(savedReview().getContent()).isEqualTo("a".repeat(20));
  }

  @Test
  @DisplayName("Func133-UTCID04 create with 5 photos, the maximum, is allowed")
  void create_fivePhotos_isAllowed() {
    create(4, CONTENT, photos(5));

    assertThat(savedPhotos()).hasSize(5);
  }

  @Test
  @DisplayName("Func133-UTCID05 create with 19 characters after trimming is VALIDATION_ERROR")
  void create_nineteenCharacters_isInvalid() {
    assertCreateRefused("  " + "a".repeat(19) + "  ", List.of(), ErrorCode.VALIDATION_ERROR);
  }

  @Test
  @DisplayName("Func133-UTCID06 create with 6 photos is VALIDATION_ERROR")
  void create_sixPhotos_isInvalid() {
    assertCreateRefused(CONTENT, photos(6), ErrorCode.VALIDATION_ERROR);
  }

  @Test
  @DisplayName("Func133-UTCID07 create for an order of another photographer is ORDER_NOT_FOUND")
  void create_notOrderOwner_isNotFound() {
    assertError(
        () ->
            service.create(
                OTHER_USER_ID, ORDER_ID, new CreateLabReviewRequest(5, CONTENT), List.of()),
        ErrorCode.ORDER_NOT_FOUND);
    assertNothingWritten();
  }

  @Test
  @DisplayName("Func133-UTCID08 create for a delivered but not closed order is not eligible")
  void create_deliveredOrder_isNotEligible() {
    givenOrder(ServiceOrderStatus.DELIVERED);

    assertCreateRefused(CONTENT, List.of(), ErrorCode.REVIEW_ORDER_NOT_ELIGIBLE);
  }

  @Test
  @DisplayName("Func133-UTCID09 create for a cancelled order is REVIEW_ORDER_NOT_ELIGIBLE")
  void create_cancelledOrder_isNotEligible() {
    givenOrder(ServiceOrderStatus.CANCELLED);

    assertCreateRefused(CONTENT, List.of(), ErrorCode.REVIEW_ORDER_NOT_ELIGIBLE);
  }

  @Test
  @DisplayName("Func133-UTCID10 create a second review of the same order is refused")
  void create_alreadyReviewed_isRefused() {
    when(labReviewRepository.existsByServiceOrderId(ORDER_ID)).thenReturn(true);

    assertCreateRefused(CONTENT, List.of(), ErrorCode.REVIEW_ALREADY_EXISTS);
  }

  @Test
  @DisplayName("Func133-UTCID11 create that loses a concurrent race is REVIEW_ALREADY_EXISTS")
  void create_concurrentDuplicate_isRefused() {
    when(labReviewRepository.saveAndFlush(any(LabReview.class)))
        .thenThrow(new DataIntegrityViolationException("uq_lab_reviews_order"));

    assertError(() -> create(5, CONTENT, photos(1)), ErrorCode.REVIEW_ALREADY_EXISTS);
    verifyNoInteractions(imageStore, auditLogService, eventPublisher);
  }

  // ---------------------------------------------------------------- Func134 reply

  @Test
  @DisplayName("Func134-UTCID01 reply for the first time saves it and notifies the reviewer")
  void reply_firstTime_savesAndNotifies() {
    LabReview review = givenReview(LAB_ID, ContentStatus.VISIBLE);

    reply(OWNER_ID, "  Cảm ơn bạn!  ");

    assertThat(review.getLabReply()).isEqualTo("Cảm ơn bạn!");
    assertThat(review.getLabRepliedAt()).isEqualTo(NOW);
    verify(labReviewRepository).saveAndFlush(review);
    assertThat(singleAudit().action()).isEqualTo(AuditAction.LAB_REVIEW_REPLIED);
    assertThat(singleAudit().before()).containsEntry("replied", false);
    assertThat(singleNotification().accountId()).isEqualTo(PHOTOGRAPHER_ID);
    assertThat(singleNotification().body()).contains("Lab Phim Sài Gòn");
  }

  @Test
  @DisplayName("Func134-UTCID02 reply again replaces the text without a new notification")
  void reply_again_updatesSilently() {
    LabReview review = givenReview(LAB_ID, ContentStatus.VISIBLE);
    review.setLabReply("Câu trả lời cũ");
    review.setLabRepliedAt(NOW.minusSeconds(3600));

    reply(OWNER_ID, "Câu trả lời mới");

    assertThat(review.getLabReply()).isEqualTo("Câu trả lời mới");
    assertThat(review.getLabRepliedAt()).isEqualTo(NOW);
    assertThat(singleAudit().before()).containsEntry("replied", true);
    verifyNoInteractions(eventPublisher);
  }

  @Test
  @DisplayName("Func134-UTCID03 reply trims a 1 character reply before saving")
  void reply_oneCharacter_isTrimmed() {
    LabReview review = givenReview(LAB_ID, ContentStatus.VISIBLE);

    reply(OWNER_ID, "  a ");

    assertThat(review.getLabReply()).isEqualTo("a");
  }

  @Test
  @DisplayName("Func134-UTCID04 reply to a review of another lab is REVIEW_NOT_FOUND")
  void reply_reviewOfOtherLab_isNotFound() {
    LabReview review = givenReview(8L, ContentStatus.VISIBLE);

    assertReplyRefused(ErrorCode.REVIEW_NOT_FOUND);
    assertThat(review.getLabReply()).isNull();
  }

  @Test
  @DisplayName("Func134-UTCID05 reply to a review that does not exist is REVIEW_NOT_FOUND")
  void reply_reviewMissing_isNotFound() {
    assertReplyRefused(ErrorCode.REVIEW_NOT_FOUND);
  }

  @Test
  @DisplayName("Func134-UTCID06 reply to a hidden review is REVIEW_NOT_VISIBLE")
  void reply_hiddenReview_isRefused() {
    LabReview review = givenReview(LAB_ID, ContentStatus.HIDDEN);

    assertReplyRefused(ErrorCode.REVIEW_NOT_VISIBLE);
    assertThat(review.getLabReply()).isNull();
  }

  @Test
  @DisplayName("Func134-UTCID07 reply by an account that owns no lab is LAB_NOT_FOUND")
  void reply_callerWithoutLab_isLabNotFound() {
    givenReview(LAB_ID, ContentStatus.VISIBLE);
    when(labAccessService.requireOwnedLab(OTHER_USER_ID))
        .thenThrow(new BusinessException(ErrorCode.LAB_NOT_FOUND, "Không tìm thấy Film Lab."));

    assertError(() -> reply(OTHER_USER_ID, "Cảm ơn bạn!"), ErrorCode.LAB_NOT_FOUND);
    assertNothingWritten();
  }

  // --- helpers ---

  private void create(int rating, String content, List<MultipartFile> photos) {
    service.create(
        PHOTOGRAPHER_ID, ORDER_ID, new CreateLabReviewRequest(rating, content), photos);
  }

  private void reply(long callerId, String text) {
    service.reply(callerId, REVIEW_ID, new ReplyLabReviewRequest(text));
  }

  private void givenOrder(ServiceOrderStatus status) {
    when(orderReader.findOwned(ORDER_ID, PHOTOGRAPHER_ID))
        .thenReturn(Optional.of(new ReviewableOrder(ORDER_ID, "SO261223112", LAB_ID, status)));
  }

  private LabReview givenReview(long labId, ContentStatus status) {
    LabReview review = new LabReview();
    ReflectionTestUtils.setField(review, "id", REVIEW_ID);
    ReflectionTestUtils.setField(review, "createdAt", NOW.minus(Duration.ofDays(1)));
    review.setServiceOrderId(ORDER_ID);
    review.setFilmLabId(labId);
    review.setAuthorAccountId(PHOTOGRAPHER_ID);
    review.setRating((short) 5);
    review.setContent(CONTENT);
    review.setStatus(status);
    when(labReviewRepository.findByIdForUpdate(REVIEW_ID)).thenReturn(Optional.of(review));
    return review;
  }

  private void assertCreateRefused(
      String content, List<MultipartFile> photos, ErrorCode expected) {
    assertError(() -> create(5, content, photos), expected);
    assertNothingWritten();
  }

  private void assertReplyRefused(ErrorCode expected) {
    assertError(() -> reply(OWNER_ID, "Cảm ơn bạn!"), expected);
    assertNothingWritten();
  }

  private static void assertError(Runnable call, ErrorCode expected) {
    assertThatThrownBy(call::run)
        .isInstanceOfSatisfying(
            BusinessException.class, ex -> assertThat(ex.getErrorCode()).isEqualTo(expected));
  }

  private void assertNothingWritten() {
    verify(labReviewRepository, never()).saveAndFlush(any());
    verifyNoInteractions(imageStore, auditLogService, eventPublisher);
  }

  private LabReview savedReview() {
    ArgumentCaptor<LabReview> review = ArgumentCaptor.forClass(LabReview.class);
    verify(labReviewRepository).saveAndFlush(review.capture());
    return review.getValue();
  }

  private List<LabReviewPhoto> savedPhotos() {
    ArgumentCaptor<LabReviewPhoto> photo = ArgumentCaptor.forClass(LabReviewPhoto.class);
    verify(labReviewPhotoRepository, atLeast(1)).save(photo.capture());
    return photo.getAllValues();
  }

  private AuditEntry singleAudit() {
    ArgumentCaptor<AuditEntry> audit = ArgumentCaptor.forClass(AuditEntry.class);
    verify(auditLogService).recordSuccess(audit.capture());
    return audit.getValue();
  }

  private NotificationEvent singleNotification() {
    ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
    verify(eventPublisher).publishEvent(event.capture());
    return (NotificationEvent) event.getValue();
  }

  private static List<MultipartFile> photos(int count) {
    return IntStream.range(0, count)
        .<MultipartFile>mapToObj(
            i -> new MockMultipartFile("photos", i + ".jpg", "image/jpeg", new byte[] {1}))
        .toList();
  }
}
