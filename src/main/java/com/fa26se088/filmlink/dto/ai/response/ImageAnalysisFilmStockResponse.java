package com.fa26se088.filmlink.dto.ai.response;

/**
 * Dòng phim trong kết quả phân tích ảnh (UC40).
 *
 * @param id id {@code film_stocks}
 * @param name hãng + tên dòng phim, ví dụ {@code Kodak Portra 400}
 */
public record ImageAnalysisFilmStockResponse(Long id, String name) {}
