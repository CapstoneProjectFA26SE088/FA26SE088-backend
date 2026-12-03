package com.fa26se088.filmlink.mapper.lab;

import com.fa26se088.filmlink.dto.lab.response.PrintPriceTierResponse;
import com.fa26se088.filmlink.dto.lab.response.PrintSizePriceResponse;
import com.fa26se088.filmlink.dto.masterdata.response.PrintSizeResponse;
import com.fa26se088.filmlink.entity.lab.PrintPriceTier;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Chuyển bảng giá in sang DTO. Viết tay, không dùng MapStruct. */
@Component
public class PrintPriceMapper {

  public PrintPriceTierResponse toTierResponse(PrintPriceTier tier) {
    return new PrintPriceTierResponse(tier.getMinQuantity(), tier.getUnitPriceVnd());
  }

  /**
   * Gom các bậc theo khổ. Thứ tự khổ theo {@code sizes} (service đọc sẵn qua domain masterdata,
   * nhỏ trước); khổ không có trong {@code sizes} hoặc không có bậc nào thì bỏ.
   */
  public List<PrintSizePriceResponse> toSizePriceResponses(
      List<PrintPriceTier> tiers, List<PrintSizeResponse> sizes) {
    Map<Long, List<PrintPriceTier>> tiersBySize =
        tiers.stream().collect(Collectors.groupingBy(PrintPriceTier::getPrintSizeId));
    return sizes.stream()
        .filter(size -> tiersBySize.containsKey(size.id()))
        .map(
            size ->
                new PrintSizePriceResponse(
                    size.id(),
                    size.code(),
                    size.displayName(),
                    tiersBySize.get(size.id()).stream()
                        .sorted(Comparator.comparing(PrintPriceTier::getMinQuantity))
                        .map(this::toTierResponse)
                        .toList()))
        .toList();
  }
}
