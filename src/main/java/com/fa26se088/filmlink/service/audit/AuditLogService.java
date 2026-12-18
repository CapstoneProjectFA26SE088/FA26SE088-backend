package com.fa26se088.filmlink.service.audit;

import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.audit.request.AuditLogFilter;
import com.fa26se088.filmlink.dto.audit.response.AuditLogResponse;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import org.springframework.data.domain.Pageable;

/**
 * BR-32 (CR-16, NFR-SEC-08): ghi audit log cho thao tác nhạy cảm — actor, action, target, thời
 * điểm, kết quả. Log chỉ ghi thêm, không sửa; giữ tối thiểu 12 tháng.
 */
public interface AuditLogService {

  /** BR-32: ghi thao tác <b>thành công</b>. Chạy chung transaction của nghiệp vụ. */
  void recordSuccess(AuditEntry entry);

  /** BR-32: ghi thao tác <b>thất bại</b>. Chạy transaction riêng (REQUIRES_NEW). */
  void recordFailure(AuditEntry entry);

  /** Admin xem audit log, mới nhất trước; lọc theo {@code targetType}, {@code targetId}. */
  PageResponse<AuditLogResponse> search(
      AuditTargetType targetType, Long targetId, Pageable pageable);

  /** Admin xem audit log với bộ lọc mở rộng (nhiều targetType, action, actor, outcome, từ/đến). */
  PageResponse<AuditLogResponse> search(AuditLogFilter filter, Pageable pageable);
}
