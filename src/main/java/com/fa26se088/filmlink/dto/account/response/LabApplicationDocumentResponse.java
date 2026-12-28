package com.fa26se088.filmlink.dto.account.response;

import com.fa26se088.filmlink.entity.account.enums.LabRegistrationDocumentType;

/**
 * Thông tin tài liệu đính kèm trong đơn đăng ký lab (UC07, UC08).
 *
 * @param id ID tài liệu
 * @param fileName tên file gốc
 * @param contentType loại MIME của file
 * @param sizeBytes dung lượng file (bytes)
 * @param documentType loại giấy tờ (BUSINESS_LICENSE | OTHER)
 * @param url đường dẫn tải file (signed URL)
 */
public record LabApplicationDocumentResponse(
    Long id,
    String fileName,
    String contentType,
    Long sizeBytes,
    LabRegistrationDocumentType documentType,
    String url) {}

