package com.fa26se088.filmlink.service.payment.impl;

import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.payment.request.AdminCommissionFilter;
import com.fa26se088.filmlink.dto.payment.request.CreateCommissionRateRuleRequest;
import com.fa26se088.filmlink.dto.payment.request.UpdateCommissionRateRuleRequest;
import com.fa26se088.filmlink.dto.payment.response.AdminCommissionResponse;
import com.fa26se088.filmlink.dto.payment.response.CommissionRateRuleResponse;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.payment.Commission;
import com.fa26se088.filmlink.entity.payment.CommissionRateRule;
import com.fa26se088.filmlink.entity.payment.enums.CommissionRateRuleTargetType;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.repository.payment.CommissionRateRuleRepository;
import com.fa26se088.filmlink.repository.payment.CommissionRepository;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.payment.AdminCommissionService;
import com.fa26se088.filmlink.service.payment.impl.PaymentReferenceLabelReader.OrderRef;
import com.fa26se088.filmlink.service.payment.impl.PaymentReferenceLabelReader.PackageLabel;
import com.fa26se088.filmlink.service.payment.impl.PaymentReferenceLabelReader.SaleRef;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Thực thi tra cứu sổ cái hoa hồng toàn sàn và CRUD quy tắc tỷ lệ hoa hồng riêng (UC54, BR-10). */
@Service
@RequiredArgsConstructor
public class AdminCommissionServiceImpl implements AdminCommissionService {

  private static final BigDecimal MIN_RATE = BigDecimal.ZERO;
  private static final BigDecimal MAX_RATE = new BigDecimal("30.00");

  private final CommissionRepository commissionRepository;
  private final CommissionRateRuleRepository rateRuleRepository;
  private final PaymentReferenceLabelReader labelReader;
  private final AuditLogService auditLogService;

  @Override
  @Transactional(readOnly = true)
  public PageResponse<AdminCommissionResponse> searchCommissions(
      AdminCommissionFilter filter, Pageable pageable, AuthenticatedAccount adminAccount) {
    requireAdmin(adminAccount);
    Page<Commission> page =
        commissionRepository.findAll(CommissionRepository.byFilter(filter), pageable);
    if (page.isEmpty()) {
      return PageResponse.from(page, c -> null);
    }
    Map<Long, AdminCommissionResponse> enrichedById =
        enrichCommissionBatch(page.getContent()).stream()
            .collect(Collectors.toMap(AdminCommissionResponse::id, r -> r));
    return PageResponse.from(page, c -> enrichedById.get(c.getId()));
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<CommissionRateRuleResponse> listRateRules(
      CommissionRateRuleTargetType targetType,
      Long filmLabId,
      Long servicePackageId,
      Pageable pageable,
      AuthenticatedAccount adminAccount) {
    requireAdmin(adminAccount);
    Page<CommissionRateRule> page =
        rateRuleRepository.findAll(
            CommissionRateRuleRepository.byFilter(targetType, filmLabId, servicePackageId),
            pageable);
    if (page.isEmpty()) {
      return PageResponse.from(page, r -> null);
    }
    Map<Long, CommissionRateRuleResponse> enrichedById =
        enrichRateRules(page.getContent()).stream()
            .collect(Collectors.toMap(CommissionRateRuleResponse::id, r -> r));
    return PageResponse.from(page, r -> enrichedById.get(r.getId()));
  }

  /** BR-10, UC54: mỗi quy tắc chỉ gắn đúng một Lab hoặc một Service Package, tỷ lệ 0–30%. */
  @Override
  @Transactional
  public CommissionRateRuleResponse createRateRule(
      CreateCommissionRateRuleRequest request, AuthenticatedAccount adminAccount) {
    requireAdmin(adminAccount);
    boolean hasLab = request.filmLabId() != null;
    boolean hasPackage = request.servicePackageId() != null;
    if (hasLab == hasPackage) {
      throw new BusinessException(
          ErrorCode.COMMISSION_RATE_RULE_INVALID_TARGET,
          "Quy tắc hoa hồng riêng phải chỉ định đúng một trong hai: filmLabId hoặc servicePackageId.");
    }
    BigDecimal normalizedRate = validateAndNormalizeRate(request.ratePercent());

    if (hasLab) {
      if (!labelReader.labExists(request.filmLabId())) {
        throw new BusinessException(
            ErrorCode.LAB_NOT_FOUND, "Không tìm thấy Film Lab #" + request.filmLabId());
      }
      if (rateRuleRepository.existsByFilmLabId(request.filmLabId())) {
        throw new BusinessException(
            ErrorCode.COMMISSION_RATE_RULE_ALREADY_EXISTS,
            "Film Lab #" + request.filmLabId() + " đã có quy tắc tỷ lệ hoa hồng riêng.");
      }
    } else {
      if (labelReader.findPackageLabel(request.servicePackageId()).isEmpty()) {
        throw new BusinessException(
            ErrorCode.RESOURCE_NOT_FOUND,
            "Không tìm thấy gói dịch vụ #" + request.servicePackageId());
      }
      if (rateRuleRepository.existsByServicePackageId(request.servicePackageId())) {
        throw new BusinessException(
            ErrorCode.COMMISSION_RATE_RULE_ALREADY_EXISTS,
            "Gói dịch vụ #" + request.servicePackageId() + " đã có quy tắc tỷ lệ hoa hồng riêng.");
      }
    }

    CommissionRateRule entity = new CommissionRateRule();
    entity.setFilmLabId(request.filmLabId());
    entity.setServicePackageId(request.servicePackageId());
    entity.setRatePercent(normalizedRate);
    entity.setNote(blankToNull(request.note()));
    entity.setCreatedByAccountId(adminAccount.id());
    CommissionRateRule saved = rateRuleRepository.save(entity);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.COMMISSION_RATE_RULE_CREATED,
            AuditTargetType.COMMISSION_RATE_RULE,
            saved.getId(),
            null,
            null,
            toSnapshot(saved)));

