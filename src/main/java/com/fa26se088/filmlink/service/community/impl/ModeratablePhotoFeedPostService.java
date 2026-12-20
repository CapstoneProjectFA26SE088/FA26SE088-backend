package com.fa26se088.filmlink.service.community.impl;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.dto.community.response.ModerationContextResponse;
import com.fa26se088.filmlink.entity.community.PhotoFeedPost;
import com.fa26se088.filmlink.entity.community.PhotoFeedPostImage;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fa26se088.filmlink.entity.community.enums.ModeratableContentType;
import com.fa26se088.filmlink.repository.community.PhotoFeedPostImageRepository;
import com.fa26se088.filmlink.repository.community.PhotoFeedPostRepository;
import com.fa26se088.filmlink.service.community.impl.CommunityProfileReader.LabProfile;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** UC50: bài Photo Feed, gồm bài PR của lab. */
@Service
class ModeratablePhotoFeedPostService extends AbstractModeratableContentService<PhotoFeedPost> {

  private final PhotoFeedPostRepository postRepository;
  private final PhotoFeedPostImageRepository imageRepository;
  private final CommunityProfileReader profileReader;
  private final StorageClient storageClient;

  ModeratablePhotoFeedPostService(
      PhotoFeedPostRepository postRepository,
      PhotoFeedPostImageRepository imageRepository,
      CommunityProfileReader profileReader,
      StorageClient storageClient) {
    super(postRepository, profileReader);
    this.postRepository = postRepository;
    this.imageRepository = imageRepository;
    this.profileReader = profileReader;
    this.storageClient = storageClient;
  }

  @Override
  public ModeratableContentType targetType() {
    return ModeratableContentType.PHOTO_FEED_POST;
  }

  @Override
  Optional<PhotoFeedPost> findForUpdate(Long id) {
    return postRepository.findByIdForUpdate(id);
  }

  @Override
  ContentStatus statusOf(PhotoFeedPost post) {
    return post.getStatus();
  }

  @Override
  void setStatus(PhotoFeedPost post, ContentStatus status) {
    post.setStatus(status);
  }

  @Override
  Long authorIdOf(PhotoFeedPost post) {
    return post.getAuthorAccountId();
  }

  @Override
  String textOf(PhotoFeedPost post) {
    return post.getCaption();
  }

  @Override
  Map<Long, List<URI>> imagesOf(List<PhotoFeedPost> posts) {
    return imageRepository
        .findByPhotoFeedPostIdInOrderByDisplayOrderAsc(
            posts.stream().map(PhotoFeedPost::getId).toList())
        .stream()
        .collect(
            Collectors.groupingBy(
                PhotoFeedPostImage::getPhotoFeedPostId,
                Collectors.mapping(
                    image -> storageClient.signedUrl(image.getBlobKey()), Collectors.toList())));
  }

  /** Chỉ bài PR (lab gắn với bài do chính tác giả làm chủ) mới có lab trong ngữ cảnh. */
  @Override
  Map<Long, ModerationContextResponse> contextsOf(List<PhotoFeedPost> posts) {
    Map<Long, LabProfile> labs =
        profileReader.findLabs(
            posts.stream()
                .map(PhotoFeedPost::getFilmLabId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet()));
    return posts.stream()
        .collect(
            Collectors.toMap(
                PhotoFeedPost::getId,
                post -> {
                  LabProfile lab =
                      post.getFilmLabId() == null ? null : labs.get(post.getFilmLabId());
                  boolean labPost =
                      lab != null && lab.ownerAccountId().equals(post.getAuthorAccountId());
                  return new ModerationContextResponse(
                      null,
                      null,
                      labPost ? lab.id() : null,
                      labPost ? lab.name() : null,
                      null,
                      null,
                      null,
                      null);
                }));
  }
}
