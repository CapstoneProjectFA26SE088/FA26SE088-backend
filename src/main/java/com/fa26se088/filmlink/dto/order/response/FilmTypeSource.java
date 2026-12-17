package com.fa26se088.filmlink.dto.order.response;

/** UC20, UC22 (N-05): {@link FilmType} được suy ra từ đâu. */
public enum FilmTypeSource {
  /** Quy trình mặc định của dòng phim trong danh mục. */
  STOCK,
  /** Quy trình của gói, vì dòng phim được gõ tự do. */
  PROCESS
}
