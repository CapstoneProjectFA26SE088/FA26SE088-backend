package com.fa26se088.filmlink.repository.audit;

import com.fa26se088.filmlink.dto.audit.request.AuditLogFilter;
import com.fa26se088.filmlink.entity.audit.AuditLog;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

/** Chỉ insert và đọc; không có method sửa/xoá vì bảng append-only (BR-32). */
public interface AuditLogRepository
    extends JpaRepository<AuditLog, Long>, JpaSpecificationExecutor<AuditLog> {

  /**
   * Điều kiện lọc cho màn hình Admin. Tham số {@code null} thì bỏ qua điều kiện đó. Lọc cả hai dùng
   * index {@code ix_audit_logs_target}.
   */
  static Specification<AuditLog> byTarget(AuditTargetType targetType, Long targetId) {
    return byFilter(new AuditLogFilter(targetType, null, targetId, null, null, null, null, null));
  }

  /**
   * Bộ lọc mở rộng cho Admin: lọc theo một hoặc nhiều {@code targetType}, {@code targetId}, {@code
   * action}, {@code actorAccountId}, {@code outcome} và khoảng thời gian {@code from..to} (dùng
   * BRIN index {@code ix_audit_logs_occurred_brin}).
   */
  static Specification<AuditLog> byFilter(AuditLogFilter filter) {
    return (root, query, cb) -> {
      if (filter == null) {
        return cb.conjunction();
      }
      List<Predicate> predicates = new ArrayList<>();
      Set<AuditTargetType> targets = new LinkedHashSet<>();
      if (filter.targetType() != null) {
        targets.add(filter.targetType());
      }
      if (filter.targetTypes() != null) {
        for (AuditTargetType t : filter.targetTypes()) {
          if (t != null) {
            targets.add(t);
          }
        }
      }
      if (targets.size() == 1) {
        predicates.add(cb.equal(root.get("targetType"), targets.iterator().next()));
      } else if (targets.size() > 1) {
        predicates.add(root.get("targetType").in(targets));
      }
      if (filter.targetId() != null) {
        predicates.add(cb.equal(root.get("targetId"), filter.targetId()));
      }
      if (filter.action() != null) {
        predicates.add(cb.equal(root.get("action"), filter.action()));
      }
      if (filter.actorAccountId() != null) {
        predicates.add(cb.equal(root.get("actorAccountId"), filter.actorAccountId()));
      }
      if (filter.outcome() != null) {
        predicates.add(cb.equal(root.get("outcome"), filter.outcome()));
      }
      if (filter.from() != null) {
        predicates.add(cb.greaterThanOrEqualTo(root.get("occurredAt"), filter.from()));
      }
      if (filter.to() != null) {
        predicates.add(cb.lessThanOrEqualTo(root.get("occurredAt"), filter.to()));
      }
      return cb.and(predicates.toArray(Predicate[]::new));
    };
  }
}
