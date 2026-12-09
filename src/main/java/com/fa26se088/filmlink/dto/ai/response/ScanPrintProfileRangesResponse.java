package com.fa26se088.filmlink.dto.ai.response;

import com.fa26se088.filmlink.dto.common.profile.PaperSurface;
import com.fa26se088.filmlink.dto.common.profile.ProfileValidator.Range;
import java.util.List;
import java.util.Map;

/**
 * UC77, BR-71: khoảng giá trị để web / mobile dựng slider (một nguồn duy nhất: {@code
 * ProfileValidator}).
 *
 * @param scan trường scan → {min, max, step}
 * @param print trường in dạng số → {min, max, step}
 * @param paperSurfaces các bề mặt giấy hợp lệ
 * @param defaultPaperSurface bề mặt mặc định khi không chọn
 */
public record ScanPrintProfileRangesResponse(
    Map<String, Range> scan,
    Map<String, Range> print,
    List<PaperSurface> paperSurfaces,
    PaperSurface defaultPaperSurface) {}
