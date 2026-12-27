package com.fa26se088.filmlink.repository.payment;

import com.fa26se088.filmlink.dto.payment.request.AdminPaymentFilter;
import com.fa26se088.filmlink.entity.payment.Payment;
import com.fa26se088.filmlink.entity.payment.enums.PaymentConfirmationStatus;
import com.fa26se088.filmlink.entity.payment.enums.PaymentDirection;
import com.fa26se088.filmlink.entity.payment.enums.PaymentMethod;
import com.fa26se088.filmlink.entity.payment.enums.PaymentPurpose;
import com.fa26se088.filmlink.entity.payment.enums.PaymentStatus;
import jakarta.persistence.LockModeType;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Repository cho {@link Payment}. */
@Repository
public interface PaymentRepository
    extends JpaRepository<Payment, Long>, JpaSpecificationExecutor<Payment> {

  Optional<Payment> findByTransactionCode(String transactionCode);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT p FROM Payment p WHERE p.id = :id")
  Optional<Payment> findByIdForUpdate(@Param("id") Long id);

  /**
   * BR-IPN: tìm giao dịch kèm khoá bi quan (PESSIMISTIC_WRITE) để xử lý IPN chính xác khi VNPay gọi
   * đồng thời nhiều lần.
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT p FROM Payment p WHERE p.transactionCode = :transactionCode")
  Optional<Payment> findByTransactionCodeForUpdate(@Param("transactionCode") String transactionCode);

  List<Payment> findByServiceOrderIdOrderByCreatedAtDesc(Long serviceOrderId);

  List<Payment> findByServiceOrderId(Long serviceOrderId);

  /** UC31: danh sách bản ghi thu tiền PAY_AT_LAB của đơn dịch vụ (mới nhất trước). */
  List<Payment> findByServiceOrderIdAndMethodAndPurposeOrderByCreatedAtDescIdDesc(
      Long serviceOrderId, PaymentMethod method, PaymentPurpose purpose);

  /** UC31 / BR-24 / UH-22: đơn PAY_AT_LAB đã có bản ghi thu tiền được Photographer xác nhận chưa. */
  boolean existsByServiceOrderIdAndMethodAndPurposeAndStatusAndConfirmationStatus(
      Long serviceOrderId,
      PaymentMethod method,
      PaymentPurpose purpose,
      PaymentStatus status,
      PaymentConfirmationStatus confirmationStatus);

  /** UC31: các bản ghi PAY_AT_LAB đang chờ Photographer xác nhận cho job nhắc nhở / cảnh báo. */
  @Query(
      """
      SELECT p.id FROM Payment p
      WHERE p.method = :method
        AND p.purpose = :purpose
        AND p.status = :status
        AND p.confirmationStatus = :confirmationStatus
      ORDER BY p.id ASC
      """)
  List<Long> findIdsByPayAtLabAwaitingConfirmation(
      @Param("method") PaymentMethod method,
      @Param("purpose") PaymentPurpose purpose,
      @Param("status") PaymentStatus status,
      @Param("confirmationStatus") PaymentConfirmationStatus confirmationStatus);

  List<Payment> findByConsignmentSaleId(Long consignmentSaleId);

  List<Payment> findByCommissionDebtIdOrderByCreatedAtDesc(Long commissionDebtId);

  List<Payment> findByCommissionDebtIdInAndStatus(
      Collection<Long> commissionDebtIds, PaymentStatus status);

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

  /** Danh sách ID các lượt thu tiền PENDING quá hạn link để job xử lý từng bản ghi trong REQUIRES_NEW. */
  @Query(
      """
      SELECT p.id FROM Payment p
      WHERE p.status = :status
        AND p.direction = :direction
        AND p.purpose IN :purposes
        AND p.paymentUrlExpiresAt < :now
      ORDER BY p.id
      """)
  List<Long> findStalePendingIds(
      @Param("status") PaymentStatus status,
      @Param("direction") PaymentDirection direction,
      @Param("purposes") Collection<PaymentPurpose> purposes,
      @Param("now") Instant now);

  /** Kiểm tra đã tồn tại giao dịch hoàn tiền theo giao dịch gốc và mục đích hay chưa (chống trùng IPN muộn). */
  boolean existsByRefundedPaymentIdAndPurpose(Long refundedPaymentId, PaymentPurpose purpose);

  List<Payment> findByCommissionDebtIdAndStatus(Long commissionDebtId, PaymentStatus status);

  /** UH-19: danh sách ID giao dịch VNPAY PENDING quá 15 phút và trong cửa sổ 24 giờ để đối soát QueryDR. */
  @Query(
      """
      SELECT p.id FROM Payment p
      WHERE p.method = :method
        AND p.status = :status
        AND p.direction = :direction
        AND p.createdAt <= :olderThan
        AND p.createdAt >= :notOlderThan
      ORDER BY p.id ASC
      """)
  List<Long> findIdsPendingForReconciliation(
      @Param("method") PaymentMethod method,
      @Param("status") PaymentStatus status,
      @Param("direction") PaymentDirection direction,
      @Param("olderThan") Instant olderThan,
      @Param("notOlderThan") Instant notOlderThan);

  boolean existsByTransactionCode(String transactionCode);

  static Specification<Payment> byFilter(AdminPaymentFilter filter) {
    return (root, query, cb) -> {
      if (filter == null) {
        return cb.conjunction();
      }
      List<Predicate> predicates = new ArrayList<>();
      if (filter.transactionCode() != null && !filter.transactionCode().isBlank()) {
        String pattern = "%" + filter.transactionCode().trim().toUpperCase(Locale.ROOT) + "%";
        predicates.add(cb.like(cb.upper(root.get("transactionCode")), pattern));
      }
      if (filter.serviceOrderId() != null) {
        predicates.add(cb.equal(root.get("serviceOrderId"), filter.serviceOrderId()));
      }
      if (filter.consignmentSaleId() != null) {
        predicates.add(cb.equal(root.get("consignmentSaleId"), filter.consignmentSaleId()));
      }
      if (filter.commissionDebtId() != null) {
        predicates.add(cb.equal(root.get("commissionDebtId"), filter.commissionDebtId()));
      }
      if (filter.counterpartyAccountId() != null) {
        predicates.add(cb.equal(root.get("counterpartyAccountId"), filter.counterpartyAccountId()));
      }
      if (filter.purpose() != null) {
        predicates.add(cb.equal(root.get("purpose"), filter.purpose()));
      }
      if (filter.direction() != null) {
        predicates.add(cb.equal(root.get("direction"), filter.direction()));
      }
      if (filter.method() != null) {
        predicates.add(cb.equal(root.get("method"), filter.method()));
      }
      if (filter.status() != null) {
        predicates.add(cb.equal(root.get("status"), filter.status()));
      }
      if (filter.from() != null) {
        predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), filter.from()));
      }
      if (filter.to() != null) {
        predicates.add(cb.lessThanOrEqualTo(root.get("createdAt"), filter.to()));
      }
      return cb.and(predicates.toArray(Predicate[]::new));
    };
  }
}
