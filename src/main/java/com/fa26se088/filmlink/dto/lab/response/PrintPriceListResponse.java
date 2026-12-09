package com.fa26se088.filmlink.dto.lab.response;

import java.util.List;

/**
 * Bảng giá in của lab (UC13, BR-63); {@code sizes} sắp theo kích thước khổ, nhỏ trước. Rỗng = lab
 * không nhận in.
 */
public record PrintPriceListResponse(List<PrintSizePriceResponse> sizes) {}
