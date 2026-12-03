package com.fa26se088.filmlink.dto.lab.response;

/** Một bậc giá in (BR-63): áp cho số lượng từ {@code minQuantity} tấm trở lên. */
public record PrintPriceTierResponse(short minQuantity, long unitPriceVnd) {}
