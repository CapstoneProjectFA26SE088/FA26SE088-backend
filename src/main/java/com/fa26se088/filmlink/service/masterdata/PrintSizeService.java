package com.fa26se088.filmlink.service.masterdata;

import com.fa26se088.filmlink.dto.masterdata.response.PrintSizeResponse;
import java.util.Collection;
import java.util.List;

/**
 * Đọc danh mục khổ ảnh in ({@code print_sizes}, M-02a, BR-16, BR-63). Domain lab và order gọi
 * xuống interface này, không inject repository của masterdata (R4). Mọi danh sách sắp theo {@code
 * widthMm}, {@code heightMm} tăng dần.
 */
public interface PrintSizeService {

  /** API công khai: các khổ in ACTIVE. */
  List<PrintSizeResponse> getActivePrintSizes();

  /** Các khổ in ACTIVE trong {@code ids}; id không tồn tại hoặc DISCONTINUED thì không có. */
  List<PrintSizeResponse> getActivePrintSizes(Collection<Long> ids);

  /**
   * Các khổ in trong {@code ids}, mọi trạng thái: hiển thị dòng in / bảng giá đã lưu khi khổ đã
   * ngừng dùng. Id không tồn tại thì không có.
   */
  List<PrintSizeResponse> getPrintSizes(Collection<Long> ids);
}
