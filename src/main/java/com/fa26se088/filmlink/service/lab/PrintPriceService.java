package com.fa26se088.filmlink.service.lab;

import com.fa26se088.filmlink.dto.lab.request.SavePrintPriceListRequest;
import com.fa26se088.filmlink.dto.lab.response.PrintPriceListResponse;
import com.fa26se088.filmlink.dto.lab.response.PrintSizePriceResponse;
import java.util.List;

/**
 * UC13, BR-63: bảng giá in của lab (khổ ảnh × bậc số lượng). Film Lab Owner chỉ thao tác trên lab
 * của mình ({@link LabAccessService}); domain order đọc giá qua {@link
 * FilmLabService#getPrintPricesForOrdering}.
 */
public interface PrintPriceService {

  /** UC13: bảng giá in của lab mình; khổ đã ngừng dùng vẫn hiện để chủ lab thấy và sửa. */
  PrintPriceListResponse getMyPrintPrices(Long ownerAccountId);

  /** UC13, BR-63: thay toàn bộ bảng giá in của lab mình trong một transaction. */
  PrintPriceListResponse replaceMyPrintPrices(
      Long ownerAccountId, SavePrintPriceListRequest request);

  /** UC05: giá in hiển thị trên trang lab công khai, chỉ khổ còn ACTIVE (BR-16). */
  List<PrintSizePriceResponse> getPublicPrintPrices(Long filmLabId);
}
