package com.fa26se088.filmlink.mapper.masterdata;

import com.fa26se088.filmlink.dto.masterdata.response.PrintSizeResponse;
import com.fa26se088.filmlink.entity.masterdata.PrintSize;
import org.springframework.stereotype.Component;

/** Chuyển khổ ảnh in sang DTO. Viết tay, không dùng MapStruct. */
@Component
public class PrintSizeMapper {

  public PrintSizeResponse toResponse(PrintSize size) {
    return new PrintSizeResponse(
        size.getId(),
        size.getCode(),
        size.getDisplayName(),
        size.getDescription(),
        size.getWidthMm(),
        size.getHeightMm(),
        size.getStatus());
  }
}
