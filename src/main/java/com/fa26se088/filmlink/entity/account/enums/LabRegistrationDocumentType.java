package com.fa26se088.filmlink.entity.account.enums;

/**
 * Loại tài liệu pháp lý đính kèm trong đơn đăng ký mở Film Lab (UC07, UC08).
 *
 * <p>Khớp với ràng buộc {@code ck_lab_registration_documents_doc_type} trong PostgreSQL.
 */
public enum LabRegistrationDocumentType {
  BUSINESS_LICENSE,
  OTHER
}
