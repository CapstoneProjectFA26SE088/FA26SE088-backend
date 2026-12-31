package com.fa26se088.filmlink.service.ai.quality;

import java.math.BigDecimal;

/**
 * UC57, BR-30: ngưỡng chấm chất lượng scan (tham số {@code SCAN_QUALITY_*}).
 *
 * @param analysisEdgePx cạnh dài ảnh khi đo
 * @param minSharpness phương sai Laplacian dưới mức này là mờ
 * @param clippedMaxPercent % điểm bết tối / cháy sáng từ mức này trở lên là sai phơi sáng
 * @param meanLumaMin luma trung bình dưới mức này là thiếu sáng
 * @param meanLumaMax luma trung bình trên mức này là thừa sáng
 * @param minLongEdgePx cạnh dài Preview Scan dưới mức này là thiếu độ phân giải
 * @param lowDetailStdDev độ lệch chuẩn luma dưới mức này là ảnh ít chi tiết, không kết luận mờ
 */
public record ScanQualityThresholds(
    int analysisEdgePx,
    BigDecimal minSharpness,
    double clippedMaxPercent,
    int meanLumaMin,
    int meanLumaMax,
    int minLongEdgePx,
    BigDecimal lowDetailStdDev) {}
