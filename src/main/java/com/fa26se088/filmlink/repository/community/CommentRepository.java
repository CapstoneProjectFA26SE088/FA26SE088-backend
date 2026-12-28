package com.fa26se088.filmlink.repository.community;

import com.fa26se088.filmlink.entity.community.Comment;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fa26se088.filmlink.repository.community.PhotoFeedPostRepository.PostCount;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CommentRepository extends JpaRepository<Comment, Long> {

  /** {@code SELECT ... FOR UPDATE}: tuần tự hoá sửa, gỡ (UC39) và quyết định kiểm duyệt (UC50). */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select c from Comment c where c.id = :id")
  Optional<Comment> findByIdForUpdate(@Param("id") Long id);

  /** Bình luận của bài, cũ nhất trước. */
  @Query(
      "select c from Comment c where c.photoFeedPostId = :postId and c.status = :status"
          + " order by c.createdAt asc, c.id asc")
  Page<Comment> findByPost(
      @Param("postId") Long postId, @Param("status") ContentStatus status, Pageable pageable);

  /** Số bình luận của nhiều bài; bài chưa có bình luận thì không có dòng. */
  @Query(
      "select c.photoFeedPostId as postId, count(c) as total from Comment c"
          + " where c.photoFeedPostId in :postIds and c.status = :status"
          + " group by c.photoFeedPostId")
  List<PostCount> countByPosts(
      @Param("postIds") Collection<Long> postIds, @Param("status") ContentStatus status);
}
