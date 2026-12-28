package com.fa26se088.filmlink.service.community.impl;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.client.storage.StoragePurpose;
import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.request.FeedPostType;
import com.fa26se088.filmlink.dto.community.request.SaveFeedPostRequest;
import com.fa26se088.filmlink.dto.community.response.CommunityPhotoResponse;
import com.fa26se088.filmlink.dto.community.response.FeedAuthorResponse;
import com.fa26se088.filmlink.dto.community.response.FeedFilmStockResponse;
import com.fa26se088.filmlink.dto.community.response.FeedLabResponse;
import com.fa26se088.filmlink.dto.community.response.FeedLikeResponse;
import com.fa26se088.filmlink.dto.community.response.FeedPostResponse;
import com.fa26se088.filmlink.dto.masterdata.response.FilmStockResponse;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.community.PhotoFeedPost;
import com.fa26se088.filmlink.entity.community.PhotoFeedPostImage;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fa26se088.filmlink.entity.masterdata.enums.CatalogStatus;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.community.PhotoFeedMapper;
import com.fa26se088.filmlink.repository.community.CommentRepository;
import com.fa26se088.filmlink.repository.community.PhotoFeedPostImageRepository;
import com.fa26se088.filmlink.repository.community.PhotoFeedPostRepository;
import com.fa26se088.filmlink.repository.community.PhotoFeedPostRepository.PostCount;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.community.PhotoFeedService;
import com.fa26se088.filmlink.service.community.impl.CommunityProfileReader.AuthorProfile;
import com.fa26se088.filmlink.service.community.impl.CommunityProfileReader.LabProfile;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.masterdata.MasterdataService;
import com.fa26se088.filmlink.service.notification.event.NotificationChannel;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import com.fa26se088.filmlink.service.notification.event.UnreadMerge;
import com.fa26se088.filmlink.utils.PageableUtils;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@RequiredArgsConstructor
public class PhotoFeedServiceImpl implements PhotoFeedService {

  /** UC39: 1–10 ảnh mỗi bài ({@code ck_photo_feed_post_images_order}). */
  static final int MAX_IMAGES = 10;

  private static final String IMAGES = "images";

  /** Nhóm gộp thông báo lượt thích, theo từng bài. */
  private static final String LIKE_NOTIFICATION = "PHOTO_FEED_POST_LIKE";

  private final PhotoFeedPostRepository postRepository;
  private final PhotoFeedPostImageRepository imageRepository;
  private final CommentRepository commentRepository;
  private final CommunityProfileReader profileReader;
  private final CommunityImageStore imageStore;
  private final StorageClient storageClient;
  private final PhotoFeedMapper photoFeedMapper;
  private final LabAccessService labAccessService;
  private final FilmLabService filmLabService;
  private final MasterdataService masterdataService;
  private final AuditLogService auditLogService;
  private final ApplicationEventPublisher eventPublisher;

  @Override
  @Transactional
  public FeedPostResponse create(
      AuthenticatedAccount account, SaveFeedPostRequest request, List<MultipartFile> images) {
    if (images == null || images.isEmpty() || images.size() > MAX_IMAGES) {
      throw CommunityErrors.field(
          ErrorCode.FEED_IMAGE_COUNT_INVALID, IMAGES, "Mỗi bài cần từ 1 tới 10 ảnh.");
    }
    PhotoFeedPost post = new PhotoFeedPost();
    post.setAuthorAccountId(account.id());
    applyContent(account, post, request);
    postRepository.saveAndFlush(post);

    short order = 1;
    for (String blobKey : imageStore.uploadAll(StoragePurpose.FEED_PHOTO, IMAGES, images)) {
      PhotoFeedPostImage image = new PhotoFeedPostImage();
      image.setPhotoFeedPostId(post.getId());
      image.setBlobKey(blobKey);
      image.setDisplayOrder(order++);
      imageRepository.save(image);
    }
    return toResponse(post, account.id());
  }

