package com.fa26se088.filmlink.repository.community;

import com.fa26se088.filmlink.entity.community.PhotoFeedPost;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PhotoFeedPostRepository extends JpaRepository<PhotoFeedPost, Long> {

  /**
   * UC11, BR-36: tác giả còn ACTIVE. Khoá hoặc vô hiệu hoá tài khoản thì bài tự ẩn, mở khoá thì tự
   * hiện lại vì trạng thái của bài không đổi. Khoá tạm của Moderator (UC50) không ẩn bài.
   */
  String AUTHOR_ACTIVE =
      " and exists (select 1 from UserAccount a where a.id = p.authorAccountId and a.status ="
          + " com.fa26se088.filmlink.entity.account.enums.UserAccountStatus.ACTIVE)";

  /** UC39: bài công khai, tức là {@code VISIBLE} và tác giả còn ACTIVE. */
  @Query(
      "select p from PhotoFeedPost p where p.id = :id and p.status ="
          + " com.fa26se088.filmlink.entity.community.enums.ContentStatus.VISIBLE"
          + AUTHOR_ACTIVE)
  Optional<PhotoFeedPost> findVisibleById(@Param("id") Long id);

  /** {@code SELECT ... FOR UPDATE}: tuần tự hoá sửa, gỡ và thích cùng một bài. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select p from PhotoFeedPost p where p.id = :id")
  Optional<PhotoFeedPost> findByIdForUpdate(@Param("id") Long id);

  @Query(
      "select p from PhotoFeedPost p where p.authorAccountId = :accountId"
          + " order by p.createdAt desc, p.id desc")
  Page<PhotoFeedPost> findByAuthor(@Param("accountId") Long accountId, Pageable pageable);

  /** LI-01: bài của một tác giả theo trạng thái, mới nhất trước. */
  @Query(
      "select p from PhotoFeedPost p where p.authorAccountId = :accountId and p.status = :status"
          + " order by p.createdAt desc, p.id desc")
  Page<PhotoFeedPost> findByAuthorAndStatus(
      @Param("accountId") Long accountId,
      @Param("status") ContentStatus status,
      Pageable pageable);

  /**
   * UC39: feed mới nhất trước, chỉ bài của tác giả còn ACTIVE; tham số null = không lọc. {@code
   * labPost} true = chỉ bài PR của lab (tác giả là chủ của lab gắn với bài), false = chỉ bài người
   * dùng.
   */
  @Query(
      """
      select p from PhotoFeedPost p
      where p.status = :status
        and (:filmStockId is null or p.filmStockId = :filmStockId)
        and (:filmLabId is null or p.filmLabId = :filmLabId)
        and (:labPost is null
             or (:labPost = true and exists (
                   select 1 from FilmLab l
                   where l.id = p.filmLabId and l.ownerAccountId = p.authorAccountId))
             or (:labPost = false and not exists (
                   select 1 from FilmLab l
                   where l.id = p.filmLabId and l.ownerAccountId = p.authorAccountId)))
      """
          + AUTHOR_ACTIVE
          + " order by p.createdAt desc, p.id desc")
  Page<PhotoFeedPost> search(
      @Param("status") ContentStatus status,
      @Param("labPost") Boolean labPost,
      @Param("filmStockId") Long filmStockId,
      @Param("filmLabId") Long filmLabId,
      Pageable pageable);

  /**
   * UC39: thích bài; đã thích rồi thì không làm gì (kể cả hai request cùng lúc). Trả số lượt vừa
   * thêm: 1, hoặc 0 khi đã thích từ trước.
   */
  @Modifying
  @Query(
      nativeQuery = true,
      value =
          "INSERT INTO photo_feed_post_likes (photo_feed_post_id, user_account_id)"
              + " VALUES (:postId, :accountId) ON CONFLICT DO NOTHING")
  int addLike(@Param("postId") Long postId, @Param("accountId") Long accountId);

  /** UC39: bỏ thích; chưa thích thì không làm gì. */
  @Modifying
  @Query(
      nativeQuery = true,
      value =
          "DELETE FROM photo_feed_post_likes"
              + " WHERE photo_feed_post_id = :postId AND user_account_id = :accountId")
  void removeLike(@Param("postId") Long postId, @Param("accountId") Long accountId);

  /** Số lượt thích của nhiều bài; bài chưa có lượt thích thì không có dòng. */
  @Query(
      nativeQuery = true,
      value =
          "SELECT photo_feed_post_id AS postId, count(*) AS total FROM photo_feed_post_likes"
              + " WHERE photo_feed_post_id IN (:postIds) GROUP BY photo_feed_post_id")
  List<PostCount> countLikes(@Param("postIds") Collection<Long> postIds);

  /** Trong {@code postIds}, những bài tài khoản đã thích. */
  @Query(
      nativeQuery = true,
      value =
          "SELECT photo_feed_post_id FROM photo_feed_post_likes"
              + " WHERE user_account_id = :accountId AND photo_feed_post_id IN (:postIds)")
  List<Long> findLikedPostIds(
      @Param("accountId") Long accountId, @Param("postIds") Collection<Long> postIds);

  /** Một số đếm theo bài. */
  interface PostCount {
    Long getPostId();

    Long getTotal();
  }
}
