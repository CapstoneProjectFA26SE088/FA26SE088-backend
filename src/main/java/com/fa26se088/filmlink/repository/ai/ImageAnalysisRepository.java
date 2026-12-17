package com.fa26se088.filmlink.repository.ai;

import com.fa26se088.filmlink.entity.ai.ImageAnalysis;
import com.fa26se088.filmlink.entity.ai.enums.ImageAnalysisStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Phân tích ảnh (UC40). Cột {@code embedding} / {@code embedding_model} không map vào entity: ghi và
 * tìm bằng native query như {@link KnowledgeBaseChunkRepository} (pgvector nằm ở schema {@code
 * public}, ngoài search_path của app).
 */
public interface ImageAnalysisRepository extends JpaRepository<ImageAnalysis, Long> {

  /**
   * Model embedding duy nhất mà query và index HNSW {@code ix_image_analyses_embedding_te3s} hỗ trợ.
   * Đổi {@code EMBEDDING_MODEL} phải có migration index mới và sửa hằng này (header C5).
   */
  String SUPPORTED_EMBEDDING_MODEL = KnowledgeBaseChunkRepository.SUPPORTED_EMBEDDING_MODEL;

  /** UC40: phân tích của các preview trong một cuộn ({@code uq_image_analyses_scan}). */
  List<ImageAnalysis> findByScanFileIdIn(Collection<Long> scanFileIds);

  /**
   * UH-08: hàng đợi thử lại, cũ nhất trước (index một phần {@code ix_image_analyses_pending}).
   * Lấy dòng {@code RETRYING} và dòng {@code PENDING} đã nằm quá {@code stalePendingBefore} (bị bỏ
   * dở do app khởi động lại).
   */
  @Query(
      "select a.id from ImageAnalysis a where a.status = :retrying"
          + " or (a.status = :pending and a.updatedAt < :stalePendingBefore)"
          + " order by a.updatedAt asc, a.id asc")
  List<Long> findRetryQueue(
      @Param("retrying") ImageAnalysisStatus retrying,
      @Param("pending") ImageAnalysisStatus pending,
      @Param("stalePendingBefore") Instant stalePendingBefore,
      Pageable pageable);

  /** {@code SELECT ... FOR UPDATE}: ghi embedding không chen vào giữa một lần xác nhận (UC40). */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select a from ImageAnalysis a where a.id = :id")
  Optional<ImageAnalysis> findForUpdateById(@Param("id") Long id);

  /**
   * UC40: ghi embedding. Không đổi {@code updated_at} (nội dung phân tích không đổi).
   *
   * @param embedding vector dạng {@code [x1,x2,...]}
   */
  @Modifying
  @Query(
      value =
          "UPDATE image_analyses SET embedding_model = :model,"
              + " embedding = CAST(:embedding AS public.vector) WHERE id = :id",
      nativeQuery = true)
  int updateEmbedding(
      @Param("id") Long id, @Param("model") String model, @Param("embedding") String embedding);

  /** UC40: nội dung vừa đổi, vector cũ không còn đúng ({@code ck_image_analyses_embedding}). */
  @Modifying(flushAutomatically = true)
  @Query(
      value = "UPDATE image_analyses SET embedding = NULL, embedding_model = NULL WHERE id = :id",
      nativeQuery = true)
  int clearEmbedding(@Param("id") Long id);

  /**
   * UC40: phân tích {@code COMPLETED} chưa có embedding, cũ nhất trước. Bỏ ảnh không có gì để embed
   * (không mô tả, không tag, không dòng phim), nếu không job sẽ lấy lại mãi.
   */
  @Query(
      value =
          """
          SELECT a.id FROM image_analyses a
          WHERE a.status = 'COMPLETED' AND a.embedding IS NULL
            AND (btrim(coalesce(a.description, '')) <> ''
                 OR coalesce(cardinality(CASE WHEN a.is_confirmed THEN a.confirmed_style_tags
                                              ELSE a.style_tags END), 0) > 0
                 OR coalesce(a.corrected_film_stock_id, a.predicted_film_stock_id) IS NOT NULL)
          ORDER BY a.updated_at, a.id
          LIMIT :limit
          """,
      nativeQuery = true)
  List<Long> findMissingEmbedding(@Param("limit") int limit);

  /** UC40: ảnh đã có embedding của {@link #SUPPORTED_EMBEDDING_MODEL} chưa. */
  @Query(
      value =
          "SELECT count(*) > 0 FROM image_analyses WHERE id = :id AND embedding_model = '"
              + SUPPORTED_EMBEDDING_MODEL
              + "'",
      nativeQuery = true)
  boolean hasEmbedding(@Param("id") Long id);

  /**
   * UC40: bật iterative scan của pgvector trong transaction hiện tại. Index HNSW lọc <b>sau</b> khi
   * lấy ứng viên; không có dòng này, ảnh của người khác chiếm hết {@code hnsw.ef_search} ứng viên
   * thì kết quả bị thiếu. Cần pgvector ≥ 0.8.
   */
  @Query(value = "SELECT set_config('hnsw.iterative_scan', 'strict_order', true)", nativeQuery = true)
  String enableIterativeScan();

  /**
   * UC40, BR-04: ảnh giống ảnh {@code id} nhất theo cosine distance, chỉ trong {@code scanFileIds}
   * (ảnh thuộc archive của người gọi, domain order đã lọc quyền), không gồm chính nó.
   *
   * <p>{@code ORDER BY} lặp đúng biểu thức của {@code ix_image_analyses_embedding_te3s} và model viết
   * <b>literal</b> (partial index), như {@link KnowledgeBaseChunkRepository#findNearest}. Planner tự
   * chọn giữa index này và {@code uq_image_analyses_scan} (archive nhỏ thì tính chính xác trên từng
   * ảnh rẻ hơn).
   *
   * @param scanFileIds mảng {@code bigint[]}, không rỗng
   */
  @Query(
      value =
          "SELECT a.id AS analysisId,"
              + " a.embedding::public.vector(1536) OPERATOR(public.<=>)"
              + " (SELECT s.embedding::public.vector(1536) FROM image_analyses s WHERE s.id = :id)"
              + " AS distance"
              + " FROM image_analyses a"
              + " WHERE a.embedding_model = '"
              + SUPPORTED_EMBEDDING_MODEL
              + "'"
              + " AND a.id <> :id"
              + " AND a.scan_file_id = ANY(CAST(:scanFileIds AS bigint[]))"
              + " ORDER BY a.embedding::public.vector(1536) OPERATOR(public.<=>)"
              + " (SELECT s.embedding::public.vector(1536) FROM image_analyses s WHERE s.id = :id)"
              + " LIMIT :limit",
      nativeQuery = true)
  List<SimilarRow> findSimilar(
      @Param("id") Long id,
      @Param("scanFileIds") Long[] scanFileIds,
      @Param("limit") int limit);

  /** Một dòng của {@link #findSimilar}. */
  interface SimilarRow {
    Long getAnalysisId();

    Double getDistance();
  }
}
