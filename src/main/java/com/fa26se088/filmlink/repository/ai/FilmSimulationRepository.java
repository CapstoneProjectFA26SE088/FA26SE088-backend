package com.fa26se088.filmlink.repository.ai;

import com.fa26se088.filmlink.entity.ai.FilmSimulation;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Ảnh giả lập kết quả film (UC76, BR-70). */
public interface FilmSimulationRepository extends JpaRepository<FilmSimulation, Long> {

  /** BR-70: tối đa 500 bản ghi đã hết hạn, cũ nhất trước (index {@code ix_film_simulations_expires}). */
  List<FilmSimulation> findTop500ByExpiresAtBeforeOrderByExpiresAtAsc(Instant now);
}
