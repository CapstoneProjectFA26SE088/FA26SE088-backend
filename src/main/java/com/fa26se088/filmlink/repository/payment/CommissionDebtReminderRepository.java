package com.fa26se088.filmlink.repository.payment;

import com.fa26se088.filmlink.entity.payment.CommissionDebtReminder;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/** Repository append-only cho {@link CommissionDebtReminder}. */
@Repository
public interface CommissionDebtReminderRepository
    extends JpaRepository<CommissionDebtReminder, Long> {

  List<CommissionDebtReminder> findByCommissionDebtIdOrderByRemindedAtDesc(Long commissionDebtId);

  boolean existsByCommissionDebtIdAndReminderDay(Long commissionDebtId, Short reminderDay);
}
