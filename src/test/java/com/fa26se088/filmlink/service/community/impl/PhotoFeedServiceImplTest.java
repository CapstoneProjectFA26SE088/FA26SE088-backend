package com.fa26se088.filmlink.service.community.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.client.storage.StoragePurpose;
import com.fa26se088.filmlink.dto.community.request.SaveFeedPostRequest;
import com.fa26se088.filmlink.dto.lab.response.OrderingFilmLabResponse;
import com.fa26se088.filmlink.dto.masterdata.response.FilmStockResponse;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.community.PhotoFeedPost;
import com.fa26se088.filmlink.entity.community.PhotoFeedPostImage;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fa26se088.filmlink.entity.lab.FilmLab;
import com.fa26se088.filmlink.entity.masterdata.enums.CatalogStatus;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.community.PhotoFeedMapper;
import com.fa26se088.filmlink.repository.community.CommentRepository;
import com.fa26se088.filmlink.repository.community.PhotoFeedPostImageRepository;
import com.fa26se088.filmlink.repository.community.PhotoFeedPostRepository;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.community.impl.CommunityProfileReader.AuthorProfile;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.masterdata.MasterdataService;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.multipart.MultipartFile;

/**
 * UC39: đăng bài Photo Feed ({@link PhotoFeedServiceImpl#create}). Report 5: Func132. Mọi
 * dependency là mock; kho ảnh trả key {@code feed/1.jpg}, {@code feed/2.jpg}…
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PhotoFeedServiceImplTest {

  private static final long PHOTOGRAPHER_ID = 10L;
  private static final long OWNER_ID = 30L;
  private static final long OWN_LAB_ID = 7L;
  private static final long OTHER_LAB_ID = 8L;
  private static final long POST_ID = 200L;
  private static final long ACTIVE_STOCK_ID = 5L;
  private static final long INACTIVE_STOCK_ID = 6L;
  private static final AuthenticatedAccount PHOTOGRAPHER =
      new AuthenticatedAccount(
          PHOTOGRAPHER_ID, "photographer@example.com", UserAccountRole.PHOTOGRAPHER);
  private static final AuthenticatedAccount LAB_OWNER =
      new AuthenticatedAccount(OWNER_ID, "owner@example.com", UserAccountRole.FILM_LAB_OWNER);

  @Mock private PhotoFeedPostRepository postRepository;
  @Mock private PhotoFeedPostImageRepository imageRepository;
  @Mock private CommentRepository commentRepository;
  @Mock private CommunityProfileReader profileReader;
  @Mock private CommunityImageStore imageStore;
  @Mock private StorageClient storageClient;
  @Mock private PhotoFeedMapper photoFeedMapper;
  @Mock private LabAccessService labAccessService;
  @Mock private FilmLabService filmLabService;
  @Mock private MasterdataService masterdataService;
  @Mock private AuditLogService auditLogService;
  @Mock private ApplicationEventPublisher eventPublisher;

  private PhotoFeedServiceImpl service;

  @BeforeEach
  void setUp() {
    service =
        new PhotoFeedServiceImpl(
            postRepository,
            imageRepository,
            commentRepository,
            profileReader,
            imageStore,
            storageClient,
            photoFeedMapper,
            labAccessService,
            filmLabService,
            masterdataService,
            auditLogService,
            eventPublisher);
    when(postRepository.saveAndFlush(any(PhotoFeedPost.class)))
        .thenAnswer(
            inv -> {
              PhotoFeedPost post = inv.getArgument(0);
              ReflectionTestUtils.setField(post, "id", POST_ID);
              return post;
            });
    when(imageStore.uploadAll(eq(StoragePurpose.FEED_PHOTO), anyString(), anyList()))
        .thenAnswer(
            inv ->
                IntStream.rangeClosed(1, inv.<List<?>>getArgument(2).size())
                    .mapToObj(i -> "feed/" + i + ".jpg")
                    .toList());
    when(profileReader.findAuthors(anyCollection()))
        .thenReturn(
            Map.of(
                PHOTOGRAPHER_ID, author(PHOTOGRAPHER_ID, UserAccountRole.PHOTOGRAPHER),
                OWNER_ID, author(OWNER_ID, UserAccountRole.FILM_LAB_OWNER)));
    when(masterdataService.findFilmStock(ACTIVE_STOCK_ID))
        .thenReturn(Optional.of(stock(ACTIVE_STOCK_ID, CatalogStatus.ACTIVE)));
    when(masterdataService.findFilmStock(INACTIVE_STOCK_ID))
        .thenReturn(Optional.of(stock(INACTIVE_STOCK_ID, CatalogStatus.DISCONTINUED)));
    when(filmLabService.getLabForOrdering(OTHER_LAB_ID))
        .thenReturn(new OrderingFilmLabResponse(OTHER_LAB_ID, 31L, "Lab Khác", true));
    FilmLab ownLab = new FilmLab();
    ReflectionTestUtils.setField(ownLab, "id", OWN_LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(ownLab);
  }

  @Test
  @DisplayName("Func132-UTCID01 create saves the post with its tags and 2 images in order")
  void create_twoImages_savesPostAndImages() {
    service.create(
        PHOTOGRAPHER,
        new SaveFeedPostRequest(
            "  Chiều Đà Lạt ", ACTIVE_STOCK_ID, null, "Nikon FM2", OTHER_LAB_ID),
        images(2));

    PhotoFeedPost post = savedPost();
    assertThat(post.getAuthorAccountId()).isEqualTo(PHOTOGRAPHER_ID);
    assertThat(post.getCaption()).isEqualTo("Chiều Đà Lạt");
    assertThat(post.getFilmStockId()).isEqualTo(ACTIVE_STOCK_ID);
    assertThat(post.getCamera()).isEqualTo("Nikon FM2");
    assertThat(post.getFilmLabId()).isEqualTo(OTHER_LAB_ID);
    assertThat(post.getStatus()).isEqualTo(ContentStatus.VISIBLE);
    List<PhotoFeedPostImage> images = savedImages();
    assertThat(images).extracting(PhotoFeedPostImage::getPhotoFeedPostId).containsOnly(POST_ID);
    assertThat(images)
        .extracting(PhotoFeedPostImage::getBlobKey)
        .containsExactly("feed/1.jpg", "feed/2.jpg");
    assertThat(images)
        .extracting(PhotoFeedPostImage::getDisplayOrder)
        .containsExactly((short) 1, (short) 2);
  }

  @Test
  @DisplayName("Func132-UTCID02 create by a lab owner always tags the owner's own lab")
  void create_byLabOwner_tagsOwnLab() {
    service.create(
        LAB_OWNER, new SaveFeedPostRequest("Mẫu scan", null, null, null, OTHER_LAB_ID), images(1));

    assertThat(savedPost().getFilmLabId()).isEqualTo(OWN_LAB_ID);
  }

  @Test
  @DisplayName("Func132-UTCID03 create with a free text film name keeps the trimmed name")
  void create_freeTextFilmName_isKept() {
    service.create(
        PHOTOGRAPHER,
        new SaveFeedPostRequest(null, null, " Phim cũ của ông ", null, null),
        images(1));

    assertThat(savedPost().getFilmStockId()).isNull();
    assertThat(savedPost().getFilmStockNameText()).isEqualTo("Phim cũ của ông");
  }

  @Test
  @DisplayName("Func132-UTCID04 create with 1 image and only blank text stores nulls")
  void create_oneImageBlankText_storesNulls() {
    service.create(
        PHOTOGRAPHER, new SaveFeedPostRequest("  ", null, " ", "", null), images(1));

    assertThat(savedPost().getCaption()).isNull();
    assertThat(savedPost().getFilmStockNameText()).isNull();
    assertThat(savedPost().getCamera()).isNull();
    assertThat(savedImages()).hasSize(1);
  }

  @Test
  @DisplayName("Func132-UTCID05 create with 10 images, the maximum, is allowed")
  void create_tenImages_isAllowed() {
    service.create(PHOTOGRAPHER, caption(), images(10));

    assertThat(savedImages())
        .hasSize(10)
        .last()
        .satisfies(image -> assertThat(image.getDisplayOrder()).isEqualTo((short) 10));
  }

  @Test
  @DisplayName("Func132-UTCID06 create without an image list is FEED_IMAGE_COUNT_INVALID")
  void create_nullImages_isInvalid() {
    assertRefused(caption(), null, ErrorCode.FEED_IMAGE_COUNT_INVALID);
  }

  @Test
  @DisplayName("Func132-UTCID07 create with 0 images is FEED_IMAGE_COUNT_INVALID")
  void create_zeroImages_isInvalid() {
    assertRefused(caption(), List.of(), ErrorCode.FEED_IMAGE_COUNT_INVALID);
  }

  @Test
  @DisplayName("Func132-UTCID08 create with 11 images is FEED_IMAGE_COUNT_INVALID")
  void create_elevenImages_isInvalid() {
    assertRefused(caption(), images(11), ErrorCode.FEED_IMAGE_COUNT_INVALID);
  }

  @Test
  @DisplayName("Func132-UTCID09 create with both a catalog film and a film name is refused")
  void create_filmStockAndFreeText_isConflict() {
    assertRefused(
        new SaveFeedPostRequest(null, ACTIVE_STOCK_ID, "Portra 400", null, null),
        images(1),
        ErrorCode.FEED_FILM_STOCK_CONFLICT);
  }

  @Test
  @DisplayName("Func132-UTCID10 create with a discontinued catalog film is VALIDATION_ERROR")
  void create_inactiveFilmStock_isInvalid() {
    assertRefused(
        new SaveFeedPostRequest(null, INACTIVE_STOCK_ID, null, null, null),
        images(1),
        ErrorCode.VALIDATION_ERROR);
  }

  @Test
  @DisplayName("Func132-UTCID11 create with an unknown catalog film is VALIDATION_ERROR")
  void create_unknownFilmStock_isInvalid() {
    assertRefused(
        new SaveFeedPostRequest(null, 999L, null, null, null),
        images(1),
        ErrorCode.VALIDATION_ERROR);
  }

  // --- helpers ---

  /** Mọi case A dùng helper này: đúng mã lỗi và không ghi gì (bài đăng, ảnh, kho ảnh, audit). */
  private void assertRefused(
      SaveFeedPostRequest request, List<MultipartFile> images, ErrorCode expected) {
    assertThatThrownBy(() -> service.create(PHOTOGRAPHER, request, images))
        .isInstanceOfSatisfying(
            BusinessException.class, ex -> assertThat(ex.getErrorCode()).isEqualTo(expected));
    verifyNoInteractions(postRepository, imageRepository, imageStore, auditLogService);
  }

  private PhotoFeedPost savedPost() {
    ArgumentCaptor<PhotoFeedPost> post = ArgumentCaptor.forClass(PhotoFeedPost.class);
    verify(postRepository).saveAndFlush(post.capture());
    return post.getValue();
  }

  private List<PhotoFeedPostImage> savedImages() {
    ArgumentCaptor<PhotoFeedPostImage> image = ArgumentCaptor.forClass(PhotoFeedPostImage.class);
    verify(imageRepository, atLeast(1)).save(image.capture());
    return image.getAllValues();
  }

  private static SaveFeedPostRequest caption() {
    return new SaveFeedPostRequest("Chiều Đà Lạt", null, null, null, null);
  }

  private static List<MultipartFile> images(int count) {
    return IntStream.range(0, count)
        .<MultipartFile>mapToObj(
            i -> new MockMultipartFile("images", i + ".jpg", "image/jpeg", new byte[] {1}))
        .toList();
  }

  private static AuthorProfile author(long id, UserAccountRole role) {
    return new AuthorProfile(id, "Test Author", null, role, true);
  }

  private static FilmStockResponse stock(long id, CatalogStatus status) {
    return new FilmStockResponse(id, "Portra 400", "Kodak", (short) 400, 1L, "C-41", status);
  }
}
