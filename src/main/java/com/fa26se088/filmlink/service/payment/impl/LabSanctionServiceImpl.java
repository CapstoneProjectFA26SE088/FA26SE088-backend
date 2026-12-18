package com.fa26se088.filmlink.service.payment.impl;

import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.payment.request.CreateManualDebtReminderRequest;
import com.fa26se088.filmlink.dto.payment.response.CommissionDebtReminderResponse;
import com.fa26se088.filmlink.dto.payment.response.LabSanctionResponse;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.entity.payment.CommissionDebt;
import com.fa26se088.filmlink.entity.payment.CommissionDebtReminder;
import com.fa26se088.filmlink.entity.payment.LabSanction;
import com.fa26se088.filmlink.entity.payment.enums.CommissionDebtStatus;
import com.fa26se088.filmlink.entity.payment.enums.DebtReminderType;
import com.fa26se088.filmlink.entity.payment.enums.SanctionLiftReason;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.repository.payment.CommissionDebtReminderRepository;
import com.fa26se088.filmlink.repository.payment.CommissionDebtRepository;
import com.fa26se088.filmlink.repository.payment.LabSanctionRepository;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import com.fa26se088.filmlink.service.notification.NotificationService;
import com.fa26se088.filmlink.service.payment.LabSanctionService;
import com.fa26se088.filmlink.service.payment.impl.PaymentReferenceLabelReader.AccountLabel;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Thực thi chế tài nợ hoa hồng quá hạn (UC34, BR-21) và nhắc nợ tự động / thủ công (BR-22). */
@Slf4j
@Service
@RequiredArgsConstructor
public class LabSanctionServiceImpl implements LabSanctionService {

  private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
  private static final Set<Integer> AUTO_REMINDER_DAYS = Set.of(1, 5, 8);

  private final LabSanctionRepository sanctionRepository;
  private final CommissionDebtRepository debtRepository;
  private final CommissionDebtReminderRepository reminderRepository;
  private final SystemParameterService systemParameterService;
  private final FilmLabService filmLabService;
  private final NotificationService notificationService;
  private final AuditLogService auditLogService;
  private final PaymentReferenceLabelReader labelReader;
  private final Clock clock;

  /**
   * UC34, BR-21: mức chế tài tính theo kỳ nợ quá hạn lâu nhất của từng Lab. Mức mới cao hơn mức
   * đang áp dụng thì đóng dòng cũ ({@code ESCALATED}) rồi ghi dòng mới và thông báo chủ Lab.
   */
  @Override
  @Transactional
  public int evaluateOverdueSanctions() {
    LocalDate today = LocalDate.now(clock.withZone(VIETNAM_ZONE));
    int level1Days = intParam(SystemParameterKey.SANCTION_LEVEL_1_DAYS, 1);
    int level2Days = intParam(SystemParameterKey.SANCTION_LEVEL_2_DAYS, 15);
    int level3Days = intParam(SystemParameterKey.SANCTION_LEVEL_3_DAYS, 30);

    List<CommissionDebt> overdueDebts =
        debtRepository.findByStatusNotAndDueDateBefore(CommissionDebtStatus.PAID, today);
    Map<Long, List<CommissionDebt>> byLab =
        overdueDebts.stream().collect(Collectors.groupingBy(CommissionDebt::getFilmLabId));

    int changed = 0;
    Instant now = clock.instant();

    for (Map.Entry<Long, List<CommissionDebt>> entry : byLab.entrySet()) {
      Long labId = entry.getKey();
      CommissionDebt oldest =
          entry.getValue().stream()
              .min(Comparator.comparing(CommissionDebt::getDueDate))
              .orElseThrow();
      long daysOverdue = ChronoUnit.DAYS.between(oldest.getDueDate(), today);
      short targetLevel = resolveLevel(daysOverdue, level1Days, level2Days, level3Days);
      if (targetLevel <= 0) {
        continue;
      }

      Optional<LabSanction> activeOpt = sanctionRepository.findByFilmLabIdAndLiftedAtIsNull(labId);
      if (activeOpt.isPresent()) {
        LabSanction active = activeOpt.get();
        if (active.getSanctionLevel() >= targetLevel) {
          continue;
        }
        active.setLiftedAt(now);
        active.setLiftReason(SanctionLiftReason.ESCALATED);
        sanctionRepository.saveAndFlush(active);
      }

      LabSanction created = new LabSanction();
      created.setFilmLabId(labId);
      created.setCommissionDebtId(oldest.getId());
      created.setSanctionLevel(targetLevel);
      created.setAppliedAt(now);
      LabSanction saved = sanctionRepository.save(created);
      changed++;

      auditLogService.recordSuccess(
          new AuditEntry(
              AuditAction.LAB_SANCTION_APPLIED,
              AuditTargetType.LAB_SANCTION,
              saved.getId(),
              "Áp dụng chế tài mức "
                  + targetLevel
                  + " cho Lab #"
                  + labId
                  + " do kỳ nợ #"
                  + oldest.getId()
                  + " quá hạn "
                  + daysOverdue
                  + " ngày",
              null,
              Map.of(
                  "filmLabId",
                  labId,
                  "commissionDebtId",
                  oldest.getId(),
                  "sanctionLevel",
                  targetLevel,
                  "daysOverdue",
                  daysOverdue)));

      notifyLabOwner(
          labId,
          "Áp dụng chế tài công nợ mức " + targetLevel,
          "Kỳ nợ hoa hồng tháng "
              + oldest.getBillingPeriod()
              + " đã quá hạn "
              + daysOverdue
              + " ngày. Lab đang chịu chế tài mức "
              + targetLevel
              + ".");
    }
    return changed;
  }

