package com.fa26se088.filmlink.dto.archive.response;

/**
 * BR-69: ảnh JPEG đã đóng bằng chứng bản quyền (watermark, EXIF/XMP tác giả). Dùng nội bộ giữa các
 * domain (F-27 gọi {@code ArchiveService#stampCopyright}), không trả thẳng ra HTTP.
 *
 * @param bytes nội dung JPEG cuối cùng
 * @param width chiều rộng (px)
 * @param height chiều cao (px)
 * @param sha256Hex SHA-256 (hex thường) của đúng {@code bytes}
 */
public record StampedImageResponse(byte[] bytes, int width, int height, String sha256Hex) {}
