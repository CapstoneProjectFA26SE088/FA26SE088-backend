package com.fa26se088.filmlink.service.community.impl;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.dto.community.response.ModerationContextResponse;
import com.fa26se088.filmlink.entity.community.LabReview;
import com.fa26se088.filmlink.entity.community.LabReviewPhoto;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fa26se088.filmlink.entity.community.enums.ModeratableContentType;
import com.fa26se088.filmlink.repository.community.LabReviewPhotoRepository;
import com.fa26se088.filmlink.repository.community.LabReviewRepository;
import com.fa26se088.filmlink.service.community.impl.CommunityProfileReader.LabProfile;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** UC50: đánh giá lab cùng câu trả lời của lab. Tác giả là người viết đánh giá. */
@Service
class ModeratableLabReviewService extends AbstractModeratableContentService<LabReview> {

  private final LabReviewRepository reviewRepository;
  private final LabReviewPhotoRepository photoRepository;
  private final CommunityProfileReader profileReader;
  private final StorageClient storageClient;

  ModeratableLabReviewService(
      LabReviewRepository reviewRepository,
      LabReviewPhotoRepository photoRepository,
      CommunityProfileReader profileReader,
      StorageClient storageClient) {
    super(reviewRepository, profileReader);
    this.reviewRepository = reviewRepository;
    this.photoRepository = photoRepository;
    this.profileReader = profileReader;
    this.storageClient = storageClient;
  }

  @Override
  public ModeratableContentType targetType() {
    return ModeratableContentType.LAB_REVIEW;
  }

  @Override
  Optional<LabReview> findForUpdate(Long id) {
    return reviewRepository.findByIdForUpdate(id);
  }

  @Override
  ContentStatus statusOf(LabReview review) {
    return review.getStatus();
  }

  @Override
  void setStatus(LabReview review, ContentStatus status) {
    review.setStatus(status);
  }

  @Override
  Long authorIdOf(LabReview review) {
    return review.getAuthorAccountId();
  }

  @Override
  String textOf(LabReview review) {
    return review.getContent();
  }

  @Override
  Map<Long, List<URI>> imagesOf(List<LabReview> reviews) {
    return photoRepository
        .findByLabReviewIdInOrderByDisplayOrderAsc(reviews.stream().map(LabReview::getId).toList())
        .stream()
        .collect(
            Collectors.groupingBy(
                LabReviewPhoto::getLabReviewId,
                Collectors.mapping(
                    photo -> storageClient.signedUrl(photo.getBlobKey()), Collectors.toList())));
  }

  @Override
  Map<Long, ModerationContextResponse> contextsOf(List<LabReview> reviews) {
    Map<Long, LabProfile> labs =
        profileReader.findLabs(
            reviews.stream().map(LabReview::getFilmLabId).collect(Collectors.toSet()));
    return reviews.stream()
        .collect(
            Collectors.toMap(
                LabReview::getId,
                review ->
                    new ModerationContextResponse(
                        null,
                        null,
                        review.getFilmLabId(),
                        labs.get(review.getFilmLabId()).name(),
                        review.getRating(),
                        review.getLabReply(),
                        null,
                        null)));
  }
}
