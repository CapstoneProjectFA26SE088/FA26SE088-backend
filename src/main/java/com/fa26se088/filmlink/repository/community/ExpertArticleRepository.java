package com.fa26se088.filmlink.repository.community;

import com.fa26se088.filmlink.entity.community.ExpertArticle;
import com.fa26se088.filmlink.entity.community.enums.ExpertArticleCategory;
import com.fa26se088.filmlink.entity.community.enums.ExpertArticleKbStatus;
import com.fa26se088.filmlink.entity.community.enums.ExpertArticleStatus;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ExpertArticleRepository extends JpaRepository<ExpertArticle, Long> {

  Optional<ExpertArticle> findByIdAndStatus(Long id, ExpertArticleStatus status);

  /**
   * {@code SELECT ... FOR UPDATE}: tuần tự hoá tác giả sửa / gỡ bài và Moderator duyệt bài, để hai
   * bên không ghi đè {@code kb_status} của nhau.
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select a from ExpertArticle a where a.id = :id")
  Optional<ExpertArticle> findByIdForUpdate(@Param("id") Long id);

  @Query(
      "select a from ExpertArticle a where a.authorAccountId = :accountId"
          + " order by a.createdAt desc, a.id desc")
  Page<ExpertArticle> findByAuthor(@Param("accountId") Long accountId, Pageable pageable);

  /**
   * UC42: bài mới nhất trước; {@code category} null = mọi loại.
   *
   * @param titlePattern mẫu LIKE viết thường, ký tự {@code ! % _} của người dùng đã escape bằng
   *     {@code !}; {@code %} = không lọc
   */
  @Query(
      """
      select a from ExpertArticle a
      where a.status = :status
        and (:category is null or a.category = :category)
        and lower(a.title) like :titlePattern escape '!'
      order by a.createdAt desc, a.id desc
      """)
  Page<ExpertArticle> search(
      @Param("status") ExpertArticleStatus status,
      @Param("category") ExpertArticleCategory category,
      @Param("titlePattern") String titlePattern,
      Pageable pageable);

  /** UC44: hàng đợi của Moderator, đề xuất cũ nhất trước. */
  @Query(
      """
      select a from ExpertArticle a
      where a.status = :status and a.kbStatus = :kbStatus
      order by a.kbSubmittedAt asc, a.id asc
      """)
  Page<ExpertArticle> findKnowledgeBaseQueue(
      @Param("status") ExpertArticleStatus status,
      @Param("kbStatus") ExpertArticleKbStatus kbStatus,
      Pageable pageable);

  /** BR-29: bài đủ điều kiện vào Knowledge Base, theo id tăng dần. */
  List<ExpertArticle> findByStatusAndKbStatusOrderByIdAsc(
      ExpertArticleStatus status, ExpertArticleKbStatus kbStatus);

  /** BR-29: một bài, chỉ khi đủ điều kiện vào Knowledge Base. */
  Optional<ExpertArticle> findByIdAndStatusAndKbStatus(
      Long id, ExpertArticleStatus status, ExpertArticleKbStatus kbStatus);

  /** Bài còn đủ điều kiện vào Knowledge Base tại thời điểm ghi chunk. */
  boolean existsByIdAndStatusAndKbStatus(
      Long id, ExpertArticleStatus status, ExpertArticleKbStatus kbStatus);
}