  /** BR-22: nhắc nợ tự động vào các ngày quá hạn 1, 5, 8 (idempotent mỗi kỳ nợ + mốc ngày). */
  @Override
  @Transactional
  public int sendDueAutoReminders() {
    LocalDate today = LocalDate.now(clock.withZone(VIETNAM_ZONE));
    List<CommissionDebt> overdueDebts =
        debtRepository.findByStatusNotAndDueDateBefore(CommissionDebtStatus.PAID, today);
    Instant now = clock.instant();
    int sent = 0;

    for (CommissionDebt debt : overdueDebts) {
      int daysOverdue = (int) ChronoUnit.DAYS.between(debt.getDueDate(), today);
      if (!AUTO_REMINDER_DAYS.contains(daysOverdue)) {
        continue;
      }
      short milestone = (short) daysOverdue;
      if (reminderRepository.existsByCommissionDebtIdAndReminderDay(debt.getId(), milestone)) {
        continue;
      }
      CommissionDebtReminder reminder = new CommissionDebtReminder();
      reminder.setCommissionDebtId(debt.getId());
      reminder.setReminderType(DebtReminderType.AUTO);
      reminder.setReminderDay(milestone);
      reminder.setRemindedAt(now);
      reminderRepository.save(reminder);
      sent++;

      notifyLabOwner(
          debt.getFilmLabId(),
          "Nhắc nợ hoa hồng tháng " + debt.getBillingPeriod(),
          "Kỳ nợ hoa hồng "
              + debt.getTotalAmountVnd()
              + " VND đã quá hạn "
              + daysOverdue
              + " ngày. Vui lòng chuyển khoản thanh toán để tránh nâng mức chế tài.");
    }
    return sent;
  }

