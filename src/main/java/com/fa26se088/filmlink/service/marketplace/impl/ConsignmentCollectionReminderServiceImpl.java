package com.fa26se088.filmlink.service.marketplace.impl;

import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentSale;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentHandoverMethod;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentPaymentMethod;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentSaleStatus;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentSaleRepository;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.marketplace.ConsignmentCollectionReminderService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Triển khai Non-Screen #28, UH-47: nhắc nhận thiết bị ký gửi ngày 7 (0→1), ngày 12 (1→2) và cảnh
 * báo Admin 1 lần ở ngày 14 (không vượt quá giới hạn 0..2 của {@code ck_consignment_sales_reminders}).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConsignmentCollectionReminderServiceImpl
    implements ConsignmentCollectionReminderService {

  private static final int FIRST_REMINDER_DAYS = 7;
  private static final int SECOND_REMINDER_DAYS = 12;
  private static final int DEFAULT_ADMIN_ALERT_DAYS = 14;

  private static final String ELIGIBLE_SALES_SQL =
      """
      SELECT s.id AS sale_id, MIN(p.succeeded_at) AS paid_at
      FROM consignment_sales s
      JOIN payments p
        ON p.consignment_sale_id = s.id
       AND p.purpose = 'SALE_PAYMENT'
       AND p.status = 'SUCCEEDED'
       AND p.succeeded_at IS NOT NULL
      WHERE s.payment_method = 'ONLINE'
        AND s.handover_method = 'PICKUP_AT_LAB'
        AND s.status = 'AWAITING_HANDOVER'
        AND s.handed_over_at IS NULL
      GROUP BY s.id
      ORDER BY s.id ASC
      """;

  private static final String ADMIN_ALERTED_SQL =
      """
      SELECT EXISTS (
        SELECT 1 FROM audit_logs
        WHERE target_type = 'CONSIGNMENT_SALE'
          AND target_id = :saleId
          AND action = 'CONSIGNMENT_UNCOLLECTED_ADMIN_ALERTED'
      )
      """;

  private static final String ACTIVE_ADMINS_SQL =
      "SELECT id FROM user_accounts WHERE role = 'ADMIN' AND status = 'ACTIVE'";

  private final ConsignmentSaleRepository saleRepository;
  private final NamedParameterJdbcTemplate jdbcTemplate;
  private final SystemParameterService systemParameterService;
  private final AuditLogService auditLogService;
  private final ApplicationEventPublisher eventPublisher;
  private final PlatformTransactionManager transactionManager;
  private final Clock clock;

  private record CandidateSale(Long saleId, Instant paidAt) {}

  @Override
  public int processUncollectedReminders() {
    Instant now = clock.instant();
    Integer param =
        systemParameterService.getInteger(SystemParameterKey.CONSIGNMENT_UNCOLLECTED_ADMIN_DAYS);
    int adminAlertDays = param != null ? param : DEFAULT_ADMIN_ALERT_DAYS;

    List<CandidateSale> candidates =
        jdbcTemplate.query(
            ELIGIBLE_SALES_SQL,
            Map.of(),
            (rs, rowNum) -> {
              Timestamp ts = rs.getTimestamp("paid_at");
              return new CandidateSale(rs.getLong("sale_id"), ts != null ? ts.toInstant() : null);
            });

    TransactionTemplate requiresNew = new TransactionTemplate(transactionManager);
    requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

    int processed = 0;
    for (CandidateSale candidate : candidates) {
      if (candidate.paidAt() == null) {
        continue;
      }
      Boolean handled =
          requiresNew.execute(
              status -> processSingleSale(candidate.saleId(), candidate.paidAt(), now, adminAlertDays));
      if (Boolean.TRUE.equals(handled)) {
        processed++;
      }
    }
    return processed;
  }

  private boolean processSingleSale(
      Long saleId, Instant paidAt, Instant now, int adminAlertDays) {
    ConsignmentSale sale = saleRepository.findByIdForUpdate(saleId).orElse(null);
    if (sale == null
        || sale.getStatus() != ConsignmentSaleStatus.AWAITING_HANDOVER
        || sale.getHandedOverAt() != null
        || sale.getPaymentMethod() != ConsignmentPaymentMethod.ONLINE
        || sale.getHandoverMethod() != ConsignmentHandoverMethod.PICKUP_AT_LAB) {
      return false;
    }

    long elapsedDays = Duration.between(paidAt, now).toDays();
    short currentCount =
        sale.getCollectionReminderCount() != null ? sale.getCollectionReminderCount() : 0;

    if (elapsedDays >= adminAlertDays) {
      Boolean alreadyAlerted =
          jdbcTemplate.queryForObject(
              ADMIN_ALERTED_SQL, Map.of("saleId", saleId), Boolean.class);
      if (Boolean.TRUE.equals(alreadyAlerted)) {
        return false;
      }
      if (currentCount < 2) {
        sale.setCollectionReminderCount((short) 2);
        saleRepository.saveAndFlush(sale);
      }
      List<Long> adminIds = jdbcTemplate.queryForList(ACTIVE_ADMINS_SQL, Map.of(), Long.class);
      for (Long adminId : adminIds) {
        eventPublisher.publishEvent(
            new NotificationEvent(
                adminId,
                NotificationType.MARKETPLACE,
                "Cảnh báo đơn ký gửi chưa nhận hàng quá " + adminAlertDays + " ngày",
                "Giao dịch ký gửi "
                    + sale.getSaleCode()
                    + " đã thanh toán trực tuyến từ "
                    + elapsedDays
                    + " ngày trước nhưng người mua chưa đến Lab nhận thiết bị.",
                null));
      }
      auditLogService.recordSuccess(
          new AuditEntry(
              AuditAction.CONSIGNMENT_UNCOLLECTED_ADMIN_ALERTED,
              AuditTargetType.CONSIGNMENT_SALE,
              saleId,
              "System cảnh báo Admin giao dịch ký gửi "
                  + sale.getSaleCode()
                  + " chưa nhận hàng quá "
                  + adminAlertDays
                  + " ngày",
              null,
              Map.of(
                  "saleCode", sale.getSaleCode(),
                  "elapsedDays", elapsedDays,
                  "collectionReminderCount", sale.getCollectionReminderCount())));
      return true;
    }

    if (elapsedDays >= SECOND_REMINDER_DAYS && currentCount < 2) {
      sale.setCollectionReminderCount((short) 2);
      saleRepository.saveAndFlush(sale);
      eventPublisher.publishEvent(
          new NotificationEvent(
              sale.getBuyerAccountId(),
              NotificationType.MARKETPLACE,
              "Nhắc lần 2: Vui lòng đến Lab nhận thiết bị " + sale.getSaleCode(),
              "Giao dịch ký gửi "
                  + sale.getSaleCode()
                  + " đã thanh toán "
                  + elapsedDays
                  + " ngày. Vui lòng sớm đến Film Lab nhận thiết bị trước ngày thứ "
                  + adminAlertDays
                  + ".",
              null));
      return true;
    }

    if (elapsedDays >= FIRST_REMINDER_DAYS && currentCount < 1) {
      sale.setCollectionReminderCount((short) 1);
      saleRepository.saveAndFlush(sale);
      eventPublisher.publishEvent(
          new NotificationEvent(
              sale.getBuyerAccountId(),
              NotificationType.MARKETPLACE,
              "Nhắc lần 1: Vui lòng đến Lab nhận thiết bị " + sale.getSaleCode(),
              "Giao dịch ký gửi "
                  + sale.getSaleCode()
                  + " đã thanh toán "
                  + elapsedDays
                  + " ngày. Vui lòng mang mã nhận hàng đến Film Lab để nhận thiết bị.",
              null));
      return true;
    }

    return false;
  }
}
