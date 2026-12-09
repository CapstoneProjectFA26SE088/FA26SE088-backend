package com.fa26se088.filmlink.dto.ai.response;

/**
 * Cân bằng màu của ảnh âm bản đã đảo (UC78, BR-72). Cùng khoảng và đơn vị với {@code
 * scan.temperature} / {@code scan.tint} của profile F-26 (-100..100), để FE dùng chung slider.
 *
 * @param temperature âm = lạnh / xanh, dương = ấm / vàng
 * @param tint âm = xanh lá, dương = hồng / magenta
 * @param explanation câu giải thích tiếng Việt (gợi ý); {@code null} với giá trị đã lưu
 */
public record ColorBalanceResponse(Integer temperature, Integer tint, String explanation) {}
