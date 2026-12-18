package com.fa26se088.filmlink.service.payment;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.payment.request.AdminCommissionFilter;
import com.fa26se088.filmlink.dto.payment.request.CreateCommissionRateRuleRequest;
import com.fa26se088.filmlink.dto.payment.request.UpdateCommissionRateRuleRequest;
import com.fa26se088.filmlink.dto.payment.response.AdminCommissionResponse;
import com.fa26se088.filmlink.dto.payment.response.CommissionRateRuleResponse;
import com.fa26se088.filmlink.entity.payment.enums.CommissionRateRuleTargetType;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import org.springframework.data.domain.Pageable;

/** Quản trị sổ cái hoa hồng toàn hệ thống và quy tắc tỷ lệ hoa hồng riêng cho Admin (UC54, BR-10). */
public interface AdminCommissionService {

  /** Sổ cái hoa hồng toàn hệ thống có phân trang và bộ lọc đa tiêu chí. */
  PageResponse<AdminCommissionResponse> searchCommissions(
      AdminCommissionFilter filter, Pageable pageable, AuthenticatedAccount adminAccount);

  /** Danh sách quy tắc tỷ lệ hoa hồng riêng theo Film Lab hoặc Service Package. */
  PageResponse<CommissionRateRuleResponse> listRateRules(
      CommissionRateRuleTargetType targetType,
      Long filmLabId,
      Long servicePackageId,
      Pageable pageable,
      AuthenticatedAccount adminAccount);

  /** UC54, BR-10: tạo mới quy tắc tỷ lệ hoa hồng riêng (0–30%). */
  CommissionRateRuleResponse createRateRule(
      CreateCommissionRateRuleRequest request, AuthenticatedAccount adminAccount);

  /** UC54, BR-10: cập nhật tỷ lệ hoa hồng riêng (0–30%) và ghi chú. */
  CommissionRateRuleResponse updateRateRule(
      Long ruleId, UpdateCommissionRateRuleRequest request, AuthenticatedAccount adminAccount);

  /** UC54, BR-10: xoá quy tắc tỷ lệ hoa hồng riêng (quay về dùng quy tắc Lab / tham số mặc định). */
  void deleteRateRule(Long ruleId, AuthenticatedAccount adminAccount);
}
