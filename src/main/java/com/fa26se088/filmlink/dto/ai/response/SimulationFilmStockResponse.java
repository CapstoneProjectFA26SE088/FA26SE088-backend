package com.fa26se088.filmlink.dto.ai.response;

/**
 * Dòng phim giả lập được (có hồ sơ ACTIVE), để dựng dropdown của màn giả lập (UC76).
 *
 * @param monochrome phim đen trắng
 */
public record SimulationFilmStockResponse(
    Long filmStockId, String manufacturer, String stockName, Short iso, boolean monochrome) {}