    return enrichRateRules(List.of(saved)).get(0);
  }

  @Override
  @Transactional
  public CommissionRateRuleResponse updateRateRule(
      Long ruleId, UpdateCommissionRateRuleRequest request, AuthenticatedAccount adminAccount) {
    requireAdmin(adminAccount);
    CommissionRateRule entity =
        rateRuleRepository
            .findById(ruleId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.COMMISSION_RATE_RULE_NOT_FOUND,
                        "Không tìm thấy quy tắc tỷ lệ hoa hồng #" + ruleId));
    BigDecimal normalizedRate = validateAndNormalizeRate(request.ratePercent());
    Map<String, Object> before = toSnapshot(entity);

    entity.setRatePercent(normalizedRate);
    entity.setNote(blankToNull(request.note()));
    CommissionRateRule saved = rateRuleRepository.save(entity);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.COMMISSION_RATE_RULE_UPDATED,
            AuditTargetType.COMMISSION_RATE_RULE,
            saved.getId(),
            null,
            before,
            toSnapshot(saved)));

    return enrichRateRules(List.of(saved)).get(0);
  }

  @Override
  @Transactional
  public void deleteRateRule(Long ruleId, AuthenticatedAccount adminAccount) {
    requireAdmin(adminAccount);
    CommissionRateRule entity =
        rateRuleRepository
            .findById(ruleId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.COMMISSION_RATE_RULE_NOT_FOUND,
                        "Không tìm thấy quy tắc tỷ lệ hoa hồng #" + ruleId));
    Map<String, Object> before = toSnapshot(entity);
    rateRuleRepository.delete(entity);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.COMMISSION_RATE_RULE_DELETED,
            AuditTargetType.COMMISSION_RATE_RULE,
            ruleId,
            null,
            before,
            null));
  }

  private List<AdminCommissionResponse> enrichCommissionBatch(List<Commission> commissions) {
    Set<Long> labIds = new HashSet<>();
    Set<Long> orderIds = new HashSet<>();
    Set<Long> saleIds = new HashSet<>();

    for (Commission c : commissions) {
      if (c.getFilmLabId() != null) {
        labIds.add(c.getFilmLabId());
      }
      if (c.getServiceOrderId() != null) {
        orderIds.add(c.getServiceOrderId());
      }
      if (c.getConsignmentSaleId() != null) {
        saleIds.add(c.getConsignmentSaleId());
      }
    }

    Map<Long, String> labNames = labelReader.findLabNames(labIds);
    Map<Long, OrderRef> orders = labelReader.findOrderRefs(orderIds);
    Map<Long, SaleRef> sales = labelReader.findSaleRefs(saleIds);

    List<AdminCommissionResponse> result = new ArrayList<>(commissions.size());
    for (Commission c : commissions) {
      OrderRef order =
          c.getServiceOrderId() != null ? orders.get(c.getServiceOrderId()) : null;
      SaleRef sale =
          c.getConsignmentSaleId() != null ? sales.get(c.getConsignmentSaleId()) : null;
      result.add(
          new AdminCommissionResponse(
              c.getId(),
              c.getKind(),
              c.getFilmLabId(),
              c.getFilmLabId() != null ? labNames.get(c.getFilmLabId()) : null,
              c.getServiceOrderId(),
              order != null ? order.orderCode() : null,
              c.getConsignmentSaleId(),
              sale != null ? sale.saleCode() : null,
              c.getComplaintId(),
              c.getBaseAmountVnd(),
              c.getRatePercent(),
              c.getAmountVnd(),
              c.getCollectionMode(),
              c.getStatus(),
              c.getCommissionDebtId(),
              c.getEligibleAt(),
              c.getWaiverReason(),
              c.getCreatedAt(),
              c.getUpdatedAt()));
    }
    return result;
  }

  private List<CommissionRateRuleResponse> enrichRateRules(List<CommissionRateRule> rules) {
    Set<Long> labIds = new HashSet<>();
    Set<Long> packageIds = new HashSet<>();
    for (CommissionRateRule r : rules) {
      if (r.getFilmLabId() != null) {
        labIds.add(r.getFilmLabId());
      }
      if (r.getServicePackageId() != null) {
        packageIds.add(r.getServicePackageId());
      }
    }
    Map<Long, String> labNames = labelReader.findLabNames(labIds);
    Map<Long, PackageLabel> packages = labelReader.findPackageLabels(packageIds);

    List<CommissionRateRuleResponse> result = new ArrayList<>(rules.size());
    for (CommissionRateRule r : rules) {
      if (r.getFilmLabId() != null) {
        result.add(
            new CommissionRateRuleResponse(
                r.getId(),
                CommissionRateRuleTargetType.LAB,
                r.getFilmLabId(),
                labNames.get(r.getFilmLabId()),
                null,
                null,
                r.getRatePercent(),
                r.getNote(),
                r.getCreatedByAccountId(),
                r.getCreatedAt(),
                r.getUpdatedAt()));
      } else {
        PackageLabel pkg = packages.get(r.getServicePackageId());
        result.add(
            new CommissionRateRuleResponse(
                r.getId(),
                CommissionRateRuleTargetType.PACKAGE,
                pkg != null ? pkg.filmLabId() : null,
                pkg != null ? pkg.labName() : null,
                r.getServicePackageId(),
                pkg != null ? pkg.packageName() : null,
                r.getRatePercent(),
                r.getNote(),
                r.getCreatedByAccountId(),
                r.getCreatedAt(),
                r.getUpdatedAt()));
      }
    }
    return result;
  }

  private static BigDecimal validateAndNormalizeRate(BigDecimal rate) {
    if (rate == null || rate.compareTo(MIN_RATE) < 0 || rate.compareTo(MAX_RATE) > 0) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, "Tỷ lệ hoa hồng riêng phải nằm trong khoảng từ 0% đến 30%.");
    }
    return rate.setScale(2, RoundingMode.HALF_UP);
  }

  private static Map<String, Object> toSnapshot(CommissionRateRule rule) {
    Map<String, Object> snap = new LinkedHashMap<>();
    snap.put("id", rule.getId());
    if (rule.getFilmLabId() != null) {
      snap.put("filmLabId", rule.getFilmLabId());
    }
    if (rule.getServicePackageId() != null) {
      snap.put("servicePackageId", rule.getServicePackageId());
    }
    snap.put("ratePercent", rule.getRatePercent().toPlainString());
    if (rule.getNote() != null) {
      snap.put("note", rule.getNote());
    }
    return snap;
  }

  private static String blankToNull(String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  private static void requireAdmin(AuthenticatedAccount account) {
    if (account == null || account.role() != UserAccountRole.ADMIN) {
      throw new BusinessException(
          ErrorCode.ACCESS_DENIED, "Chỉ Quản trị viên mới được thực hiện thao tác này.");
    }
  }
}