  @Override
  @Transactional
  public boolean liftIfNoOverdueDebts(Long filmLabId) {
    Optional<LabSanction> activeOpt =
        sanctionRepository.findByFilmLabIdAndLiftedAtIsNull(filmLabId);
    if (activeOpt.isEmpty()) {
      return false;
    }
    LocalDate today = LocalDate.now(clock.withZone(VIETNAM_ZONE));
    List<CommissionDebt> remainingOverdue =
        debtRepository.findByFilmLabIdAndStatusNotAndDueDateBefore(
            filmLabId, CommissionDebtStatus.PAID, today);
    if (!remainingOverdue.isEmpty()) {
      return false;
    }

    LabSanction active = activeOpt.get();
    Instant now = clock.instant();
    active.setLiftedAt(now);
    active.setLiftReason(SanctionLiftReason.DEBT_PAID);
    LabSanction saved = sanctionRepository.save(active);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.LAB_SANCTION_LIFTED,
            AuditTargetType.LAB_SANCTION,
            saved.getId(),
            "Gỡ chế tài mức "
                + saved.getSanctionLevel()
                + " cho Lab #"
                + filmLabId
                + " sau khi tất toán nợ quá hạn",
            Map.of("liftedAt", "null", "sanctionLevel", saved.getSanctionLevel()),
            Map.of(
                "liftedAt",
                now.toString(),
                "liftReason",
                SanctionLiftReason.DEBT_PAID.name())));

    notifyLabOwner(
        filmLabId,
        "Đã gỡ chế tài công nợ",
        "Nền tảng đã xác nhận tất toán nợ quá hạn và khôi phục quyền hoạt động bình thường cho Lab.");
    return true;
  }

  @Override
  @Transactional
  public CommissionDebtReminderResponse recordManualReminder(
      Long debtId, CreateManualDebtReminderRequest request, AuthenticatedAccount adminAccount) {
    requireAdmin(adminAccount);
    CommissionDebt debt =
        debtRepository
            .findById(debtId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.RESOURCE_NOT_FOUND, "Không tìm thấy kỳ nợ hoa hồng."));
    String outcome = request.contactOutcome().trim();
    if (outcome.isEmpty()) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, "Kết quả liên hệ nhắc nợ không được để trống.");
    }

    Instant now = clock.instant();
    CommissionDebtReminder reminder = new CommissionDebtReminder();
    reminder.setCommissionDebtId(debt.getId());
    reminder.setReminderType(DebtReminderType.MANUAL);
    reminder.setReminderDay(null);
    reminder.setContactedByAccountId(adminAccount.id());
    reminder.setContactOutcome(outcome);
    reminder.setRemindedAt(now);
    CommissionDebtReminder saved = reminderRepository.save(reminder);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.COMMISSION_DEBT_REMINDER_RECORDED,
            AuditTargetType.COMMISSION_DEBT,
            debt.getId(),
            "Admin #" + adminAccount.id() + " ghi nhận liên hệ nhắc nợ kỳ #" + debt.getId(),
            null,
            Map.of("reminderId", saved.getId(), "contactOutcome", outcome)));

    AccountLabel actor = labelReader.findAccountLabels(Set.of(adminAccount.id())).get(adminAccount.id());
    return new CommissionDebtReminderResponse(
        saved.getId(),
        saved.getCommissionDebtId(),
        saved.getReminderType(),
        saved.getReminderDay(),
        saved.getContactedByAccountId(),
        actor != null ? actor.email() : adminAccount.email(),
        saved.getContactOutcome(),
        saved.getRemindedAt());
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<LabSanctionResponse> listSanctions(
      Boolean activeOnly,
      Short sanctionLevel,
      Long filmLabId,
      Pageable pageable,
      AuthenticatedAccount adminAccount) {
    requireAdmin(adminAccount);
    Page<LabSanction> page =
        sanctionRepository.findAll(
            LabSanctionRepository.byFilter(activeOnly, sanctionLevel, filmLabId), pageable);
    if (page.isEmpty()) {
      return PageResponse.from(page, s -> null);
    }

    Set<Long> labIds = new HashSet<>();
    Set<Long> debtIds = new HashSet<>();
    for (LabSanction s : page.getContent()) {
      labIds.add(s.getFilmLabId());
      debtIds.add(s.getCommissionDebtId());
    }
    Map<Long, String> labNames = labelReader.findLabNames(labIds);
    Map<Long, CommissionDebt> debtsById = new HashMap<>();
    for (CommissionDebt d : debtRepository.findAllById(debtIds)) {
      debtsById.put(d.getId(), d);
    }
    LocalDate today = LocalDate.now(clock.withZone(VIETNAM_ZONE));

    return PageResponse.from(
        page,
        s -> toSanctionResponse(s, labNames.get(s.getFilmLabId()), debtsById.get(s.getCommissionDebtId()), today));
  }

  static LabSanctionResponse toSanctionResponse(
      LabSanction s, String labName, CommissionDebt debt, LocalDate today) {
    if (s == null) {
      return null;
    }
    int daysOverdue = 0;
    LocalDate period = null;
    if (debt != null) {
      period = debt.getBillingPeriod();
      if (debt.getStatus() != CommissionDebtStatus.PAID && debt.getDueDate().isBefore(today)) {
        daysOverdue = (int) ChronoUnit.DAYS.between(debt.getDueDate(), today);
      }
    }
    return new LabSanctionResponse(
        s.getId(),
        s.getFilmLabId(),
        labName,
        s.getCommissionDebtId(),
        period,
        daysOverdue,
        s.getSanctionLevel(),
        s.getAppliedAt(),
        s.getLiftedAt(),
        s.getLiftReason());
  }

  private static short resolveLevel(long daysOverdue, int l1, int l2, int l3) {
    if (daysOverdue >= l3) {
      return 3;
    }
    if (daysOverdue >= l2) {
      return 2;
    }
    if (daysOverdue >= l1) {
      return 1;
    }
    return 0;
  }

  private int intParam(SystemParameterKey key, int fallback) {
    Integer val = systemParameterService.getInteger(key);
    return val != null ? val : fallback;
  }

  private void notifyLabOwner(Long filmLabId, String title, String message) {
    try {
      Long ownerId = filmLabService.getLabForOrdering(filmLabId).ownerAccountId();
      notificationService.notify(ownerId, NotificationType.PAYMENT, title, message, null);
    } catch (RuntimeException ex) {
      log.warn("[LabSanctionService] Không gửi được thông báo cho Lab #{}: {}", filmLabId, ex.getMessage());
    }
  }

  private static void requireAdmin(AuthenticatedAccount account) {
    if (account == null || account.role() != UserAccountRole.ADMIN) {
      throw new BusinessException(
          ErrorCode.ACCESS_DENIED, "Chỉ Quản trị viên mới được thực hiện thao tác này.");
    }
  }
}
