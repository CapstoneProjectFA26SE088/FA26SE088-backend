package com.fa26se088.filmlink.repository.ai;

import com.fa26se088.filmlink.entity.ai.FilmStockSimulationProfile;
import com.fa26se088.filmlink.entity.ai.enums.FilmStockProfileStatus;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Hồ sơ giả lập dòng phim (BR-70). */
public interface FilmStockSimulationProfileRepository
    extends JpaRepository<FilmStockSimulationProfile, Long> {

  Optional<FilmStockSimulationProfile> findByFilmStockId(Long filmStockId);

  List<FilmStockSimulationProfile> findByStatus(FilmStockProfileStatus status);
}
