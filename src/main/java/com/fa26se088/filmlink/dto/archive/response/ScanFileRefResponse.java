package com.fa26se088.filmlink.dto.archive.response;

/**
 * Tham chiếu nội bộ tới một ảnh xem trước (UC40: domain ai tải ảnh để phân tích, domain order kiểm
 * quyền theo {@code filmRollId}). Dùng giữa các domain, <b>không</b> trả thẳng ra HTTP ({@code
 * blobKey} là khoá lưu trữ nội bộ).
 *
 * @param id id {@code scan_files}
 * @param filmRollId cuộn chứa ảnh
 * @param frameNumber số khung
 * @param blobKey khoá file trong storage
 * @param current ảnh còn hiện hành ({@code is_current})
 * @param widthPx chiều rộng Preview Scan đã lưu (UC57)
 * @param heightPx chiều cao Preview Scan đã lưu (UC57)
 */
public record ScanFileRefResponse(
    Long id,
    Long filmRollId,
    Short frameNumber,
    String blobKey,
    boolean current,
    Short widthPx,
    Short heightPx) {}