  /** UC39: bài đang bị ẩn / đã gỡ thì không sửa được (409). */
  @Override
  @Transactional
  public FeedPostResponse update(
      AuthenticatedAccount account, Long postId, SaveFeedPostRequest request) {
    PhotoFeedPost post = requireOwnPost(account.id(), postId);
    requireVisible(post);
    applyContent(account, post, request);
    postRepository.saveAndFlush(post);
    return toResponse(post, account.id());
  }

  /** CR-15: gỡ bằng cách đổi trạng thái, giữ ảnh và bình luận. */
  @Override
  @Transactional
  public void remove(Long accountId, Long postId) {
    PhotoFeedPost post = requireOwnPost(accountId, postId);
    ContentStatus before = post.getStatus();
    if (before == ContentStatus.REMOVED) {
      return;
    }
    post.setStatus(ContentStatus.REMOVED);
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.FEED_POST_REMOVED,
            AuditTargetType.PHOTO_FEED_POST,
            postId,
            null,
            Map.of("status", before.name()),
            Map.of("status", ContentStatus.REMOVED.name())));
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<FeedPostResponse> getFeed(
      Long viewerId, FeedPostType type, Long filmStockId, Long filmLabId, Pageable pageable) {
    return toPage(
        postRepository.search(
            ContentStatus.VISIBLE,
            type == null ? null : type == FeedPostType.LAB,
            filmStockId,
            filmLabId,
            PageableUtils.unsorted(pageable)),
        viewerId);
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<FeedPostResponse> getLabPosts(
      Long viewerId, Long filmLabId, Pageable pageable) {
    filmLabService.getLabForOrdering(filmLabId);
    return getFeed(viewerId, FeedPostType.LAB, null, filmLabId, pageable);
  }

  @Override
  @Transactional(readOnly = true)
  public FeedPostResponse getPost(Long viewerId, Long postId) {
    return postRepository
        .findVisibleById(postId)
        .map(post -> toResponse(post, viewerId))
        .orElseThrow(PhotoFeedServiceImpl::postNotFound);
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<FeedPostResponse> getMyPosts(Long accountId, Pageable pageable) {
    return toPage(
        postRepository.findByAuthor(accountId, PageableUtils.unsorted(pageable)), accountId);
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<FeedPostResponse> getPostsByAuthor(
      Long viewerId, Long authorId, Pageable pageable) {
    return toPage(
        postRepository.findByAuthorAndStatus(
            authorId, ContentStatus.VISIBLE, PageableUtils.unsorted(pageable)),
        viewerId);
  }

  /** Khoá dòng bài để hai lượt thích cùng lúc đếm đúng và gộp vào cùng một thông báo. */
  @Override
  @Transactional
  public FeedLikeResponse like(Long accountId, Long postId) {
    PhotoFeedPost post =
        postRepository.findByIdForUpdate(postId).orElseThrow(PhotoFeedServiceImpl::postNotFound);
    requireVisible(post);
    boolean added = postRepository.addLike(postId, accountId) > 0;
    long likeCount = likeCount(postId);
    if (added && !accountId.equals(post.getAuthorAccountId())) {
      notifyLiked(post.getAuthorAccountId(), postId, accountId, likeCount);
    }
    return new FeedLikeResponse(likeCount, true);
  }

  /**
   * UC04: báo chủ bài có lượt thích mới, chỉ trong app. Còn thông báo lượt thích chưa đọc của bài
   * này thì gộp thành "A và N người khác", N không tính lượt chủ bài tự thích.
   */
  private void notifyLiked(Long postAuthorId, Long postId, Long likerId, long likeCount) {
    String name = profileReader.findAuthors(Set.of(likerId)).get(likerId).displayName();
    boolean likedByAuthor =
        !postRepository.findLikedPostIds(postAuthorId, List.of(postId)).isEmpty();
    long others = likeCount - (likedByAuthor ? 2 : 1);
    String body = name + " đã thích bài viết của bạn.";
    String mergedBody =
        others > 0 ? name + " và " + others + " người khác đã thích bài viết của bạn." : body;
    eventPublisher.publishEvent(
        new NotificationEvent(
            postAuthorId,
            NotificationType.COMMUNITY,
            "Bài viết của bạn có lượt thích mới",
            body,
            "/community/posts/" + postId,
            NotificationChannel.IN_APP_ONLY,
            new UnreadMerge(LIKE_NOTIFICATION, postId, mergedBody)));
  }

  @Override
  @Transactional
  public FeedLikeResponse unlike(Long accountId, Long postId) {
    requireVisible(postRepository.findById(postId).orElseThrow(PhotoFeedServiceImpl::postNotFound));
    postRepository.removeLike(postId, accountId);
    return new FeedLikeResponse(likeCount(postId), false);
  }

  // ---------------------------------------------------------------- nội dung bài

  /** Gán caption và các tag; kiểm danh mục phim, lab. Chuỗi trống coi như không có giá trị. */
  private void applyContent(
      AuthenticatedAccount account, PhotoFeedPost post, SaveFeedPostRequest request) {
    String filmStockNameText = blankToNull(request.filmStockNameText());
    if (request.filmStockId() != null && filmStockNameText != null) {
      throw CommunityErrors.field(
          ErrorCode.FEED_FILM_STOCK_CONFLICT,
          "filmStockNameText",
          "Chọn phim từ danh mục hoặc nhập tên phim, không dùng cả hai.");
    }
    requireUsableFilmStock(request.filmStockId(), post.getFilmStockId());
    post.setFilmLabId(resolveFilmLabId(account, request.filmLabId()));
    post.setCaption(blankToNull(request.caption()));
    post.setFilmStockId(request.filmStockId());
    post.setFilmStockNameText(filmStockNameText);
    post.setCamera(blankToNull(request.camera()));
  }

  /** N-06: bài của Film Lab Owner luôn gắn lab của mình, bỏ qua giá trị client gửi. */
  private Long resolveFilmLabId(AuthenticatedAccount account, Long requestedLabId) {
    if (account.role() == UserAccountRole.FILM_LAB_OWNER) {
      return labAccessService.requireOwnedLab(account.id()).getId();
    }
    return requestedLabId == null ? null : filmLabService.getLabForOrdering(requestedLabId).id();
  }

  /** BR-16: chỉ gắn dòng phim còn ACTIVE; dòng phim bài đang dùng thì giữ được dù đã ngừng. */
  private void requireUsableFilmStock(Long filmStockId, Long currentFilmStockId) {
    if (filmStockId == null || filmStockId.equals(currentFilmStockId)) {
      return;
    }
    masterdataService
        .findFilmStock(filmStockId)
        .filter(stock -> stock.status() == CatalogStatus.ACTIVE)
        .orElseThrow(
            () -> CommunityErrors.field("filmStockId", "Dòng phim không có trong danh mục."));
  }

  private PhotoFeedPost requireOwnPost(Long accountId, Long postId) {
    return postRepository
        .findByIdForUpdate(postId)
        .filter(post -> Objects.equals(post.getAuthorAccountId(), accountId))
        .orElseThrow(PhotoFeedServiceImpl::postNotFound);
  }

  /** BR-36: tác giả không còn ACTIVE thì bài cũng đang ẩn. */
  private void requireVisible(PhotoFeedPost post) {
    if (post.getStatus() != ContentStatus.VISIBLE
        || !profileReader.isActive(post.getAuthorAccountId())) {
      throw new BusinessException(
          ErrorCode.FEED_POST_NOT_VISIBLE, "Bài viết đã bị ẩn hoặc đã gỡ.");
    }
  }

  // ---------------------------------------------------------------- response

  private long likeCount(Long postId) {
    return postRepository.countLikes(List.of(postId)).stream()
        .mapToLong(PostCount::getTotal)
        .sum();
  }

  private FeedPostResponse toResponse(PhotoFeedPost post, Long viewerId) {
    return toResponses(List.of(post), viewerId).getFirst();
  }

  private PageResponse<FeedPostResponse> toPage(Page<PhotoFeedPost> page, Long viewerId) {
    return new PageResponse<>(
        toResponses(page.getContent(), viewerId),
        page.getNumber(),
        page.getSize(),
        page.getTotalElements(),
        page.getTotalPages(),
        page.hasNext());
  }

  /** Nạp ảnh, tác giả, lab, phim và các số đếm một lần cho cả trang. */
  private List<FeedPostResponse> toResponses(List<PhotoFeedPost> posts, Long viewerId) {
    if (posts.isEmpty()) {
      return List.of();
    }
    List<Long> postIds = posts.stream().map(PhotoFeedPost::getId).toList();
    Map<Long, List<CommunityPhotoResponse>> images =
        imageRepository.findByPhotoFeedPostIdInOrderByDisplayOrderAsc(postIds).stream()
            .collect(
                Collectors.groupingBy(
                    PhotoFeedPostImage::getPhotoFeedPostId,
                    Collectors.mapping(
                        image ->
                            new CommunityPhotoResponse(
                                image.getId(),
                                image.getDisplayOrder(),
                                storageClient.signedUrl(image.getBlobKey())),
                        Collectors.toList())));
    Map<Long, AuthorProfile> authors =
        profileReader.findAuthors(
            posts.stream().map(PhotoFeedPost::getAuthorAccountId).collect(Collectors.toSet()));
    Map<Long, LabProfile> labs =
        profileReader.findLabs(
            posts.stream()
                .map(PhotoFeedPost::getFilmLabId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet()));
    Map<Long, FeedFilmStockResponse> filmStocks =
        filmStocks(
            posts.stream()
                .map(PhotoFeedPost::getFilmStockId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet()));
    Map<Long, Long> likeCounts = toMap(postRepository.countLikes(postIds));
    Map<Long, Long> commentCounts =
        toMap(commentRepository.countByPosts(postIds, ContentStatus.VISIBLE));
    Set<Long> liked =
        viewerId == null
            ? Set.of()
            : Set.copyOf(postRepository.findLikedPostIds(viewerId, postIds));
    return posts.stream()
        .map(
            post -> {
              AuthorProfile author = authors.get(post.getAuthorAccountId());
              LabProfile lab = post.getFilmLabId() == null ? null : labs.get(post.getFilmLabId());
              return photoFeedMapper.toPostResponse(
                  post,
                  lab != null && lab.ownerAccountId().equals(post.getAuthorAccountId()),
                  new FeedAuthorResponse(
                      author.id(), author.displayName(), author.avatarUrl(), author.role()),
                  lab == null ? null : new FeedLabResponse(lab.id(), lab.name()),
                  post.getFilmStockId() == null ? null : filmStocks.get(post.getFilmStockId()),
                  images.getOrDefault(post.getId(), List.of()),
                  likeCounts.getOrDefault(post.getId(), 0L),
                  commentCounts.getOrDefault(post.getId(), 0L),
                  liked.contains(post.getId()),
                  viewerId);
            })
        .toList();
  }

  /** Danh mục ACTIVE đọc một lần; chỉ dòng phim đã ngừng mới phải tra riêng. */
  private Map<Long, FeedFilmStockResponse> filmStocks(Set<Long> ids) {
    Map<Long, FeedFilmStockResponse> result = new HashMap<>();
    if (ids.isEmpty()) {
      return result;
    }
    for (FilmStockResponse stock : masterdataService.getFilmStocks(null)) {
      if (ids.contains(stock.id())) {
        result.put(stock.id(), toFilmStock(stock));
      }
    }
    for (Long id : ids) {
      if (!result.containsKey(id)) {
        masterdataService
            .findFilmStock(id)
            .ifPresent(stock -> result.put(id, toFilmStock(stock)));
      }
    }
    return result;
  }

  /** Tên đầy đủ "Kodak Portra 400"; tên đã có hãng ("Fujifilm 400") thì không lặp lại hãng. */
  private static FeedFilmStockResponse toFilmStock(FilmStockResponse stock) {
    String name =
        stock.manufacturer() == null || stock.stockName().startsWith(stock.manufacturer())
            ? stock.stockName()
            : stock.manufacturer() + " " + stock.stockName();
    return new FeedFilmStockResponse(stock.id(), name);
  }

  private static Map<Long, Long> toMap(List<PostCount> counts) {
    return counts.stream().collect(Collectors.toMap(PostCount::getPostId, PostCount::getTotal));
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value.strip();
  }

  private static BusinessException postNotFound() {
    return new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Không tìm thấy bài viết.");
  }
}
