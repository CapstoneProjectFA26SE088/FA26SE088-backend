package com.fa26se088.filmlink.entity.payment;

import com.fa26se088.filmlink.entity.payment.enums.DebtReminderType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Lịch sử nhắc nợ tự động (ngày 1, 5, 8) và liên hệ nhắc nợ thủ công của Admin từ ngày 11 (BR-22),
 * bảng {@code commission_debt_reminders}. Bảng append-only nên không kế thừa {@code BaseEntity}.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "commission_debt_reminders")
public class CommissionDebtReminder {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "commission_debt_id", nullable = false)
  private Long commissionDebtId;

  @Enumerated(EnumType.STRING)
  @Column(name = "reminder_type", nullable = false, length = 10)
  private DebtReminderType reminderType;

  @Column(name = "reminder_day")
  private Short reminderDay;

  @Column(name = "contacted_by_account_id")
  private Long contactedByAccountId;

  @Column(name = "contact_outcome", length = 1000)
  private String contactOutcome;

  @Column(name = "reminded_at", nullable = false)
  private Instant remindedAt;
}
