package com.fa26se088.filmlink.repository.payment;

import com.fa26se088.filmlink.entity.payment.Payment;
import com.fa26se088.filmlink.entity.payment.enums.PaymentPurpose;
import com.fa26se088.filmlink.entity.payment.enums.PaymentStatus;
import com.fa26se088.filmlink.entity.payment.enums.PaymentDirection;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Repository cho {@link Payment}.
 */
@Repository
public interface PaymentRepository extends JpaRepository<Payment, Long> {

  Optional<Payment> findByTransactionCode(String transactionCode);

  /**
   * BR-IPN: tìm giao dịch kèm khoá bi quan (PESSIMISTIC_WRITE) để xử lý IPN chính xác khi
   * VNPay gọi đồng thời nhiều lần.
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT p FROM Payment p WHERE p.transactionCode = :transactionCode")
  Optional<Payment> findByTransactionCodeForUpdate(@Param("transactionCode") String transactionCode);

  List<Payment> findByServiceOrderIdOrderByCreatedAtDesc(Long serviceOrderId);

  List<Payment> findByServiceOrderId(Long serviceOrderId);

  List<Payment> findByConsignmentSaleId(Long consignmentSaleId);

  /** Giao dịch PENDING còn hạn cùng đơn, mục đích và số tiền — để trả lại link cũ (UC30). */
  @Query(
      """
      SELECT p FROM Payment p
      WHERE p.serviceOrderId = :serviceOrderId
        AND p.purpose = :purpose
        AND p.status = :status
        AND p.amountVnd = :amountVnd
        AND p.paymentUrlExpiresAt > :now
      ORDER BY p.createdAt DESC
      LIMIT 1
      """)
  Optional<Payment> findReusablePending(
      @Param("serviceOrderId") Long serviceOrderId,
      @Param("purpose") PaymentPurpose purpose,
      @Param("status") PaymentStatus status,
      @Param("amountVnd") Long amountVnd,
      @Param("now") Instant now);

  /** Giao dịch SALE_PAYMENT PENDING còn hạn của cùng giao dịch ký gửi — để trả lại link cũ (UC62). */
  @Query(
      """
      SELECT p FROM Payment p
      WHERE p.consignmentSaleId = :consignmentSaleId
        AND p.purpose = :purpose
        AND p.status = :status
        AND p.amountVnd = :amountVnd
        AND p.paymentUrlExpiresAt > :now
      ORDER BY p.createdAt DESC
      LIMIT 1
      """)
  Optional<Payment> findReusableSalePending(
      @Param("consignmentSaleId") Long consignmentSaleId,
      @Param("purpose") PaymentPurpose purpose,
      @Param("status") PaymentStatus status,
      @Param("amountVnd") Long amountVnd,
      @Param("now") Instant now);

  Page<Payment> findByCounterpartyAccountId(Long accountId, Pageable pageable);

  List<Payment> findByStatusAndPaymentUrlExpiresAtBefore(PaymentStatus status, Instant threshold);

  /** Lượt thu tiền PENDING của đơn dịch vụ đã quá hạn link, khoá để job chuyển EXPIRED. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query(
      """
      SELECT p FROM Payment p
      WHERE p.status = :status
        AND p.direction = :direction
        AND p.purpose IN :purposes
        AND p.paymentUrlExpiresAt < :now
      ORDER BY p.id
      """)
  List<Payment> findStalePendingForUpdate(
      @Param("status") PaymentStatus status,
      @Param("direction") PaymentDirection direction,
      @Param("purposes") Collection<PaymentPurpose> purposes,
      @Param("now") Instant now);

  List<Payment> findByCommissionDebtIdAndStatus(Long commissionDebtId, PaymentStatus status);

  boolean existsByTransactionCode(String transactionCode);
}

