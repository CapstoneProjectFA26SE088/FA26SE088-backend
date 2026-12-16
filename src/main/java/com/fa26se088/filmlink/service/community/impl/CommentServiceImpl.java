package com.fa26se088.filmlink.service.community.impl;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.request.CreateFeedCommentRequest;
import com.fa26se088.filmlink.dto.community.response.FeedAuthorResponse;
import com.fa26se088.filmlink.dto.community.response.FeedCommentResponse;
import com.fa26se088.filmlink.entity.community.Comment;
import com.fa26se088.filmlink.entity.community.PhotoFeedPost;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.community.PhotoFeedMapper;
import com.fa26se088.filmlink.repository.community.CommentRepository;
import com.fa26se088.filmlink.repository.community.PhotoFeedPostRepository;
import com.fa26se088.filmlink.service.community.CommentService;
import com.fa26se088.filmlink.service.community.impl.CommunityProfileReader.AuthorProfile;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CommentServiceImpl implements CommentService {

  private final CommentRepository commentRepository;
  private final PhotoFeedPostRepository postRepository;
  private final CommunityProfileReader profileReader;
  private final PhotoFeedMapper photoFeedMapper;

  @Override
  @Transactional(readOnly = true)
  public PageResponse<FeedCommentResponse> getComments(
      Long viewerId, Long postId, Pageable pageable) {
    if (postRepository.findByIdAndStatus(postId, ContentStatus.VISIBLE).isEmpty()) {
      throw notFound("Không tìm thấy bài viết.");
    }
    Page<Comment> page =
        commentRepository.findByPost(
            postId,
            ContentStatus.VISIBLE,
            PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()));
    Map<Long, AuthorProfile> authors =
        profileReader.findAuthors(
            page.getContent().stream()
                .map(Comment::getAuthorAccountId)
                .collect(Collectors.toSet()));
    return PageResponse.from(
        page,
        comment -> toResponse(comment, authors.get(comment.getAuthorAccountId()), viewerId));
  }

  @Override
  @Transactional
  public FeedCommentResponse create(
      Long accountId, Long postId, CreateFeedCommentRequest request) {
    PhotoFeedPost post =
        postRepository.findById(postId).orElseThrow(() -> notFound("Không tìm thấy bài viết."));
    if (post.getStatus() != ContentStatus.VISIBLE) {
      throw new BusinessException(
          ErrorCode.FEED_POST_NOT_VISIBLE, "Bài viết đã bị ẩn hoặc đã gỡ.");
    }
    Comment comment = new Comment();
    comment.setPhotoFeedPostId(postId);
    comment.setAuthorAccountId(accountId);
    comment.setContent(request.content().strip());
    commentRepository.saveAndFlush(comment);
    return toResponse(
        comment, profileReader.findAuthors(Set.of(accountId)).get(accountId), accountId);
  }

  @Override
  @Transactional
  public void remove(Long accountId, Long commentId) {
    Comment comment =
        commentRepository
            .findById(commentId)
            .filter(found -> Objects.equals(found.getAuthorAccountId(), accountId))
            .orElseThrow(() -> notFound("Không tìm thấy bình luận."));
    comment.setStatus(ContentStatus.REMOVED);
  }

  private FeedCommentResponse toResponse(Comment comment, AuthorProfile author, Long viewerId) {
    return photoFeedMapper.toCommentResponse(
        comment,
        new FeedAuthorResponse(author.displayName(), author.avatarUrl(), author.role()),
        viewerId);
  }

  private static BusinessException notFound(String message) {
    return new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, message);
  }
}
