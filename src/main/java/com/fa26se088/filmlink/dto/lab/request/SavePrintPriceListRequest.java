package com.fa26se088.filmlink.dto.lab.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * UC13, BR-63: thay toàn bộ bảng giá in của lab. {@code sizes} rỗng = lab không nhận in. Mỗi khổ
 * chỉ xuất hiện một lần.
 */
public record SavePrintPriceListRequest(
    @NotNull @Size(max = 50) List<@NotNull @Valid PrintSizePriceRequest> sizes) {}
