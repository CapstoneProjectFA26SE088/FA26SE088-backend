package com.fa26se088.filmlink.repository.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.stream.LongStream;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.jpa.repository.Query;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * UC40: câu SQL tìm ảnh tương tự dùng được index HNSW {@code ix_image_analyses_embedding_te3s} và
 * không thiếu kết quả khi phần lớn vector là ảnh của người khác.
 *
 * <p>Dữ liệu (kể cả việc gỡ tạm FK tới {@code scan_files}) nằm trong một transaction luôn rollback.
 */
@Slf4j
@SpringBootTest
@ActiveProfiles("test")
class ImageAnalysisSimilarQueryIntegrationTest {

  /** Id ảnh giả, ngoài khoảng id thật. */
  private static final long BASE = 9_000_000_000L;

  private static final int TOTAL = 2_000;
  private static final int LIMIT = 8;

  @Autowired private ImageAnalysisRepository repository;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private TransactionTemplate transactionTemplate;

  @Test
  @DisplayName("UC40: EXPLAIN dùng ix_image_analyses_embedding_te3s; lọc theo chủ ảnh vẫn đủ kết quả")
  void findSimilar_usesHnswIndexAndReturnsEnoughRows() {
    transactionTemplate.executeWithoutResult(
        tx -> {
          tx.setRollbackOnly();
          insertVectors();
          long source =
              jdbcTemplate.queryForObject(
                  "SELECT id FROM image_analyses WHERE scan_file_id = ?", Long.class, BASE);
          // Cứ 100 ảnh mới có 1 ảnh của người gọi (20 ảnh): 40 ứng viên đầu của HNSW hầu như không
          // có ảnh nào của họ, nên thiếu iterative scan là thiếu kết quả.
          Long[] own = LongStream.range(0, 20).map(i -> BASE + i * 100).boxed().toArray(Long[]::new);

          repository.enableIterativeScan();
          log.info("Planner tự chọn, archive 20 ảnh:\n{}", explain(source, own));
          List<Long> exact = ids(source, own);

          // Chỉ chừa đường index HNSW: chứng minh biểu thức và điều kiện khớp partial index.
          jdbcTemplate.execute("SET LOCAL enable_seqscan = off");
          jdbcTemplate.execute("SET LOCAL enable_bitmapscan = off");
          jdbcTemplate.execute("SET LOCAL enable_sort = off");
          String plan = explain(source, own);
          log.info("Ép dùng HNSW:\n{}", plan);

          assertThat(plan)
              .contains("Index Scan using ix_image_analyses_embedding_te3s")
              .doesNotContain("Sort");
          assertThat(exact).hasSize(LIMIT).doesNotContain(source);
          assertThat(ids(source, own)).hasSize(LIMIT).doesNotContain(source);
        });
  }

  private List<Long> ids(long source, Long[] own) {
    return repository.findSimilar(source, own, LIMIT).stream()
        .map(ImageAnalysisRepository.SimilarRow::getAnalysisId)
        .toList();
  }

  private void insertVectors() {
    jdbcTemplate.execute("ALTER TABLE image_analyses DROP CONSTRAINT fk_image_analyses_scan");
    jdbcTemplate.execute("SELECT setseed(0.42)");
    jdbcTemplate.update(
        """
        INSERT INTO image_analyses (scan_file_id, status, embedding_model, embedding)
        SELECT ? + i, 'COMPLETED', 'text-embedding-3-small',
               (SELECT array_agg(random() - 0.5)
                FROM generate_series(1, 1536 + i * 0))::public.vector
        FROM generate_series(0, ? - 1) AS i
        """,
        BASE,
        TOTAL);
    jdbcTemplate.execute("ANALYZE image_analyses");
  }

  /** {@code EXPLAIN ANALYZE} đúng câu SQL khai báo ở repository. */
  private String explain(long source, Long[] own) {
    String sql =
        Arrays.stream(ImageAnalysisRepository.class.getMethods())
            .filter(method -> method.getName().equals("findSimilar"))
            .findFirst()
            .orElseThrow()
            .getAnnotation(Query.class)
            .value()
            .replace(":scanFileIds", "'{" + join(own) + "}'")
            .replace(":limit", String.valueOf(LIMIT))
            .replace(":id", String.valueOf(source));
    return String.join(
        "\n", jdbcTemplate.queryForList("EXPLAIN (ANALYZE, COSTS OFF) " + sql, String.class));
  }

  private static String join(Long[] ids) {
    return String.join(",", Arrays.stream(ids).map(String::valueOf).toList());
  }
}
