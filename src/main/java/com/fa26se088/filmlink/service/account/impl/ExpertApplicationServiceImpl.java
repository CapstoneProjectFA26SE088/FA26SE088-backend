package com.fa26se088.filmlink.service.account.impl;

import com.fa26se088.filmlink.dto.account.request.RejectExpertApplicationRequest;
import com.fa26se088.filmlink.dto.account.request.SubmitExpertApplicationRequest;
import com.fa26se088.filmlink.dto.account.response.ExpertApplicantResponse;
import com.fa26se088.filmlink.dto.account.response.ExpertApplicationResponse;
import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.entity.account.ExpertUpgradeApplication;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.ExpertApplicationStatus;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.exception.GlobalExceptionHandler.FieldViolation;
import com.fa26se088.filmlink.mapper.account.ExpertApplicationMapper;
import com.fa26se088.filmlink.repository.account.ExpertUpgradeApplicationRepository;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.service.account.ExpertApplicationService;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ExpertApplicationServiceImpl implements ExpertApplicationService {

  /** UC09: mô tả tối thiểu 50 ký tự sau khi bỏ khoảng trắng hai đầu. */
  static final int MIN_EXPERIENCE_LENGTH = 50;

  /** UC10: lý do từ chối tối thiểu 10 ký tự sau khi bỏ khoảng trắng hai đầu. */
  static final int MIN_REASON_LENGTH = 10;

  /** Độ dài cột {@code portfolio_url}, tính cả ký tự xuống dòng ngăn các link. */
  static final int MAX_PORTFOLIO_LENGTH = 500;

  private static final String PORTFOLIO_URLS = "portfolioUrls";

  private final ExpertUpgradeApplicationRepository applicationRepository;
  private final UserAccountRepository userAccountRepository;
  private final ClosedOrderCountReader closedOrderCountReader;
  private final ExpertApplicationMapper mapper;
  private final AuditLogService auditLogService;
  private final ApplicationEventPublisher eventPublisher;
  private final Clock clock;

  /**
   * BR-02: chỉ Photographer chưa là Expert, mỗi tài khoản một hồ sơ chờ. Hai request cùng lúc thì
   * {@code uq_expert_upgrade_applications_one_pending} chặn request sau.
   */
  @Override
  @Transactional
  public ExpertApplicationResponse submit(Long accountId, SubmitExpertApplicationRequest request) {
    UserAccount account =
        userAccountRepository
            .findById(accountId)
            .orElseThrow(() -> notFound("Không tìm thấy tài khoản."));
    if (account.getRole() == UserAccountRole.PHOTOGRAPHY_EXPERT) {
      throw new BusinessException(
          ErrorCode.EXPERT_ALREADY_GRANTED, "Tài khoản đã là Photography Expert.");
    }
    String portfolio = joinPortfolioUrls(request.portfolioUrls());
    String experience =
        requireMinLength(
            "experienceSummary",
            request.experienceSummary(),
            MIN_EXPERIENCE_LENGTH,
            "Mô tả kinh nghiệm từ 50 tới 2000 ký tự.");
    if (applicationRepository.existsByApplicantAccountIdAndStatus(
        accountId, ExpertApplicationStatus.PENDING_REVIEW)) {
      throw pendingExists();
    }

    ExpertUpgradeApplication application = new ExpertUpgradeApplication();
    application.setApplicantAccountId(accountId);
    application.setPortfolioUrl(portfolio);
    application.setExperienceSummary(experience);
    try {
      applicationRepository.saveAndFlush(application);
    } catch (DataIntegrityViolationException ex) {
      throw pendingExists();
    }
    return mapper.toResponse(application, null);
  }

  @Override
  @Transactional(readOnly = true)
  public ExpertApplicationResponse getLatest(Long accountId) {
    return applicationRepository
        .findFirstByApplicantAccountIdOrderByCreatedAtDescIdDesc(accountId)
        .map(application -> mapper.toResponse(application, null))
        .orElseThrow(() -> notFound("Bạn chưa nộp hồ sơ Expert."));
  }

  /** CR-02: thứ tự do câu truy vấn quyết định, bỏ qua {@code sort} của client. */
  @Override
  @Transactional(readOnly = true)
  public PageResponse<ExpertApplicationResponse> getApplications(
      ExpertApplicationStatus status, Pageable pageable) {
    Page<ExpertUpgradeApplication> page =
        applicationRepository.findByStatusOrderByCreatedAtAscIdAsc(
            status, PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()));
    Map<Long, ExpertApplicantResponse> applicants =
        applicants(
            page.getContent().stream()
                .map(ExpertUpgradeApplication::getApplicantAccountId)
                .distinct()
                .toList());
    return PageResponse.from(
        page,
        application ->
            mapper.toResponse(application, applicants.get(application.getApplicantAccountId())));
  }

  @Override
  @Transactional(readOnly = true)
  public ExpertApplicationResponse getApplication(Long applicationId) {
    return toAdminResponse(requireApplication(applicationId));
  }

  /**
   * BR-02, BR-32: đổi role trên cùng tài khoản, ghi audit, báo người nộp. Không thu hồi refresh
   * token: token cấp ở lần refresh kế tiếp mang role mới.
   */
  @Override
  @Transactional
  public ExpertApplicationResponse approve(Long adminAccountId, Long applicationId) {
    ExpertUpgradeApplication application = requirePending(applicationId);
    decide(application, ExpertApplicationStatus.APPROVED, adminAccountId);

    Long applicantId = application.getApplicantAccountId();
    int updated =
        userAccountRepository.changeRole(
            applicantId,
            UserAccountRole.PHOTOGRAPHER,
            UserAccountRole.PHOTOGRAPHY_EXPERT,
            clock.instant());
    if (updated == 0) {
      throw new BusinessException(
          ErrorCode.EXPERT_ALREADY_GRANTED, "Người nộp hồ sơ không còn là Photographer.");
    }

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.EXPERT_APPLICATION_APPROVED,
            AuditTargetType.EXPERT_UPGRADE_APPLICATION,
            applicationId,
            null,
            Map.of(
                "status", ExpertApplicationStatus.PENDING_REVIEW.name(),
                "role", UserAccountRole.PHOTOGRAPHER.name()),
            Map.of(
                "status", ExpertApplicationStatus.APPROVED.name(),
                "accountId", applicantId,
                "role", UserAccountRole.PHOTOGRAPHY_EXPERT.name())));
    notifyApplicant(
        applicantId,
        "Hồ sơ Photography Expert đã được duyệt",
        "Chúc mừng, bạn đã là Photography Expert. Hãy đăng nhập lại nếu chưa thấy chức năng viết"
            + " bài.");
    return toAdminResponse(application);
  }

  @Override
  @Transactional
  public ExpertApplicationResponse reject(
      Long adminAccountId, Long applicationId, RejectExpertApplicationRequest request) {
    String reason =
        requireMinLength(
            "reason", request.reason(), MIN_REASON_LENGTH, "Lý do từ chối từ 10 tới 500 ký tự.");
    ExpertUpgradeApplication application = requirePending(applicationId);
    application.setRejectionReason(reason);
    decide(application, ExpertApplicationStatus.REJECTED, adminAccountId);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.EXPERT_APPLICATION_REJECTED,
            AuditTargetType.EXPERT_UPGRADE_APPLICATION,
            applicationId,
            null,
            Map.of("status", ExpertApplicationStatus.PENDING_REVIEW.name()),
            Map.of(
                "status", ExpertApplicationStatus.REJECTED.name(),
                "accountId", application.getApplicantAccountId(),
                "rejectionReason", reason)));
    notifyApplicant(
        application.getApplicantAccountId(),
        "Hồ sơ Photography Expert chưa được duyệt",
        "Hồ sơ của bạn chưa được duyệt. Bạn có thể xem lý do trong hồ sơ và nộp hồ sơ mới.");
    return toAdminResponse(application);
  }

  // ---------------------------------------------------------------- điều kiện

  private ExpertUpgradeApplication requireApplication(Long applicationId) {
    return applicationRepository
        .findById(applicationId)
        .orElseThrow(() -> notFound("Không tìm thấy hồ sơ Expert."));
  }

  private ExpertUpgradeApplication requirePending(Long applicationId) {
    ExpertUpgradeApplication application = requireApplication(applicationId);
    if (application.getStatus() != ExpertApplicationStatus.PENDING_REVIEW) {
      throw alreadyDecided();
    }
    return application;
  }

  /** Flush ngay: Admin quyết định sau gặp sai {@code version} thì nhận 409, không ghi gì khác. */
  private void decide(
      ExpertUpgradeApplication application, ExpertApplicationStatus status, Long adminAccountId) {
    application.setStatus(status);
    application.setReviewedByAccountId(adminAccountId);
    application.setReviewedAt(clock.instant());
    try {
      applicationRepository.saveAndFlush(application);
    } catch (OptimisticLockingFailureException ex) {
      throw alreadyDecided();
    }
  }

  /** Link http/https, mỗi link một dòng (URL hợp lệ không chứa ký tự xuống dòng). */
  private static String joinPortfolioUrls(List<String> urls) {
    String joined =
        urls.stream()
            .map(ExpertApplicationServiceImpl::requireHttpUrl)
            .collect(Collectors.joining("\n"));
    if (joined.length() > MAX_PORTFOLIO_LENGTH) {
      throw invalidField(
          PORTFOLIO_URLS, "Tổng độ dài các link tối đa " + MAX_PORTFOLIO_LENGTH + " ký tự.");
    }
    return joined;
  }

  private static String requireHttpUrl(String value) {
    String url = value == null ? "" : value.strip();
    if (!isHttpUrl(url)) {
      throw invalidField(
          PORTFOLIO_URLS, "Mỗi link phải là địa chỉ http:// hoặc https:// hợp lệ.");
    }
    return url;
  }

  private static boolean isHttpUrl(String url) {
    try {
      URI uri = new URI(url);
      return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
          && uri.getRawAuthority() != null;
    } catch (URISyntaxException ex) {
      return false;
    }
  }

  private static String requireMinLength(String field, String value, int min, String message) {
    String stripped = value.strip();
    if (stripped.codePointCount(0, stripped.length()) < min) {
      throw invalidField(field, message);
    }
    return stripped;
  }

  // ---------------------------------------------------------------- response

  private ExpertApplicationResponse toAdminResponse(ExpertUpgradeApplication application) {
    Long applicantId = application.getApplicantAccountId();
    return mapper.toResponse(application, applicants(List.of(applicantId)).get(applicantId));
  }

  /** Nạp người nộp và số đơn CLOSED một lần cho cả trang. */
  private Map<Long, ExpertApplicantResponse> applicants(List<Long> accountIds) {
    Map<Long, Long> closedOrders = closedOrderCountReader.countByPhotographers(accountIds);
    return userAccountRepository.findAllById(accountIds).stream()
        .map(
            account ->
                new ExpertApplicantResponse(
                    account.getId(),
                    account.getFullName(),
                    account.getEmail(),
                    account.getCreatedAt(),
                    closedOrders.getOrDefault(account.getId(), 0L)))
        .collect(Collectors.toMap(ExpertApplicantResponse::accountId, Function.identity()));
  }

  private void notifyApplicant(Long accountId, String title, String body) {
    eventPublisher.publishEvent(
        new NotificationEvent(accountId, NotificationType.APPLICATION_REVIEW, title, body, null));
  }

  /** Lỗi 400 cùng dạng {@code errors[]} với Bean Validation. */
  private static BusinessException invalidField(String field, String message) {
    return new BusinessException(
        ErrorCode.VALIDATION_ERROR,
        message,
        Map.of("errors", List.of(new FieldViolation(field, message))));
  }

  private static BusinessException notFound(String message) {
    return new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, message);
  }

  private static BusinessException pendingExists() {
    return new BusinessException(
        ErrorCode.EXPERT_APPLICATION_PENDING_EXISTS, "Bạn đang có một hồ sơ chờ duyệt.");
  }

  private static BusinessException alreadyDecided() {
    return new BusinessException(
        ErrorCode.EXPERT_APPLICATION_ALREADY_DECIDED, "Hồ sơ này đã được xử lý.");
  }
}
