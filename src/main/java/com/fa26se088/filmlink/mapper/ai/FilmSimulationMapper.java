package com.fa26se088.filmlink.mapper.ai;

import com.fa26se088.filmlink.dto.ai.response.FilmSimulationResponse;
import com.fa26se088.filmlink.entity.ai.FilmSimulation;
import org.springframework.stereotype.Component;

/** Chuyển {@link FilmSimulation} sang DTO (UC76). Viết tay, không MapStruct. */
@Component
public class FilmSimulationMapper {

  /**
   * @param filmStockName "{manufacturer} {stockName}"
   * @param previewUrl link ký có hạn của blob
   * @param notice MSG40 đã điền tên dòng phim
   */
  public FilmSimulationResponse toResponse(
      FilmSimulation simulation, String filmStockName, String previewUrl, String notice) {
    return new FilmSimulationResponse(
        simulation.getId(),
        simulation.getFilmStockId(),
        filmStockName,
        simulation.getFormatPreset(),
        simulation.getPushPullStops().intValue(),
        previewUrl,
        simulation.getWidthPx().intValue(),
        simulation.getHeightPx().intValue(),
        simulation.getOutputSha256(),
        simulation.getExpiresAt(),
        notice);
  }
}
