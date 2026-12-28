package com.fa26se088.filmlink.repository.order;

import com.fa26se088.filmlink.entity.order.ServiceOrder;
import com.fa26se088.filmlink.entity.order.enums.FilmHandoverMethod;
import com.fa26se088.filmlink.entity.order.enums.PaymentMethod;
import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ServiceOrderRepository extends JpaRepository<ServiceOrder, Long> {

  /** NFR-REL-02: đơn đã tạo bằng cùng khoá idempotency ({@code uq_service_orders_idempotency}). */
  Optional<ServiceOrder> findByPhotographerAccountIdAndIdempotencyKey(
      Long photographerAccountId, UUID idempotencyKey);

  /** Mã đơn đã dùng chưa ({@code uq_service_orders_code}). */
  boolean existsByOrderCode(String orderCode);

  /** UC24: {@code SELECT ... FOR UPDATE} trên dòng đơn cho thao tác quản trị của Admin. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select o from ServiceOrder o where o.id = :id")
  Optional<ServiceOrder> findByIdForUpdate(@Param("id") Long id);

  /** UC22: đơn {@code id} chỉ khi thuộc lab {@code filmLabId}. */
  Optional<ServiceOrder> findByIdAndFilmLabId(Long id, Long filmLabId);

  /**
   * UC22: {@code SELECT ... FOR UPDATE} trên dòng đơn của lab. Tuần tự hoá các thao tác đổi trạng
   * thái của cùng một đơn (ví dụ hai request nhận đơn cùng lúc): request sau chờ khoá rồi đọc trạng
   * thái mới.
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select o from ServiceOrder o where o.id = :id and o.filmLabId = :filmLabId")
  Optional<ServiceOrder> findByIdAndFilmLabIdForUpdate(
      @Param("id") Long id, @Param("filmLabId") Long filmLabId);

  /** UC72: đơn {@code id} chỉ khi thuộc Photographer {@code photographerAccountId}. */
  Optional<ServiceOrder> findByIdAndPhotographerAccountId(Long id, Long photographerAccountId);

  /**
   * UC28: {@code SELECT ... FOR UPDATE} trên dòng đơn của Photographer. Tuần tự hoá xác nhận đã
   * nhận với các thao tác khác trên cùng đơn (ví dụ hai lần bấm xác nhận cùng lúc).
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query(
      "select o from ServiceOrder o where o.id = :id"
          + " and o.photographerAccountId = :photographerAccountId")
  Optional<ServiceOrder> findByIdAndPhotographerAccountIdForUpdate(
      @Param("id") Long id, @Param("photographerAccountId") Long photographerAccountId);

  /** UC25: đơn của Photographer, mọi trạng thái. */
  Page<ServiceOrder> findByPhotographerAccountId(Long photographerAccountId, Pageable pageable);

  /** UC25: đơn của Photographer theo một trạng thái. */
  Page<ServiceOrder> findByPhotographerAccountIdAndStatus(
      Long photographerAccountId, ServiceOrderStatus status, Pageable pageable);

  /** UC22: đơn của lab, mọi trạng thái. */
  Page<ServiceOrder> findByFilmLabId(Long filmLabId, Pageable pageable);

  /** UC22: đơn của lab theo một trạng thái. */
  Page<ServiceOrder> findByFilmLabIdAndStatus(
      Long filmLabId, ServiceOrderStatus status, Pageable pageable);

  // --- B1-17, BR-36: khoá / mở khoá tài khoản ---

  /** B1-17: id đơn của Photographer có trạng thái thuộc {@code statuses}, cũ nhất trước. */
  @Query(
      "select o.id from ServiceOrder o where o.photographerAccountId = :photographerAccountId"
          + " and o.status in :statuses order by o.id asc")
  List<Long> findIdsByPhotographerAccountIdAndStatusIn(
      @Param("photographerAccountId") Long photographerAccountId,
      @Param("statuses") Collection<ServiceOrderStatus> statuses);

  /** B1-17: id đơn của lab có trạng thái thuộc {@code statuses}, cũ nhất trước. */
  @Query(
      "select o.id from ServiceOrder o where o.filmLabId = :filmLabId"
          + " and o.status in :statuses order by o.id asc")
  List<Long> findIdsByFilmLabIdAndStatusIn(
      @Param("filmLabId") Long filmLabId,
      @Param("statuses") Collection<ServiceOrderStatus> statuses);

  // --- Job tự động (B1-16, B1-18, B1-19, UH-18): chỉ lấy id, cũ nhất trước, giới hạn lô ---

  /**
   * UH-18: id đơn {@code status} (AWAITING_PAYMENT) thanh toán {@code paymentMethod} (ONLINE) tạo
   * trước {@code createdBefore}. Dùng {@code ix_service_orders_status_created}.
   */
  @Query(
      "select o.id from ServiceOrder o where o.status = :status"
          + " and o.paymentMethod = :paymentMethod and o.createdAt < :createdBefore"
          + " order by o.createdAt asc, o.id asc")
  List<Long> findIdsByStatusAndPaymentMethodCreatedBefore(
      @Param("status") ServiceOrderStatus status,
      @Param("paymentMethod") PaymentMethod paymentMethod,
      @Param("createdBefore") Instant createdBefore,
      Pageable pageable);

  /**
   * BR-39: id đơn {@code status} (AWAITING_LAB_CONFIRMATION) có {@code lab_response_due_at} trước
   * {@code dueBefore}.
   */
  @Query(
      "select o.id from ServiceOrder o where o.status = :status"
          + " and o.labResponseDueAt < :dueBefore"
          + " order by o.labResponseDueAt asc, o.id asc")
  List<Long> findIdsByStatusAndLabResponseDueBefore(
      @Param("status") ServiceOrderStatus status,
      @Param("dueBefore") Instant dueBefore,
      Pageable pageable);

  /**
   * Khách không mang phim tới: id đơn {@code status} (AWAITING_FILM) giao phim bằng {@code
   * filmHandoverMethod} (SELF_DROP_OFF) mà lab nhận đơn trước {@code acceptedBefore}.
   */
  @Query(
      "select o.id from ServiceOrder o where o.status = :status"
          + " and o.filmHandoverMethod = :filmHandoverMethod and o.acceptedAt < :acceptedBefore"
          + " order by o.acceptedAt asc, o.id asc")
  List<Long> findIdsByStatusAndHandoverMethodAcceptedBefore(
      @Param("status") ServiceOrderStatus status,
      @Param("filmHandoverMethod") FilmHandoverMethod filmHandoverMethod,
      @Param("acceptedBefore") Instant acceptedBefore,
      Pageable pageable);

  /**
   * UC29: id đơn {@code status} (DELIVERED) thanh toán {@code paymentMethod} (ONLINE) mà lab trả
   * phim trước {@code deliveredBefore}.
   */
  @Query(
      "select o.id from ServiceOrder o where o.status = :status"
          + " and o.paymentMethod = :paymentMethod and o.deliveredAt < :deliveredBefore"
          + " order by o.deliveredAt asc, o.id asc")
  List<Long> findIdsByStatusAndPaymentMethodDeliveredBefore(
      @Param("status") ServiceOrderStatus status,
      @Param("paymentMethod") PaymentMethod paymentMethod,
      @Param("deliveredBefore") Instant deliveredBefore,
      Pageable pageable);

  /** UC29 / UH-22: đơn DELIVERED (ONLINE hoặc PAY_AT_LAB, bỏ COD) quá hạn tự đóng. */
  @Query(
      "select o.id from ServiceOrder o where o.status = :status"
          + " and o.paymentMethod in :paymentMethods and o.deliveredAt < :deliveredBefore"
          + " order by o.deliveredAt asc, o.id asc")
  List<Long> findIdsByStatusAndPaymentMethodsDeliveredBefore(
      @Param("status") ServiceOrderStatus status,
      @Param("paymentMethods") Collection<PaymentMethod> paymentMethods,
      @Param("deliveredBefore") Instant deliveredBefore,
      Pageable pageable);
}
