package com.fa26se088.filmlink.service.order.impl;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.delivery.response.ShipmentResponse;
import com.fa26se088.filmlink.dto.common.profile.ProfileSource;
import com.fa26se088.filmlink.dto.common.profile.ProfileValidator;
import com.fa26se088.filmlink.dto.common.profile.ScanPrintProfile;
import com.fa26se088.filmlink.dto.delivery.response.FilmHandoverResponse;
import com.fa26se088.filmlink.dto.lab.response.FilmLabBriefResponse;
import com.fa26se088.filmlink.dto.lab.response.OrderingFilmLabResponse;
import com.fa26se088.filmlink.dto.lab.response.PrintPriceTierResponse;
import com.fa26se088.filmlink.dto.lab.response.ServicePackageResponse;
import com.fa26se088.filmlink.dto.lab.response.ServicePackageScanOptionResponse;
import com.fa26se088.filmlink.dto.machine.ExpressAvailability;
import com.fa26se088.filmlink.dto.machine.RollGroup;
import com.fa26se088.filmlink.dto.machine.response.OrderScheduleChangeResponse;
import com.fa26se088.filmlink.dto.masterdata.response.FilmFormatResponse;
import com.fa26se088.filmlink.dto.masterdata.response.FilmProcessResponse;
import com.fa26se088.filmlink.dto.masterdata.response.FilmStockResponse;
import com.fa26se088.filmlink.dto.masterdata.response.PrintSizeResponse;
import com.fa26se088.filmlink.dto.masterdata.response.ServiceTypeResponse;
import com.fa26se088.filmlink.dto.order.request.AnswerScheduleChangeRequest;
import com.fa26se088.filmlink.dto.order.request.CancelServiceOrderRequest;
import com.fa26se088.filmlink.dto.order.request.ConfirmedProfileRequest;
import com.fa26se088.filmlink.dto.order.request.CreateServiceOrderRequest;
import com.fa26se088.filmlink.dto.order.request.FilmRollRequest;
import com.fa26se088.filmlink.dto.order.request.PrintLineRequest;
import com.fa26se088.filmlink.dto.order.request.SearchServiceOrderRequest;
import com.fa26se088.filmlink.dto.order.response.CancellationQuoteResponse;
import com.fa26se088.filmlink.dto.order.response.FilmRollContextResponse;
import com.fa26se088.filmlink.dto.order.response.FilmRollDamagePhotoResponse;
import com.fa26se088.filmlink.dto.order.response.FilmRollQuoteResponse;
import com.fa26se088.filmlink.dto.order.response.FilmRollWarningCode;
import com.fa26se088.filmlink.dto.order.response.OrderPrintLineResponse;
import com.fa26se088.filmlink.dto.order.response.PrintLineQuoteResponse;
import com.fa26se088.filmlink.dto.order.response.ServiceOrderCreationResult;
import com.fa26se088.filmlink.dto.order.response.ServiceOrderDetailResponse;
import com.fa26se088.filmlink.dto.order.response.ServiceOrderQuoteResponse;
import com.fa26se088.filmlink.dto.order.response.ServiceOrderResponse;
import com.fa26se088.filmlink.dto.order.response.ServiceOrderSummaryResponse;
import com.fa26se088.filmlink.dto.payment.ClosedOrderCommission;
import com.fa26se088.filmlink.dto.payment.response.OrderPaymentSummaryResponse;
import com.fa26se088.filmlink.dto.payment.response.PayAtLabCollectionResponse;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.lab.enums.ServicePackageStatus;
import com.fa26se088.filmlink.entity.machine.enums.ServiceTier;
import com.fa26se088.filmlink.entity.masterdata.enums.CatalogStatus;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.entity.order.FilmRoll;
import com.fa26se088.filmlink.entity.order.FilmRollDamagePhoto;
import com.fa26se088.filmlink.entity.order.OrderPrintLine;
import com.fa26se088.filmlink.entity.order.ServiceOrder;
import com.fa26se088.filmlink.entity.order.enums.FilmHandoverMethod;
import com.fa26se088.filmlink.entity.order.enums.FilmRollStatus;
import com.fa26se088.filmlink.entity.order.enums.PaymentMethod;
import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
import com.fa26se088.filmlink.entity.order.enums.SystemCancellationReason;
import com.fa26se088.filmlink.entity.payment.enums.PaymentPurpose;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.exception.GlobalExceptionHandler.FieldViolation;
import com.fa26se088.filmlink.mapper.order.ServiceOrderMapper;
import com.fa26se088.filmlink.repository.order.FilmRollDamagePhotoRepository;
import com.fa26se088.filmlink.repository.order.FilmRollRepository;
import com.fa26se088.filmlink.repository.order.FilmRollRepository.RollCountRow;
import com.fa26se088.filmlink.repository.order.OrderPrintLineRepository;
import com.fa26se088.filmlink.repository.order.ProcessingStageRecordRepository;
import com.fa26se088.filmlink.repository.order.ServiceOrderRepository;
import com.fa26se088.filmlink.service.archive.ArchiveService;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.delivery.ShipmentService;
import com.fa26se088.filmlink.service.delivery.FilmHandoverService;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.machine.CapacitySchedulingService;
import com.fa26se088.filmlink.service.machine.ScheduleChangeService;
import com.fa26se088.filmlink.service.machine.event.PromisedDateChangedEvent;
import com.fa26se088.filmlink.service.machine.event.ScheduleChangeCancelledEvent;
import com.fa26se088.filmlink.service.masterdata.MasterdataService;
import com.fa26se088.filmlink.service.masterdata.PrintSizeService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import com.fa26se088.filmlink.service.order.DigitalFilmArchiveService;
import com.fa26se088.filmlink.service.order.ServiceOrderService;
import com.fa26se088.filmlink.service.payment.CommissionService;
import com.fa26se088.filmlink.service.payment.OrderPayAtLabPaymentService;
import com.fa26se088.filmlink.service.payment.PaymentService;
import com.fa26se088.filmlink.service.payment.event.PaymentSucceededEvent;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service
@RequiredArgsConstructor
public class ServiceOrderServiceImpl implements ServiceOrderService {

  /** {@code order_code}: {@code SO} + {@code yyMMdd} (giờ Việt Nam) + 6 ký tự base-32 = 14 ký tự. */
  static final String ORDER_CODE_PREFIX = "SO";

  static final int ORDER_CODE_RANDOM_LENGTH = 6;

  /** Base-32 Crockford: bỏ I, L, O, U để mã đọc qua điện thoại không nhầm. */
  private static final char[] BASE32 = "0123456789ABCDEFGHJKMNPQRSTVWXYZ".toCharArray();

  private static final int ORDER_CODE_ATTEMPTS = 5;
  /** Giờ Việt Nam (GMT+7, CR-04): ngày trong mã đơn và thời điểm hiển thị trong thông báo. */
  static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
  private static final DateTimeFormatter ORDER_CODE_DATE = DateTimeFormatter.ofPattern("yyMMdd");
  static final DateTimeFormatter NOTIFICATION_TIME =
      DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy");
  private static final String ERRORS = "errors";
  private static final String ROLLS = "rolls";
  private static final String PRINT_LINES = "printLines";

  /** UC72: lựa chọn Chuyển lab; giá trị của {@code schedule_changes.customer_choice}. */
  static final String SCHEDULE_CHANGE_TRANSFER = "TRANSFER";

  /** {@code service_orders.cancellation_reason} là {@code varchar(500)}. */
  private static final int CANCELLATION_REASON_MAX_LENGTH = 500;

  /** UC71: đơn ở các trạng thái này không còn đổi ngày hẹn trả. */
  private static final Set<ServiceOrderStatus> PROMISED_DATE_FINAL_STATUSES =
      Set.of(ServiceOrderStatus.DELIVERED, ServiceOrderStatus.CLOSED, ServiceOrderStatus.CANCELLED);

  /** UC60, BR-38: các trạng thái trước khi lab nhận phim, Photographer huỷ không mất phí. */
  static final Set<ServiceOrderStatus> CANCELLABLE_BEFORE_RECEIPT =
      Set.of(
          ServiceOrderStatus.AWAITING_PAYMENT,
          ServiceOrderStatus.AWAITING_LAB_CONFIRMATION,
          ServiceOrderStatus.AWAITING_FILM);

  /**
   * UC60, BR-38: phim đã ở lab (lab đã xác nhận nhận phim) nhưng chưa có kết quả; Photographer huỷ
   * mất phí {@code ORDER_CANCELLATION_FEE_RATE}% số đã trả và lab phải trả phim cho khách (BR-25).
   */
  static final Set<ServiceOrderStatus> CANCELLABLE_AFTER_RECEIPT =
      Set.of(
          ServiceOrderStatus.AWAITING_MACHINE_ASSIGNMENT,
          ServiceOrderStatus.IN_PROCESSING,
          ServiceOrderStatus.AWAITING_TOP_UP);

  /**
   * BR-18: trạng thái nhận khoản {@code ORDER_TOP_UP}: sau khi chốt giá và trước khi bàn giao (trả
   * sớm khi đang chờ xếp máy / đang xử lý, hoặc trả khi đơn chờ thanh toán thêm).
   */
  private static final Set<ServiceOrderStatus> TOP_UP_PAYABLE_STATUSES =
      Set.of(
          ServiceOrderStatus.AWAITING_MACHINE_ASSIGNMENT,
          ServiceOrderStatus.IN_PROCESSING,
          ServiceOrderStatus.AWAITING_TOP_UP);

  /** BR-38: kết quả đã sẵn sàng bàn giao hoặc đã bàn giao; không huỷ được, chỉ gửi khiếu nại. */
  private static final Set<ServiceOrderStatus> RESULT_READY_STATUSES =
      Set.of(
          ServiceOrderStatus.READY_FOR_HANDOVER,
          ServiceOrderStatus.DELIVERED,
          ServiceOrderStatus.CLOSED);

  /**
   * BR-38, BR-36: hệ thống không huỷ đơn đã có kết quả ({@link #RESULT_READY_STATUSES}) hoặc đang
   * tạm ngưng ({@code SUSPENDED}, chờ Admin xử lý).
   */
  private static final Set<ServiceOrderStatus> SYSTEM_NOT_CANCELLABLE_STATUSES =
      Set.of(
          ServiceOrderStatus.READY_FOR_HANDOVER,
          ServiceOrderStatus.DELIVERED,
          ServiceOrderStatus.CLOSED,
          ServiceOrderStatus.SUSPENDED);

  private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

  /** Job tự động: số đơn tối đa mỗi lần chạy (lần chạy sau lấy tiếp, cũ nhất trước). */
  static final int JOB_BATCH_SIZE = 200;

  private static final Pageable JOB_BATCH = PageRequest.of(0, JOB_BATCH_SIZE);

  /** CR-01: danh sách đơn của Photographer, 20 dòng mặc định, tối đa 100. */
  private static final int DEFAULT_PAGE_SIZE = 20;

  private static final int MAX_PAGE_SIZE = 100;

  /** CR-02: mới nhất trước; {@code id} để thứ tự ổn định khi trùng {@code created_at}. */
  private static final Sort NEWEST_FIRST =
      Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

  private final SecureRandom random = new SecureRandom();

  private final ServiceOrderRepository serviceOrderRepository;
  private final FilmRollRepository filmRollRepository;
  private final FilmRollDamagePhotoRepository filmRollDamagePhotoRepository;
  private final FilmLabService filmLabService;
  private final MasterdataService masterdataService;
  private final SystemParameterService systemParameterService;
  private final AuditLogService auditLogService;
  private final ApplicationEventPublisher eventPublisher;
  private final ServiceOrderMapper serviceOrderMapper;
  private final FilmRollContextLoader filmRollContextLoader;
  private final ScheduleChangeService scheduleChangeService;
  private final ProcessingStageRecordRepository processingStageRecordRepository;
  private final FilmHandoverService filmHandoverService;
  private final ArchiveService archiveService;
  private final StorageClient storageClient;
  private final CommissionService commissionService;
  private final PaymentService paymentService;
  private final OrderPayAtLabPaymentService orderPayAtLabPaymentService;
  private final OrderComplaintStatusReader orderComplaintStatusReader;
  private final ShipmentService shipmentService;
  private final CapacitySchedulingService capacitySchedulingService;
  private final OrderPrintLineRepository orderPrintLineRepository;
  private final PrintSizeService printSizeService;
  private final PlatformTransactionManager transactionManager;
  private final Clock clock;

  /**
   * UC20: cùng các rule như khi tạo đơn (xem {@link #create}), không ghi DB. Giá theo Report 4
   * §3.5; {@code expectedReturnAt} tính từ thời điểm báo giá. BR-63: kèm các dòng in và {@code
   * printSubtotalVnd}; {@code subtotalVnd} vẫn chỉ là tiền cuộn. N-05: mỗi cuộn kèm {@code film};
   * cross-process chỉ cảnh báo, không chặn. BR-61, UH-54: hạng EXPRESS bị chặn như khi tạo đơn (lab
   * không nhận Express, hết suất); chỉ kiểm, không giữ suất.
   */
  @Override
  @Transactional(readOnly = true)
  public ServiceOrderQuoteResponse quote(
      Long photographerAccountId, CreateServiceOrderRequest request) {
    Pricing pricing = price(request, clock.instant());
    List<FilmRollContextResponse> films = loadFilms(pricing.rolls());
    List<FilmRollQuoteResponse> rolls =
        pricing.rolls().stream()
            .map(
                roll ->
                    new FilmRollQuoteResponse(
                        roll.sequence(),
                        roll.servicePackage().id(),
                        roll.servicePackage().packageName(),
                        roll.scanOption() == null ? null : roll.scanOption().id(),
                        roll.scanOption() == null ? null : roll.scanOption().resolutionLabel(),
                        roll.pushPullStops(),
                        roll.unitPriceVnd(),
                        roll.scanOptionPriceVnd(),
                        roll.pushPullSurchargeVnd(),
                        roll.rollPriceVnd(),
                        roll.expressSurchargeVnd(),
                        films.get(roll.sequence() - 1)))
            .toList();
    return new ServiceOrderQuoteResponse(
        request.serviceTier(),
        rolls,
        pricing.subtotalVnd(),
        pricing.expressSurchargeVnd(),
        pricing.deliveryFeeVnd(),
        pricing.estimatedTotalVnd(),
        pricing.expectedReturnAt(),
        pricing.printLines().stream()
            .map(
                line ->
                    new PrintLineQuoteResponse(
                        line.size().id(),
                        line.size().code(),
                        line.size().displayName(),
                        line.quantity(),
                        line.rollSequence(),
                        line.unitPriceVnd(),
                        line.amountVnd()))
            .toList(),
        pricing.printSubtotalVnd());
  }

  /**
   * UC20: tạo Service Order.
   *
   * <ul>
   *   <li>NFR-REL-02: {@code idempotencyKey} bắt buộc; đã có đơn cùng {@code (photographer,
   *       idempotencyKey)} thì trả đơn đó, không kiểm lại rule, không tạo thêm.
   *   <li>UC20: 1–20 cuộn (Bean Validation); mỗi cuộn đúng một trong {@code filmStockId} / {@code
   *       filmStockNameText}.
   *   <li>BR-34, BR-57: lab đang bật nhận đơn và đủ điều kiện nhận đơn ({@link
   *       FilmLabService#isReadyToAcceptOrders}), nếu không 422.
   *   <li>BR-16: gói của cuộn thuộc lab, {@code ON_SALE}, master data còn ACTIVE, cùng khổ phim với
   *       cuộn; mức scan thuộc gói; push/pull chỉ khi gói cho phép.
   *   <li>N-05: tổ hợp phim và quy trình làm hỏng phim hoặc hoá chất → 422 {@code
   *       ORDER_FILM_PROCESS_INCOMPATIBLE}. Cuộn cross-process khác phải có {@code
   *       crossProcessConfirmed = true}, nếu không 422 {@code ORDER_CROSS_PROCESS_UNCONFIRMED}; các
   *       cuộn đã xác nhận được ghi vào audit ({@code crossProcessConfirmedRolls}) làm bằng chứng.
   *   <li>BR-09: COD không đi với SELF_DROP_OFF; giai đoạn này COD, PARCEL_SHIPPING đều bị
   *       từ chối 422 "chưa hỗ trợ". PICKUP bắt buộc địa chỉ, quận, tỉnh, số điện thoại và khung giờ
   *       lấy {@code start < end} (400); phí giao phim = 0.
   *   <li>BR-61, BR-63, UH-54: EXPRESS ở lab có phụ phí 0% → 422 {@code
   *       ORDER_EXPRESS_NOT_OFFERED}; hết suất Express trong khoảng ngày cam kết → 409 {@code
   *       ORDER_EXPRESS_FULL}. Phụ phí từng cuộn chụp vào {@code film_rolls.express_surcharge_vnd};
   *       dòng in không chịu phụ phí. {@code expected_return_at} = now + số ngày làm việc cam kết.
   *   <li>Report 4 §3.5: giá cuộn chụp vào {@code film_rolls}; BR-63: giá in chụp vào {@code
   *       order_print_lines} ({@code film_roll_id} = cuộn theo {@code rollSequence}, hoặc {@code
   *       null} khi in cả đơn); {@code estimated_total_vnd} = Σ giá cuộn + Σ phụ phí
   *       Express + Σ tiền in. BR-60 (STANDARD): {@code expected_return_at} = now + số ngày trả lớn nhất trong các gói.
   *   <li>BR-17: ONLINE → {@code AWAITING_PAYMENT}; PAY_AT_LAB → {@code AWAITING_LAB_CONFIRMATION},
   *       {@code lab_response_due_at = now + LAB_RESPONSE_LIMIT_HOURS}, báo chủ lab.
   *   <li>BR-32: ghi audit log.
   *   <li>UC77, BR-71: có {@code profile} thì kẹp lại phía server ({@link ProfileValidator#clamp},
   *       không tin client), chép {@code scan} vào <b>mọi</b> cuộn và {@code print} vào <b>mọi</b>
   *       dòng in, cùng nguồn client gửi ({@code AI} giữ {@code AI} kể cả khi đã chỉnh slider).
   *       Đơn không có dòng in thì phần {@code print} không được lưu ở đâu. Profile là bản chép:
   *       lab đổi profile mặc định sau đó không đổi đơn. BR-63: profile không đổi giá. Audit {@code
   *       ORDER_CREATED} có {@code profileSource} ({@code null} khi không dùng).
   * </ul>
   */
  @Override
  @Transactional
  public ServiceOrderCreationResult create(
      Long photographerAccountId, CreateServiceOrderRequest request) {
    return create(photographerAccountId, request, "127.0.0.1");
  }

  @Override
  @Transactional
  public ServiceOrderCreationResult create(
      Long photographerAccountId, CreateServiceOrderRequest request, String clientIp) {
    if (request.idempotencyKey() == null) {
      throw fieldError("idempotencyKey", "Thiếu khoá idempotency (UUID) khi tạo đơn.");
    }
    String safeClientIp = clientIp == null || clientIp.isBlank() ? "127.0.0.1" : clientIp;
    Optional<ServiceOrder> existing =
        serviceOrderRepository.findByPhotographerAccountIdAndIdempotencyKey(
            photographerAccountId, request.idempotencyKey());
    if (existing.isPresent()) {
      return new ServiceOrderCreationResult(toResponse(existing.get(), safeClientIp), false);
    }

    Instant now = clock.instant();
    Pricing pricing = price(request, now);
    List<FilmRollContextResponse> films = loadFilms(pricing.rolls());
    requireCompatibleFilmProcess(films);
    requireCrossProcessConfirmed(request.rolls(), films);

    ServiceOrder order = new ServiceOrder();
    order.setOrderCode(generateOrderCode(now));
    order.setIdempotencyKey(request.idempotencyKey());
    order.setPhotographerAccountId(photographerAccountId);
    order.setFilmLabId(pricing.lab().id());
    order.setServiceTier(request.serviceTier());
    order.setFilmHandoverMethod(request.filmHandoverMethod());
    order.setPaymentMethod(request.paymentMethod());
    order.setSpecialRequest(blankToNull(request.specialRequest()));
    order.setCustomerAddressLine(blankToNull(request.customerAddressLine()));
    order.setCustomerDistrict(blankToNull(request.customerDistrict()));
    order.setCustomerProvince(blankToNull(request.customerProvince()));
    order.setCustomerPhone(blankToNull(request.customerPhone()));
    if (request.filmHandoverMethod() == FilmHandoverMethod.PICKUP) {
      order.setPickupWindowStartAt(request.pickupWindowStartAt());
      order.setPickupWindowEndAt(request.pickupWindowEndAt());
    }
    order.setEstimatedTotalVnd(pricing.estimatedTotalVnd());
    order.setExpectedReturnAt(pricing.expectedReturnAt());
    if (request.paymentMethod() == PaymentMethod.PAY_AT_LAB) {
      order.setStatus(ServiceOrderStatus.AWAITING_LAB_CONFIRMATION);
      order.setLabResponseDueAt(now.plus(labResponseLimit()));
    } else {
      order.setStatus(ServiceOrderStatus.AWAITING_PAYMENT);
    }
    serviceOrderRepository.saveAndFlush(order);

    ConfirmedProfileRequest confirmedProfile = request.profile();
    ScanPrintProfile profile =
        confirmedProfile == null ? null : ProfileValidator.clamp(confirmedProfile.profile());
    ProfileSource profileSource = confirmedProfile == null ? null : confirmedProfile.source();

    List<FilmRoll> rolls = new ArrayList<>(pricing.rolls().size());
    for (PricedRoll priced : pricing.rolls()) {
      FilmRoll roll = toFilmRoll(order.getId(), priced);
      if (profile != null) {
        roll.setScanProfile(profile.scan());
        roll.setScanProfileSource(profileSource);
      }
      rolls.add(roll);
    }
    filmRollRepository.saveAllAndFlush(rolls);

    List<OrderPrintLine> printLines = new ArrayList<>(pricing.printLines().size());
    for (PricedPrintLine priced : pricing.printLines()) {
      OrderPrintLine line = toOrderPrintLine(order.getId(), priced, rolls);
      if (profile != null) {
        line.setPrintProfile(profile.print());
        line.setPrintProfileSource(profileSource);
      }
      printLines.add(line);
    }
    if (!printLines.isEmpty()) {
      orderPrintLineRepository.saveAllAndFlush(printLines);
    }

    Map<String, Object> after = new LinkedHashMap<>();
    after.put("orderCode", order.getOrderCode());
    after.put("filmLabId", order.getFilmLabId());
    after.put("status", order.getStatus().name());
    after.put("paymentMethod", order.getPaymentMethod().name());
    after.put("estimatedTotalVnd", order.getEstimatedTotalVnd());
    after.put("rollCount", rolls.size());
    after.put("printLineCount", printLines.size());
    after.put("printSubtotalVnd", pricing.printSubtotalVnd());
    after.put("profileSource", profileSource == null ? null : profileSource.name());
    List<Integer> crossProcessConfirmedRolls =
        pricing.rolls().stream()
            .map(PricedRoll::sequence)
            .filter(sequence -> films.get(sequence - 1).crossProcess())
            .toList();
    if (!crossProcessConfirmedRolls.isEmpty()) {
      after.put("crossProcessConfirmedRolls", crossProcessConfirmedRolls);
    }
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.ORDER_CREATED,
            AuditTargetType.SERVICE_ORDER,
            order.getId(),
            null,
            null,
            after));

    if (order.getStatus() == ServiceOrderStatus.AWAITING_LAB_CONFIRMATION) {
      notifyLabOwner(pricing.lab(), order);
    }

    Object payment =
        order.getPaymentMethod() == PaymentMethod.ONLINE
            ? paymentService.createOrderPayment(
                order.getId(),
                photographerAccountId,
                order.getEstimatedTotalVnd(),
                safeClientIp)
            : null;
    return new ServiceOrderCreationResult(
        serviceOrderMapper.toResponse(
            order, rolls, FilmRollContextLoader.byRollId(rolls, films), payment),
        true);
  }

  /** Kiểm toàn bộ rule của UC20 và tính giá; không ghi DB. Dùng chung cho báo giá và tạo đơn. */
  private Pricing price(CreateServiceOrderRequest request, Instant now) {
    validateUnsupportedOptions(request);
    validateHandoverDetails(request, now);
    validateFilmStockChoice(request.rolls());

    OrderingFilmLabResponse lab = filmLabService.getLabForOrdering(request.filmLabId());
    if (!lab.acceptingOrders() || !filmLabService.isReadyToAcceptOrders(lab.id())) {
      throw new BusinessException(
          ErrorCode.ORDER_LAB_NOT_ACCEPTING, "Film Lab hiện không nhận đơn mới.");
    }

    boolean express = request.serviceTier() == ServiceTier.EXPRESS;
    if (express && lab.expressSurchargePercent() <= 0) {
      throw rollError(
          ErrorCode.ORDER_EXPRESS_NOT_OFFERED,
          "serviceTier",
          "Film Lab này không nhận hạng Express.");
    }
    int expressPercent = express ? lab.expressSurchargePercent() : 0;

    Set<Long> packageIds = new LinkedHashSet<>();
    request.rolls().forEach(roll -> packageIds.add(roll.servicePackageId()));
    Map<Long, ServicePackageResponse> packages =
        filmLabService.getPackagesForOrdering(lab.id(), packageIds).stream()
            .collect(Collectors.toMap(ServicePackageResponse::id, Function.identity()));
    ActiveMasterdata active = loadActiveMasterdata(request.rolls());

    List<PricedRoll> priced = new ArrayList<>(request.rolls().size());
    long subtotal = 0;
    int maxTurnaroundDays = 0;
    for (int i = 0; i < request.rolls().size(); i++) {
      FilmRollRequest roll = request.rolls().get(i);
      String prefix = ROLLS + "[" + i + "].";
      ServicePackageResponse servicePackage = packages.get(roll.servicePackageId());
      requireOrderablePackage(servicePackage, active, prefix);
      if (!servicePackage.filmFormatId().equals(roll.filmFormatId())) {
        throw rollError(
            ErrorCode.ORDER_FILM_FORMAT_MISMATCH,
            prefix + "filmFormatId",
            "Khổ phim của cuộn " + (i + 1) + " khác khổ phim của gói đã chọn.");
      }
      if (roll.filmStockId() != null && !active.filmStockIds().contains(roll.filmStockId())) {
        throw rollError(
            ErrorCode.ORDER_FILM_STOCK_INVALID,
            prefix + "filmStockId",
            "Dòng phim không tồn tại hoặc đã ngừng sử dụng.");
      }
      ServicePackageScanOptionResponse scanOption =
          findScanOption(servicePackage, roll.servicePackageScanOptionId(), prefix);
      short stops = roll.pushPullStops() == null ? 0 : roll.pushPullStops();
      if (stops != 0 && !servicePackage.pushPullAvailable()) {
        throw rollError(
            ErrorCode.ORDER_PUSH_PULL_NOT_AVAILABLE,
            prefix + "pushPullStops",
            "Gói đã chọn không nhận push/pull.");
      }

      long unitPrice = servicePackage.priceVnd();
      long scanPrice = scanOption == null ? 0 : scanOption.priceVnd();
      // Push (+) và pull (-) đều tính phụ phí theo số stop; cột phụ phí phải >= 0.
      long pushPullSurcharge =
          stops == 0 ? 0 : Math.abs(stops) * servicePackage.pushPullSurchargePerStopVnd();
      PricedRoll pricedRoll =
          new PricedRoll(
              i + 1, roll, servicePackage, scanOption, stops, unitPrice, scanPrice,
              pushPullSurcharge,
              expressSurcharge(expressPercent, unitPrice + scanPrice + pushPullSurcharge));
      priced.add(pricedRoll);
      subtotal += pricedRoll.rollPriceVnd();
      maxTurnaroundDays = Math.max(maxTurnaroundDays, servicePackage.turnaroundDays());
    }
    requireLabSupportsOrderMachines(lab.id(), priced);
    Instant expectedReturnAt =
        express
            ? requireExpressSlot(lab.id(), priced, now)
            : now.plus(Duration.ofDays(maxTurnaroundDays));
    List<PricedPrintLine> printLines =
        pricePrintLines(lab.id(), request.printLines(), request.rolls().size());
    long printSubtotal = printLines.stream().mapToLong(PricedPrintLine::amountVnd).sum();
    return new Pricing(lab, priced, subtotal, expectedReturnAt, printLines, printSubtotal);
  }

  /**
   * UC20, BR-63: kiểm và tính giá các dòng in; không ghi DB.
   *
   * <ul>
   *   <li>{@code rollSequence} lớn hơn số cuộn → 400, field {@code printLines[i].rollSequence}.
   *   <li>BR-16: khổ in không còn ACTIVE, hoặc lab không có giá cho khổ đó → 422 {@code
   *       ORDER_PRINT_SIZE_NOT_OFFERED}, field {@code printLines[i].printSizeId}.
   *   <li>BR-63: đơn giá = bậc có {@code minQuantity} lớn nhất ≤ {@code quantity}; {@code amount =
   *       quantity × unitPrice}.
   * </ul>
   *
   * <p>Khổ in và bảng giá in mỗi thứ đọc một lần (qua masterdata và lab, R4), chỉ khi có dòng in.
   */
  private List<PricedPrintLine> pricePrintLines(
      Long filmLabId, List<PrintLineRequest> requests, int rollCount) {
    if (requests == null || requests.isEmpty()) {
      return List.of();
    }
    for (int i = 0; i < requests.size(); i++) {
      Short rollSequence = requests.get(i).rollSequence();
      if (rollSequence != null && rollSequence > rollCount) {
        throw fieldError(
            PRINT_LINES + "[" + i + "].rollSequence",
            "Cuộn thứ " + rollSequence + " không có trong đơn (đơn có " + rollCount + " cuộn).");
      }
    }
    Map<Long, PrintSizeResponse> sizes =
        printSizeService
            .getPrintSizes(requests.stream().map(PrintLineRequest::printSizeId).distinct().toList())
            .stream()
            .collect(Collectors.toMap(PrintSizeResponse::id, Function.identity()));
    Map<Long, List<PrintPriceTierResponse>> prices =
        filmLabService.getPrintPricesForOrdering(filmLabId);

    List<PricedPrintLine> priced = new ArrayList<>(requests.size());
    for (int i = 0; i < requests.size(); i++) {
      PrintLineRequest line = requests.get(i);
      PrintSizeResponse size = sizes.get(line.printSizeId());
      PrintPriceTierResponse tier =
          size == null || size.status() != CatalogStatus.ACTIVE
              ? null
              : applicableTier(prices.get(line.printSizeId()), line.quantity());
      if (tier == null) {
        throw rollError(
            ErrorCode.ORDER_PRINT_SIZE_NOT_OFFERED,
            PRINT_LINES + "[" + i + "].printSizeId",
            "Film Lab không nhận in khổ "
                + (size == null ? "đã chọn" : size.displayName())
                + ".");
      }
      priced.add(
          new PricedPrintLine(size, line.quantity(), line.rollSequence(), tier.unitPriceVnd()));
    }
    return priced;
  }

  /** BR-63: bậc có {@code minQuantity} lớn nhất ≤ {@code quantity}; không có thì {@code null}. */
  private static PrintPriceTierResponse applicableTier(
      List<PrintPriceTierResponse> tiers, short quantity) {
    if (tiers == null) {
      return null;
    }
    PrintPriceTierResponse applicable = null;
    for (PrintPriceTierResponse tier : tiers) {
      if (tier.minQuantity() <= quantity
          && (applicable == null || tier.minQuantity() > applicable.minQuantity())) {
        applicable = tier;
      }
    }
    return applicable;
  }

  /** BR-63: bản chụp giá in; {@code rolls} đã lưu, theo thứ tự {@code rollSequence}. */
  private static OrderPrintLine toOrderPrintLine(
      Long serviceOrderId, PricedPrintLine priced, List<FilmRoll> rolls) {
    OrderPrintLine line = new OrderPrintLine();
    line.setServiceOrderId(serviceOrderId);
    line.setFilmRollId(
        priced.rollSequence() == null ? null : rolls.get(priced.rollSequence() - 1).getId());
    line.setPrintSizeId(priced.size().id());
    line.setQuantity(priced.quantity());
    line.setUnitPriceVnd(priced.unitPriceVnd());
    line.setAmountVnd(priced.amountVnd());
    return line;
  }

  /**
   * TC014, UC20: chặn báo giá / tạo đơn nếu lab chưa khai báo máy tráng / scan tương thích (hoặc
   * toàn bộ máy tương thích đang {@code DOWN}) cho quy trình và khổ phim của các cuộn đã chọn.
   */
  private void requireLabSupportsOrderMachines(Long filmLabId, List<PricedRoll> pricedRolls) {
    Map<List<Long>, Integer> rollCountsByPair = new LinkedHashMap<>();
    for (PricedRoll roll : pricedRolls) {
      List<Long> key =
          List.of(roll.servicePackage().filmProcessId(), roll.servicePackage().filmFormatId());
      rollCountsByPair.merge(key, 1, Integer::sum);
    }
    List<RollGroup> groups =
        rollCountsByPair.entrySet().stream()
            .map(
                entry ->
                    new RollGroup(
                        entry.getKey().get(0), entry.getKey().get(1), entry.getValue(), 36))
            .toList();
    capacitySchedulingService
        .findOrderMachineUnavailabilityReason(filmLabId, groups)
        .ifPresent(
            reason -> {
              throw new BusinessException(
                  ErrorCode.ORDER_MACHINE_UNAVAILABLE, reason, Map.of("field", ROLLS));
            });
  }

  /** BR-63: {@code percent}% giá trị dịch vụ của một cuộn, làm tròn nửa lên tới đồng. */
  static long expressSurcharge(int percent, long serviceValueVnd) {
    return (percent * serviceValueVnd + 50) / 100;
  }

  /**
   * BR-61, UH-54: lab phải còn suất Express cho mọi cuộn trong khoảng ngày cam kết, hỏi engine của
   * UC69 qua {@link CapacitySchedulingService#checkExpressAvailability} (không giữ suất). Nhóm cuộn
   * và số kiểu trung bình tính như khi lab xếp lịch.
   *
   * @return hạn cam kết Express, dùng làm {@code expectedReturnAt}
   */
  private Instant requireExpressSlot(Long filmLabId, List<PricedRoll> rolls, Instant now) {
    Map<List<Long>, List<PricedRoll>> byGroup =
        rolls.stream()
            .collect(
                Collectors.groupingBy(
                    roll ->
                        List.of(
                            roll.servicePackage().filmProcessId(),
                            roll.servicePackage().filmFormatId()),
                    LinkedHashMap::new,
                    Collectors.toList()));
    List<RollGroup> groups =
        byGroup.entrySet().stream()
            .map(
                entry -> {
                  List<PricedRoll> group = entry.getValue();
                  int frames =
                      group.stream().mapToInt(roll -> roll.request().exposureCount()).sum();
                  return new RollGroup(
                      entry.getKey().get(0),
                      entry.getKey().get(1),
                      group.size(),
                      Math.ceilDiv(frames, group.size()));
                })
            .toList();
    ExpressAvailability availability =
        capacitySchedulingService.checkExpressAvailability(filmLabId, now, groups);
    if (!availability.available()) {
      String message =
          "Film Lab đã hết suất Express trong khoảng ngày cam kết. Hãy chọn hạng Standard.";
      Map<String, Object> properties = new LinkedHashMap<>();
      properties.put(ERRORS, List.of(new FieldViolation("serviceTier", message)));
      if (availability.availableFrom() != null) {
        properties.put("expressAvailableFrom", availability.availableFrom());
      }
      throw new BusinessException(ErrorCode.ORDER_EXPRESS_FULL, message, properties);
    }
    return availability.commitmentAt();
  }

  /** Thanh toán COD chưa được hỗ trợ; PARCEL_SHIPPING và PICKUP đã được hỗ trợ (UC21). */
  private static void validateUnsupportedOptions(CreateServiceOrderRequest request) {
    if (request.paymentMethod() == PaymentMethod.COD) {
      String message =
          request.filmHandoverMethod() == FilmHandoverMethod.SELF_DROP_OFF
              ? "COD không áp dụng cho đơn tự mang phim tới lab (BR-09)."
              : "Thanh toán COD chưa được hỗ trợ.";
      throw notSupported("paymentMethod", message);
    }
  }

  /**
   * UC20, UC21: PICKUP và PARCEL_SHIPPING bắt buộc địa chỉ, quận, tỉnh, số điện thoại, khung giờ
   * lấy ({@code ck_service_orders_customer_address}); có khung giờ thì {@code end > start} ({@code
   * ck_service_orders_pickup_window}) và chưa qua. Lỗi định dạng / thiếu trường → 400.
   */
  private static void validateHandoverDetails(
      CreateServiceOrderRequest request, Instant now) {
    if (request.filmHandoverMethod() == FilmHandoverMethod.SELF_DROP_OFF) {
      return;
    }
    List<FieldViolation> violations = new ArrayList<>();
    String required = "Bắt buộc khi chọn giao nhận qua đơn vị vận chuyển.";
    if (blankToNull(request.customerAddressLine()) == null) {
      violations.add(new FieldViolation("customerAddressLine", required));
    }
    if (blankToNull(request.customerDistrict()) == null) {
      violations.add(new FieldViolation("customerDistrict", required));
    }
    if (blankToNull(request.customerProvince()) == null) {
      violations.add(new FieldViolation("customerProvince", required));
    }
    if (blankToNull(request.customerPhone()) == null) {
      violations.add(new FieldViolation("customerPhone", required));
    }
    if (request.pickupWindowStartAt() == null) {
      violations.add(new FieldViolation("pickupWindowStartAt", required));
    }
    if (request.pickupWindowEndAt() == null) {
      violations.add(new FieldViolation("pickupWindowEndAt", required));
    }
    if (request.pickupWindowStartAt() != null
        && request.pickupWindowEndAt() != null
        && !request.pickupWindowEndAt().isAfter(request.pickupWindowStartAt())) {
      violations.add(
          new FieldViolation(
              "pickupWindowEndAt", "Giờ kết thúc khung lấy phim phải sau giờ bắt đầu."));
    } else if (request.pickupWindowEndAt() != null && !request.pickupWindowEndAt().isAfter(now)) {
      violations.add(new FieldViolation("pickupWindowEndAt", "Khung giờ lấy phim đã qua."));
    }
    if (!violations.isEmpty()) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          "Thông tin lấy phim tận nơi chưa hợp lệ.",
          Map.of(ERRORS, violations));
    }
  }

  /** UC20, {@code ck_film_rolls_stock}: mỗi cuộn đúng một trong dòng phim danh mục / tên tự nhập. */
  private static void validateFilmStockChoice(List<FilmRollRequest> rolls) {
    for (int i = 0; i < rolls.size(); i++) {
      FilmRollRequest roll = rolls.get(i);
      boolean hasId = roll.filmStockId() != null;
      boolean hasText = blankToNull(roll.filmStockNameText()) != null;
      if (hasId == hasText) {
        throw fieldError(
            ROLLS + "[" + i + "].filmStockId",
            "Chọn dòng phim từ danh mục hoặc nhập tên dòng phim (chỉ một trong hai).");
      }
    }
  }

  /** BR-16: gói thuộc lab, đang bán, Service Type / Film Process / Film Format còn ACTIVE. */
  private static void requireOrderablePackage(
      ServicePackageResponse servicePackage, ActiveMasterdata active, String prefix) {
    String field = prefix + "servicePackageId";
    if (servicePackage == null) {
      throw rollError(
          ErrorCode.ORDER_PACKAGE_NOT_ORDERABLE, field, "Gói dịch vụ không thuộc Film Lab đã chọn.");
    }
    if (servicePackage.status() != ServicePackageStatus.ON_SALE
        || !active.serviceTypeIds().contains(servicePackage.serviceTypeId())
        || !active.filmProcessIds().contains(servicePackage.filmProcessId())
        || !active.filmFormatIds().contains(servicePackage.filmFormatId())) {
      throw rollError(
          ErrorCode.ORDER_PACKAGE_NOT_ORDERABLE, field, "Gói dịch vụ hiện không còn được bán.");
    }
  }

  private static ServicePackageScanOptionResponse findScanOption(
      ServicePackageResponse servicePackage, Long scanOptionId, String prefix) {
    if (scanOptionId == null) {
      return null;
    }
    return servicePackage.scanOptions().stream()
        .filter(option -> option.id().equals(scanOptionId))
        .findFirst()
        .orElseThrow(
            () ->
                rollError(
                    ErrorCode.ORDER_SCAN_OPTION_INVALID,
                    prefix + "servicePackageScanOptionId",
                    "Mức scan không thuộc gói dịch vụ đã chọn."));
  }

  /**
   * Master data ACTIVE đọc qua {@link MasterdataService} (có cache), không inject repository của
   * masterdata (R4). Danh mục dòng phim chỉ đọc khi có cuộn chọn từ danh mục.
   */
  private ActiveMasterdata loadActiveMasterdata(List<FilmRollRequest> rolls) {
    Set<Long> filmStockIds =
        rolls.stream().anyMatch(roll -> roll.filmStockId() != null)
            ? masterdataService.getFilmStocks(null).stream()
                .map(FilmStockResponse::id)
                .collect(Collectors.toSet())
            : Set.of();
    return new ActiveMasterdata(
        masterdataService.getServiceTypes().stream()
            .map(ServiceTypeResponse::id)
            .collect(Collectors.toSet()),
        masterdataService.getFilmProcesses().stream()
            .map(FilmProcessResponse::id)
            .collect(Collectors.toSet()),
        masterdataService.getFilmFormats().stream()
            .map(FilmFormatResponse::id)
            .collect(Collectors.toSet()),
        filmStockIds);
  }

  /** N-05: thông tin từng cuộn (cùng thứ tự với {@code rolls}); danh mục nạp một lần cho cả đơn. */
  private List<FilmRollContextResponse> loadFilms(List<PricedRoll> rolls) {
    return filmRollContextLoader.load(
        rolls.stream()
            .map(
                roll ->
                    new FilmRollContextLoader.RollSettings(
                        roll.request().filmStockId(),
                        blankToNull(roll.request().filmStockNameText()),
                        roll.request().filmFormatId(),
                        roll.servicePackage().filmProcessId(),
                        roll.request().shootingIso(),
                        roll.pushPullStops()))
            .toList());
  }

  /**
   * UC20 (N-05): chặn tổ hợp làm hỏng phim hoặc hoá chất của lab, kể cả khi khách đã xác nhận
   * cross-process → 422 {@code ORDER_FILM_PROCESS_INCOMPATIBLE}; {@code errors} liệt kê mọi cuộn
   * vi phạm.
   */
  private static void requireCompatibleFilmProcess(List<FilmRollContextResponse> films) {
    List<FieldViolation> violations = new ArrayList<>();
    for (int i = 0; i < films.size(); i++) {
      String field = ROLLS + "[" + i + "].servicePackageId";
      films.get(i).warnings().stream()
          .filter(warning -> warning.code() == FilmRollWarningCode.INCOMPATIBLE_PROCESS)
          .forEach(warning -> violations.add(new FieldViolation(field, warning.message())));
    }
    if (!violations.isEmpty()) {
      throw new BusinessException(
          ErrorCode.ORDER_FILM_PROCESS_INCOMPATIBLE,
          "Đơn có cuộn phim không tráng được bằng quy trình của gói đã chọn.",
          Map.of(ERRORS, violations));
    }
  }

  /**
   * UC20 (N-05): mọi cuộn cross-process phải được khách xác nhận, nếu không 422 {@code
   * ORDER_CROSS_PROCESS_UNCONFIRMED}; {@code errors} liệt kê tất cả cuộn chưa xác nhận.
   */
  private static void requireCrossProcessConfirmed(
      List<FilmRollRequest> rolls, List<FilmRollContextResponse> films) {
    List<FieldViolation> violations = new ArrayList<>();
    for (int i = 0; i < rolls.size(); i++) {
      FilmRollContextResponse film = films.get(i);
      if (film.crossProcess() && !Boolean.TRUE.equals(rolls.get(i).crossProcessConfirmed())) {
        violations.add(
            new FieldViolation(
                ROLLS + "[" + i + "].crossProcessConfirmed",
                ("Cuộn %d (%s) sẽ tráng %s, khác quy trình thường dùng của dòng phim"
                        + " (cross-process). Hãy xác nhận trước khi đặt đơn.")
                    .formatted(i + 1, film.displayName(), film.process().displayName())));
      }
    }
    if (!violations.isEmpty()) {
      throw new BusinessException(
          ErrorCode.ORDER_CROSS_PROCESS_UNCONFIRMED,
          "Đơn có cuộn phim tráng cross-process chưa được xác nhận.",
          Map.of(ERRORS, violations));
    }
  }

  private static FilmRoll toFilmRoll(Long serviceOrderId, PricedRoll priced) {
    FilmRollRequest request = priced.request();
    FilmRoll roll = new FilmRoll();
    roll.setServiceOrderId(serviceOrderId);
    roll.setRollSequence((short) priced.sequence());
    roll.setFilmStockId(request.filmStockId());
    roll.setFilmStockNameText(
        request.filmStockId() == null ? blankToNull(request.filmStockNameText()) : null);
    roll.setFilmFormatId(request.filmFormatId());
    roll.setFilmProcessId(priced.servicePackage().filmProcessId());
    roll.setServicePackageId(priced.servicePackage().id());
    roll.setServicePackageScanOptionId(
        priced.scanOption() == null ? null : priced.scanOption().id());
    roll.setExposureCount(request.exposureCount());
    roll.setShootingIso(request.shootingIso());
    roll.setPushPullStops(priced.pushPullStops());
    roll.setUnitPriceVnd(priced.unitPriceVnd());
    roll.setScanOptionPriceVnd(priced.scanOptionPriceVnd());
    roll.setPushPullSurchargeVnd(priced.pushPullSurchargeVnd());
    roll.setExpressSurchargeVnd(priced.expressSurchargeVnd());
    roll.setStatus(FilmRollStatus.DECLARED);
    return roll;
  }

  /**
   * UC72: Photographer trả lời thay đổi lịch do sự cố máy.
   *
   * <ul>
   *   <li>CR-14: đơn không tồn tại hoặc không thuộc Photographer → 404 {@code ORDER_NOT_FOUND}.
   *   <li>{@code WAIT}, {@code CANCEL}: chuyển cho {@link ScheduleChangeService#answer}. Với
   *       {@code CANCEL}, domain machine phát {@link ScheduleChangeCancelledEvent} và {@link
   *       #onScheduleChangeCancelled} huỷ đơn + hoàn 100% trong cùng transaction.
   *   <li>{@code TRANSFER} (chuyển lab) chưa hỗ trợ → 422 {@code ORDER_OPTION_NOT_SUPPORTED}. Giá
   *       trị khác bị Bean Validation chặn (400).
   *   <li>Việc kiểm {@code scheduleChangeId} thuộc đơn, còn chờ trả lời và ghi câu trả lời thuộc
   *       domain machine ({@link ScheduleChangeService#answer}); order không đọc {@code
   *       schedule_changes}.
   * </ul>
   */
  @Override
  @Transactional
  public void answerScheduleChange(
      Long photographerAccountId,
      Long orderId,
      Long scheduleChangeId,
      AnswerScheduleChangeRequest request) {
    ServiceOrder order =
        serviceOrderRepository
            .findByIdAndPhotographerAccountId(orderId, photographerAccountId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.ORDER_NOT_FOUND, "Không tìm thấy đơn dịch vụ."));
    if (SCHEDULE_CHANGE_TRANSFER.equals(request.choice())) {
      throw new BusinessException(
          ErrorCode.ORDER_OPTION_NOT_SUPPORTED,
          "Chuyển lab chưa được hỗ trợ. Vui lòng chọn Chờ hoặc Huỷ, hoặc liên hệ Admin.");
    }
    scheduleChangeService.answer(scheduleChangeId, order.getId(), request.choice(), request.note());
  }

  /**
   * UC25, CR-01, CR-02, CR-14: chỉ đơn của Photographer; 20 dòng mặc định, tối đa 100; mới nhất
   * trước. Tên lab ({@link FilmLabService#getLabBriefs}) và số cuộn ({@code
   * FilmRollRepository#countByServiceOrderIds}) mỗi thứ đọc bằng một query gộp cho cả trang (không
   * N+1).
   */
  @Override
  @Transactional(readOnly = true)
  public PageResponse<ServiceOrderSummaryResponse> getMyOrders(
      Long photographerAccountId, SearchServiceOrderRequest request) {
    int page = request.page() == null ? 0 : request.page();
    int size = request.size() == null ? DEFAULT_PAGE_SIZE : Math.min(request.size(), MAX_PAGE_SIZE);
    PageRequest pageable = PageRequest.of(page, size, NEWEST_FIRST);
    Page<ServiceOrder> orders =
        request.status() == null
            ? serviceOrderRepository.findByPhotographerAccountId(photographerAccountId, pageable)
            : serviceOrderRepository.findByPhotographerAccountIdAndStatus(
                photographerAccountId, request.status(), pageable);
    if (orders.isEmpty()) {
      return PageResponse.from(orders, order -> serviceOrderMapper.toSummaryResponse(order, null, 0));
    }

    List<Long> orderIds = orders.map(ServiceOrder::getId).getContent();
    Map<Long, Long> rollCounts =
        filmRollRepository.countByServiceOrderIds(orderIds).stream()
            .collect(Collectors.toMap(RollCountRow::getServiceOrderId, RollCountRow::getRollCount));
    Map<Long, String> labNames =
        filmLabService
            .getLabBriefs(
                orders.getContent().stream().map(ServiceOrder::getFilmLabId).distinct().toList())
            .stream()
            .collect(Collectors.toMap(FilmLabBriefResponse::id, FilmLabBriefResponse::labName));
    Map<Long, List<OrderScheduleChangeResponse>> scheduleChangesByOrderId =
        scheduleChangeService.getByServiceOrderIds(orderIds);
    return PageResponse.from(
        orders,
        order ->
            serviceOrderMapper.toSummaryResponse(
                order,
                labNames.get(order.getFilmLabId()),
                rollCounts.getOrDefault(order.getId(), 0L),
                scheduleChangesByOrderId.getOrDefault(order.getId(), List.of())));
  }

  /**
   * UC25, CR-14: chi tiết đơn của Photographer; đơn không tồn tại hoặc của người khác → 404 {@code
   * ORDER_NOT_FOUND}. Gồm lab (tên, địa chỉ), cuộn, dòng thời gian công đoạn (BR-07), bàn giao
   * (BR-25, qua {@link FilmHandoverService}). Không trả dữ liệu nội bộ của lab ({@link
   * ServiceOrderDetailResponse}).
   */
  @Override
  @Transactional(readOnly = true)
  public ServiceOrderDetailResponse getMyOrder(Long photographerAccountId, Long orderId) {
    ServiceOrder order =
        serviceOrderRepository
            .findByIdAndPhotographerAccountId(orderId, photographerAccountId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.ORDER_NOT_FOUND, "Không tìm thấy đơn dịch vụ."));
    return toDetailResponse(order);
  }

  @Override
  @Transactional(readOnly = true)
  public ServiceOrderDetailResponse getOrderDetailForAdmin(Long orderId) {
    ServiceOrder order =
        serviceOrderRepository
            .findById(orderId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.ORDER_NOT_FOUND, "Không tìm thấy đơn dịch vụ."));
    return toDetailResponse(order);
  }

  /**
   * UC28: Photographer xác nhận đã nhận phim / đồng ý lab giữ âm bản.
   *
   * <ul>
   *   <li>CR-14: đơn không tồn tại hoặc của người khác → 404 {@code ORDER_NOT_FOUND}. Đọc đơn bằng
   *       {@code SELECT ... FOR UPDATE} rồi mới kiểm trạng thái: chỉ {@code DELIVERED}; khác (kể cả
   *       xác nhận lần hai) → 409 {@code ORDER_STATUS_CONFLICT}.
   *   <li>{@code closed_at = now}, trạng thái → {@code CLOSED}.
   *   <li>UC04: báo chủ lab đơn đã đóng. BR-32: audit {@code ORDER_CLOSED}.
   * </ul>
   */
  @Override
  @Transactional
  public ServiceOrderDetailResponse confirmReceipt(Long photographerAccountId, Long orderId) {
    ServiceOrder order =
        serviceOrderRepository
            .findByIdAndPhotographerAccountIdForUpdate(orderId, photographerAccountId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.ORDER_NOT_FOUND, "Không tìm thấy đơn dịch vụ."));
    ServiceOrderStatus before = order.getStatus();
    if (before != ServiceOrderStatus.DELIVERED) {
      throw new BusinessException(
          ErrorCode.ORDER_STATUS_CONFLICT,
          "Chỉ xác nhận đã nhận được với đơn lab đã trả phim; đơn "
              + order.getOrderCode()
              + " đang ở trạng thái "
              + before.name()
              + ".");
    }
    if (order.getPaymentMethod() == PaymentMethod.PAY_AT_LAB
        && !orderPayAtLabPaymentService.hasConfirmedCollection(order.getId())) {
      throw new BusinessException(
          ErrorCode.ORDER_PAY_AT_LAB_NOT_CONFIRMED,
          "Cần xác nhận bản ghi thu tiền tại lab trước khi hoàn tất đơn "
              + order.getOrderCode()
              + ".");
    }

    return toDetailResponse(closeDeliveredOrder(order, null));
  }

  /**
   * UC28 / UC29: đóng đơn {@code DELIVERED} đã khoá dòng → {@code CLOSED}, {@code closed_at = now};
   * ghi hoa hồng (BR-10, BR-26), audit {@code ORDER_CLOSED} (BR-32), báo chủ lab (UC04).
   *
   * @param autoClosedAfterDays {@code null}: Photographer xác nhận (UC28); có giá trị: job tự đóng
   *     sau số ngày đó (UC29) — audit thêm {@code autoClosed = true}, báo cả Photographer
   */
  private ServiceOrder closeDeliveredOrder(ServiceOrder order, Integer autoClosedAfterDays) {
    final ServiceOrderStatus before = order.getStatus();
    final boolean autoClosed = autoClosedAfterDays != null;
    order.setClosedAt(clock.instant());
    order.setStatus(ServiceOrderStatus.CLOSED);
    try {
      order = serviceOrderRepository.saveAndFlush(order);
    } catch (OptimisticLockingFailureException ex) {
      throw new BusinessException(
          ErrorCode.ORDER_STATUS_CONFLICT,
          "Đơn đã bị thay đổi bởi người khác. Vui lòng tải lại trang và thử lại.");
    }

    // BR-10, BR-26 / SPEC-00 §4.6: ghi nhận hoa hồng khi đơn CLOSED trong cùng transaction; chỉ lấy
    // gói của các cuộn RECEIVED (cuộn DAMAGED / NOT_RECEIVED hoa hồng = 0).
    List<Long> servicePackageIds =
        filmRollRepository.findByServiceOrderIdOrderByRollSequenceAsc(order.getId()).stream()
            .filter(roll -> roll.getStatus() == FilmRollStatus.RECEIVED)
            .map(FilmRoll::getServicePackageId)
            .distinct()
            .toList();
    long serviceValueVnd =
        order.getFinalTotalVnd() != null ? order.getFinalTotalVnd() : order.getEstimatedTotalVnd();
    commissionService.recordForClosedOrder(
        new ClosedOrderCommission(
            order.getId(),
            order.getFilmLabId(),
            servicePackageIds,
            order.getPaymentMethod().name(),
            serviceValueVnd,
            order.getClosedAt()));

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.ORDER_CLOSED,
            AuditTargetType.SERVICE_ORDER,
            order.getId(),
            autoClosed ? "System: ORDER_AUTO_CLOSE" : null,
            Map.of("status", before.name()),
            autoClosed
                ? Map.of("status", order.getStatus().name(), "autoClosed", true)
                : Map.of("status", order.getStatus().name())));
    OrderingFilmLabResponse lab = filmLabService.getLabForOrdering(order.getFilmLabId());
    if (autoClosed) {
      notifyAutoClosed(lab, order, autoClosedAfterDays);
    } else {
      notifyLabOwnerClosed(lab, order);
    }
    return order;
  }

  /**
   * UC60, BR-38, MSG07: số tiền hoàn và phí nếu Photographer huỷ đơn ngay lúc này, để FE yêu cầu
   * xác nhận lần hai. Không ghi DB; dùng chung {@link #cancellationTerms} với {@link #cancel} nên
   * số trong báo giá và số khi huỷ thật không lệch.
   *
   * <p>CR-14: đơn không tồn tại hoặc của người khác → 404 {@code ORDER_NOT_FOUND}. Đơn không huỷ
   * được không báo lỗi: trả {@code cancellable = false} kèm {@code reasonIfNot}.
   */
  @Override
  @Transactional(readOnly = true)
  public CancellationQuoteResponse cancellationQuote(Long photographerAccountId, Long orderId) {
    ServiceOrder order =
        serviceOrderRepository
            .findByIdAndPhotographerAccountId(orderId, photographerAccountId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.ORDER_NOT_FOUND, "Không tìm thấy đơn dịch vụ."));
    CancellationTerms terms = cancellationTerms(order);
    return new CancellationQuoteResponse(
        terms.cancellable(),
        terms.reasonIfNot(),
        terms.netPaidVnd(),
        terms.feeRatePercent(),
        terms.feeVnd(),
        terms.refundVnd(),
        terms.filmReturnRequired());
  }

  /**
   * UC60, BR-38: Photographer huỷ đơn.
   *
   * <ul>
   *   <li>CR-14: đơn không tồn tại hoặc của người khác → 404 {@code ORDER_NOT_FOUND}. Đọc đơn bằng
   *       {@code SELECT ... FOR UPDATE} rồi mới kiểm trạng thái.
   *   <li>BR-38, trước khi lab nhận phim ({@link #CANCELLABLE_BEFORE_RECEIPT}): {@code
   *       cancellation_fee_vnd = 0}, hoàn 100% số đã trả.
   *   <li>BR-38, sau khi lab nhận phim ({@link #CANCELLABLE_AFTER_RECEIPT}): phí = {@code
   *       ORDER_CANCELLATION_FEE_RATE}% số đã trả ({@link #cancellationFee}), hoàn phần còn
   *       lại; nhả công suất ({@link CapacitySchedulingService#release}). BR-25: lab phải trả phim
   *       cho khách ({@code filmReturnPending}), báo chủ lab và Photographer.
   *   <li>BR-38: kết quả đã sẵn sàng / đã bàn giao ({@code READY_FOR_HANDOVER}, {@code DELIVERED},
   *       {@code CLOSED}) → 409 {@code ORDER_STATUS_CONFLICT}, gợi ý gửi khiếu nại. {@code
   *       SUSPENDED}, {@code CANCELLED} (huỷ lần hai) → 409.
   *   <li>{@code status = CANCELLED}, {@code cancelled_at = now}, {@code cancelled_by_account_id} =
   *       Photographer, {@code cancellation_reason} (10–500 ký tự sau khi cắt khoảng trắng).
   *   <li>UC04: báo chủ lab khi đơn đã tới lab (khác {@code AWAITING_PAYMENT}). BR-32: audit {@code
   *       ORDER_CANCELLED} kèm {@code cancellationFeeVnd}, {@code refundVnd}, {@code
   *       feeRatePercent}.
   * </ul>
   */
  @Override
  @Transactional
  public ServiceOrderDetailResponse cancel(
      Long photographerAccountId, Long orderId, CancelServiceOrderRequest request) {
    ServiceOrder order =
        serviceOrderRepository
            .findByIdAndPhotographerAccountIdForUpdate(orderId, photographerAccountId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.ORDER_NOT_FOUND, "Không tìm thấy đơn dịch vụ."));
    ServiceOrderStatus before = order.getStatus();
    CancellationTerms terms = cancellationTerms(order);
    if (!terms.cancellable()) {
      throw new BusinessException(ErrorCode.ORDER_STATUS_CONFLICT, terms.reasonIfNot());
    }

    // Bean Validation đếm cả khoảng trắng đầu/cuối; kiểm lại độ dài sau khi cắt.
    String reason = request.reason().strip();
    if (reason.length() < 10) {
      throw fieldError("reason", "Lý do huỷ đơn từ 10 đến 500 ký tự.");
    }
    order.setStatus(ServiceOrderStatus.CANCELLED);
    order.setCancelledAt(clock.instant());
    order.setCancelledByAccountId(photographerAccountId);
    order.setCancellationReason(reason);
    order.setCancellationFeeVnd(terms.feeVnd());
    order = saveCancelledOrder(order);

    long refundVnd = refundOnCancel(order.getId(), reason, terms.feeVnd());
    if (terms.filmReturnRequired()) {
      capacitySchedulingService.release(order.getId());
    }
    shipmentService.cancelForOrder(order.getId(), reason);

    Map<String, Object> auditAfter = new LinkedHashMap<>();
    auditAfter.put("status", order.getStatus().name());
    auditAfter.put("cancellationFeeVnd", order.getCancellationFeeVnd());
    auditAfter.put("refundVnd", refundVnd);
    auditAfter.put("feeRatePercent", terms.feeRatePercent());
    auditAfter.put("reason", reason);
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.ORDER_CANCELLED,
            AuditTargetType.SERVICE_ORDER,
            order.getId(),
            null,
            Map.of("status", before.name()),
            auditAfter));

    List<FilmHandoverResponse> handovers = filmHandoverService.getByServiceOrderId(order.getId());
    boolean filmReturnPending = CancelledOrderFilmReturn.isPending(order, handovers);
    if (before != ServiceOrderStatus.AWAITING_PAYMENT) {
      OrderingFilmLabResponse lab = filmLabService.getLabForOrdering(order.getFilmLabId());
      notifyLabOwnerCancelled(lab, order, "Photographer");
      if (filmReturnPending) {
        notifyFilmReturnRequired(lab, order);
      }
    }
    return toDetailResponse(order, handovers, filmReturnPending);
  }

  /**
   * BR-38: điều kiện và số tiền khi Photographer huỷ đơn; dùng chung cho {@link #cancellationQuote}
   * và {@link #cancel}. Đọc số đã trả ròng qua {@link PaymentService#netPaidForOrder}.
   */
  private CancellationTerms cancellationTerms(ServiceOrder order) {
    long netPaid = Math.max(0L, paymentService.netPaidForOrder(order.getId()));
    String notCancellable = notCancellableReason(order);
    if (notCancellable != null) {
      return new CancellationTerms(false, notCancellable, netPaid, 0d, 0L, 0L, false);
    }
    boolean afterReceipt = CANCELLABLE_AFTER_RECEIPT.contains(order.getStatus());
    double feeRate =
        afterReceipt
            ? systemParameterService.getPercent(SystemParameterKey.ORDER_CANCELLATION_FEE_RATE)
            : 0d;
    long fee = afterReceipt ? cancellationFee(netPaid, feeRate) : 0L;
    return new CancellationTerms(true, null, netPaid, feeRate, fee, netPaid - fee, afterReceipt);
  }

  /** BR-38: câu báo lỗi khi Photographer không huỷ được đơn; {@code null} khi huỷ được. */
  private static String notCancellableReason(ServiceOrder order) {
    ServiceOrderStatus status = order.getStatus();
    if (CANCELLABLE_BEFORE_RECEIPT.contains(status) || CANCELLABLE_AFTER_RECEIPT.contains(status)) {
      return null;
    }
    if (RESULT_READY_STATUSES.contains(status)) {
      return "Đơn "
          + order.getOrderCode()
          + " đã có kết quả, không thể huỷ. Nếu có vấn đề, vui lòng gửi khiếu nại cho đơn này.";
    }
    if (status == ServiceOrderStatus.SUSPENDED) {
      return "Đơn đang bị tạm ngưng, không thể huỷ.";
    }
    return "Đơn "
        + order.getOrderCode()
        + " đang ở trạng thái "
        + status.name()
        + ", không thể huỷ.";
  }

  /**
   * BR-38: phí huỷ = {@code netPaidVnd × feeRatePercent / 100}, làm tròn {@code HALF_UP} về đồng
   * (CR-05), kẹp trong {@code [0, netPaidVnd]}.
   */
  static long cancellationFee(long netPaidVnd, double feeRatePercent) {
    if (netPaidVnd <= 0 || feeRatePercent <= 0) {
      return 0L;
    }
    long fee =
        BigDecimal.valueOf(netPaidVnd)
            .multiply(BigDecimal.valueOf(feeRatePercent))
            .divide(ONE_HUNDRED, 0, RoundingMode.HALF_UP)
            .longValue();
    return Math.min(Math.max(fee, 0L), netPaidVnd);
  }

  /**
   * Huỷ đơn do hệ thống (job, sự cố máy, lab không phản hồi, khách chọn huỷ khi đổi lịch…).
   *
   * <ul>
   *   <li>Đọc đơn bằng {@code SELECT ... FOR UPDATE}; không có → 404 {@code ORDER_NOT_FOUND}.
   *   <li>Idempotent: đơn đã {@code CANCELLED} → chỉ ghi log.
   *   <li>{@link #SYSTEM_NOT_CANCELLABLE_STATUSES}: BR-38 kết quả đã sẵn sàng / đã bàn giao ({@code
   *       READY_FOR_HANDOVER}, {@code DELIVERED}, {@code CLOSED}), BR-36 đơn đang tạm ngưng ({@code
   *       SUSPENDED}) → 409 {@code ORDER_STATUS_CONFLICT}.
   *   <li>{@code cancelled_by_account_id = null} (System), {@code cancellation_fee_vnd = 0} (hoàn
   *       100%), {@code cancellation_reason} = {@link SystemCancellationReason#label()} + ghi chú,
   *       cắt còn 500 ký tự ({@code ck_service_orders_cancel} bắt buộc có lý do).
   *   <li>Tiền như {@link #cancel}: huỷ mọi payment PENDING (kể cả link {@code ORDER_TOP_UP});
   *       hoàn toàn bộ số đã trả ({@code ORDER_REFUND}).
   *   <li>Nhả công suất ({@link CapacitySchedulingService#release}).
   *   <li>BR-32: audit {@code ORDER_CANCELLED}. UC04: báo Photographer; báo chủ lab khi đơn đã tới
   *       lab (trạng thái trước khác {@code AWAITING_PAYMENT}).
   *   <li>BR-25 (B1-04): lab đã nhận phim ({@code RECEIVED_AT_LAB}) → đơn có {@code
   *       filmReturnPending}; báo chủ lab trả phim và Photographer tới lab nhận lại phim.
   * </ul>
   *
   * <p>{@code REQUIRED}: gọi qua proxy (job) thì tự mở transaction; gọi nội bộ trong bean (listener
   * {@link #onScheduleChangeCancelled}) thì chạy trong transaction của bên gọi.
   */
  @Override
  @Transactional
  public void cancelBySystem(Long serviceOrderId, SystemCancellationReason reason, String note) {
    Objects.requireNonNull(reason, "reason");
    ServiceOrder order =
        serviceOrderRepository
            .findByIdForUpdate(serviceOrderId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.ORDER_NOT_FOUND, "Không tìm thấy đơn dịch vụ."));
    ServiceOrderStatus before = order.getStatus();
    if (before == ServiceOrderStatus.CANCELLED) {
      log.info(
          "cancelBySystem({}) for service order {} already CANCELLED, skipping",
          reason,
          order.getId());
      return;
    }
    if (SYSTEM_NOT_CANCELLABLE_STATUSES.contains(before)) {
      throw new BusinessException(
          ErrorCode.ORDER_STATUS_CONFLICT,
          "Đơn "
              + order.getOrderCode()
              + " đang ở trạng thái "
              + before.name()
              + ", không thể huỷ.");
    }

    String cancellationReason = systemCancellationReason(reason, note);
    order.setStatus(ServiceOrderStatus.CANCELLED);
    order.setCancelledAt(clock.instant());
    order.setCancelledByAccountId(null);
    order.setCancellationReason(cancellationReason);
    order.setCancellationFeeVnd(0L);
    order = saveCancelledOrder(order);

    long refundVnd = refundOnCancel(order.getId(), cancellationReason, 0L);
    capacitySchedulingService.release(order.getId());
    shipmentService.cancelForOrder(order.getId(), cancellationReason);

    Map<String, Object> auditAfter = new LinkedHashMap<>();
    auditAfter.put("status", order.getStatus().name());
    auditAfter.put("reason", cancellationReason);
    auditAfter.put("refundVnd", refundVnd);
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.ORDER_CANCELLED,
            AuditTargetType.SERVICE_ORDER,
            order.getId(),
            "System: " + reason.name(),
            Map.of("status", before.name()),
            auditAfter));
    notifyPhotographerCancelled(order, refundVnd > 0);
    if (before != ServiceOrderStatus.AWAITING_PAYMENT) {
      OrderingFilmLabResponse lab = filmLabService.getLabForOrdering(order.getFilmLabId());
      notifyLabOwnerCancelled(lab, order, "Hệ thống");
      if (CancelledOrderFilmReturn.isPending(
          order, filmHandoverService.getByServiceOrderId(order.getId()))) {
        notifyFilmReturnRequired(lab, order);
      }
    }
  }

  /**
   * UC72: khách chọn Huỷ khi ngày hẹn trả mới vượt cam kết (domain machine phát {@link
   * ScheduleChangeCancelledEvent} trong {@code ScheduleChangeService#answer}) → huỷ đơn, hoàn 100%.
   *
   * <p>{@code MANDATORY}: chạy trong transaction của bên phát ({@link #answerScheduleChange} →
   * {@code answer} → publish). {@link #cancelBySystem} được gọi nội bộ trong cùng bean nên không qua
   * proxy: dùng luôn transaction đó, huỷ đơn lỗi thì lựa chọn của khách cũng rollback.
   */
  @EventListener
  @Transactional(propagation = Propagation.MANDATORY)
  public void onScheduleChangeCancelled(ScheduleChangeCancelledEvent event) {
    cancelBySystem(
        event.serviceOrderId(),
        SystemCancellationReason.SCHEDULE_CHANGE_DECLINED,
        "Thay đổi lịch #" + event.scheduleChangeId());
  }

  /**
   * UH-18: đơn {@code ONLINE} còn {@code AWAITING_PAYMENT} sau {@code
   * UNPAID_ORDER_AUTO_CANCEL_HOURS} giờ kể từ {@code created_at} → {@link #cancelBySystem} với
   * {@link SystemCancellationReason#PAYMENT_EXPIRED}. Trước hạn khách vẫn tạo lại link được.
   */
  @Override
  public int cancelUnpaidOverdueOrders() {
    int hours =
        systemParameterService.getInteger(SystemParameterKey.UNPAID_ORDER_AUTO_CANCEL_HOURS);
    Instant cutoff = clock.instant().minus(Duration.ofHours(hours));
    List<Long> ids =
        serviceOrderRepository.findIdsByStatusAndPaymentMethodCreatedBefore(
            ServiceOrderStatus.AWAITING_PAYMENT, PaymentMethod.ONLINE, cutoff, JOB_BATCH);
    return processEachInOwnTransaction(
        "UnpaidOrderAutoCancel",
        ids,
        id ->
            cancelIfStillOverdue(
                id,
                order ->
                    order.getStatus() == ServiceOrderStatus.AWAITING_PAYMENT
                        && order.getPaymentMethod() == PaymentMethod.ONLINE
                        && order.getCreatedAt().isBefore(cutoff),
                SystemCancellationReason.PAYMENT_EXPIRED,
                order ->
                    "Quá "
                        + hours
                        + " giờ chưa thanh toán kể từ khi tạo đơn lúc "
                        + vietnamTime(order.getCreatedAt())));
  }

  /**
   * BR-39, UC22: lab không nhận / từ chối trước {@code lab_response_due_at} → {@link
   * #cancelBySystem} với {@link SystemCancellationReason#LAB_NO_RESPONSE} (hoàn 100%, không cần
   * Admin).
   */
  @Override
  public int cancelLabNoResponseOrders() {
    Instant now = clock.instant();
    List<Long> ids =
        serviceOrderRepository.findIdsByStatusAndLabResponseDueBefore(
            ServiceOrderStatus.AWAITING_LAB_CONFIRMATION, now, JOB_BATCH);
    return processEachInOwnTransaction(
        "LabResponseTimeout",
        ids,
        id ->
            cancelIfStillOverdue(
                id,
                order ->
                    order.getStatus() == ServiceOrderStatus.AWAITING_LAB_CONFIRMATION
                        && order.getLabResponseDueAt() != null
                        && order.getLabResponseDueAt().isBefore(now),
                SystemCancellationReason.LAB_NO_RESPONSE,
                order -> "Hạn phản hồi " + vietnamTime(order.getLabResponseDueAt())));
  }

  /**
   * Khách không mang phim tới: đơn {@code SELF_DROP_OFF} còn {@code AWAITING_FILM} sau {@code
   * SELF_DROPOFF_AUTO_CANCEL_DAYS} ngày kể từ {@code accepted_at} → {@link #cancelBySystem} với
   * {@link SystemCancellationReason#FILM_NOT_DELIVERED}. Đơn {@code PICKUP} do shipment xử lý,
   * không chọn ở đây.
   */
  @Override
  public int cancelFilmNotDeliveredOrders() {
    int days = systemParameterService.getInteger(SystemParameterKey.SELF_DROPOFF_AUTO_CANCEL_DAYS);
    Instant cutoff = clock.instant().minus(Duration.ofDays(days));
    List<Long> ids =
        serviceOrderRepository.findIdsByStatusAndHandoverMethodAcceptedBefore(
            ServiceOrderStatus.AWAITING_FILM, FilmHandoverMethod.SELF_DROP_OFF, cutoff, JOB_BATCH);
    return processEachInOwnTransaction(
        "FilmNotDeliveredTimeout",
        ids,
        id ->
            cancelIfStillOverdue(
                id,
                order ->
                    order.getStatus() == ServiceOrderStatus.AWAITING_FILM
                        && order.getFilmHandoverMethod() == FilmHandoverMethod.SELF_DROP_OFF
                        && order.getAcceptedAt() != null
                        && order.getAcceptedAt().isBefore(cutoff),
                SystemCancellationReason.FILM_NOT_DELIVERED,
                order ->
                    "Quá "
                        + days
                        + " ngày kể từ khi lab nhận đơn lúc "
                        + vietnamTime(order.getAcceptedAt())));
  }

  /**
   * UC29, BR-24: đơn {@code DELIVERED} Photographer không xác nhận trong {@code
   * ORDER_AUTO_CLOSE_DAYS} ngày kể từ {@code delivered_at} → {@code CLOSED}, ghi hoa hồng như UC28
   * ({@link #closeDeliveredOrder}); audit {@code autoClosed = true}, báo Photographer và chủ lab.
   *
   * <p>UH-22: chỉ tự đóng đơn {@code ONLINE}.
   */
  @Override
  public int autoCloseDeliveredOrders() {
    int days = systemParameterService.getInteger(SystemParameterKey.ORDER_AUTO_CLOSE_DAYS);
    Instant cutoff = clock.instant().minus(Duration.ofDays(days));
    List<PaymentMethod> autoCloseMethods = List.of(PaymentMethod.ONLINE, PaymentMethod.PAY_AT_LAB);
    List<Long> ids =
        serviceOrderRepository.findIdsByStatusAndPaymentMethodsDeliveredBefore(
            ServiceOrderStatus.DELIVERED, autoCloseMethods, cutoff, JOB_BATCH);
    return processEachInOwnTransaction(
        "OrderAutoClose",
        ids,
        id -> {
          ServiceOrder order = serviceOrderRepository.findByIdForUpdate(id).orElse(null);
          if (order == null
              || order.getStatus() != ServiceOrderStatus.DELIVERED
              || !autoCloseMethods.contains(order.getPaymentMethod())
              || order.getDeliveredAt() == null
              || !order.getDeliveredAt().isBefore(cutoff)) {
            return false;
          }
          if (order.getPaymentMethod() == PaymentMethod.PAY_AT_LAB
              && !orderPayAtLabPaymentService.hasConfirmedCollection(order.getId())) {
            return false;
          }
          if (orderComplaintStatusReader.hasOpenComplaint(order.getId())) {
            return false;
          }
          closeDeliveredOrder(order, days);
          return true;
        });
  }

  /**
   * Job: chạy {@code action} cho từng đơn trong một transaction mới ({@code REQUIRES_NEW}). Đơn lỗi
   * → rollback riêng đơn đó, log warn kèm id, chạy tiếp các đơn còn lại.
   *
   * @param action trả {@code true} nếu đã xử lý đơn, {@code false} nếu bỏ qua (đơn đã đổi)
   * @return số đơn đã xử lý
   */
  private int processEachInOwnTransaction(
      String jobName, List<Long> orderIds, Function<Long, Boolean> action) {
    TransactionTemplate perOrder = new TransactionTemplate(transactionManager);
    perOrder.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    int processed = 0;
    for (Long orderId : orderIds) {
      try {
        if (Boolean.TRUE.equals(perOrder.execute(status -> action.apply(orderId)))) {
          processed++;
        }
      } catch (RuntimeException ex) {
        log.warn("[{}] Lỗi khi xử lý đơn {}, bỏ qua: {}", jobName, orderId, ex.toString());
      }
    }
    return processed;
  }

  /**
   * Job huỷ: khoá dòng đơn ({@code SELECT ... FOR UPDATE}), kiểm lại {@code stillOverdue}; còn quá
   * hạn thì {@link #cancelBySystem} trong cùng transaction. Đơn đã đổi (khách vừa trả, lab vừa
   * nhận, đơn đã huỷ) → {@code false}, không lỗi.
   */
  private boolean cancelIfStillOverdue(
      Long orderId,
      Predicate<ServiceOrder> stillOverdue,
      SystemCancellationReason reason,
      Function<ServiceOrder, String> note) {
    ServiceOrder order = serviceOrderRepository.findByIdForUpdate(orderId).orElse(null);
    if (order == null || !stillOverdue.test(order)) {
      return false;
    }
    cancelBySystem(orderId, reason, note.apply(order));
    return true;
  }

  private static String vietnamTime(Instant instant) {
    return NOTIFICATION_TIME.format(instant.atZone(VIETNAM_ZONE));
  }

  /** {@code saveAndFlush} đơn vừa huỷ; xung đột optimistic lock → 409. */
  private ServiceOrder saveCancelledOrder(ServiceOrder order) {
    try {
      return serviceOrderRepository.saveAndFlush(order);
    } catch (OptimisticLockingFailureException ex) {
      throw new BusinessException(
          ErrorCode.ORDER_STATUS_CONFLICT,
          "Đơn đã bị thay đổi bởi người khác. Vui lòng tải lại trang và thử lại.");
    }
  }

  /**
   * BR-38: tiền khi huỷ đơn. Luôn huỷ mọi payment PENDING của đơn (link {@code ORDER_PAYMENT} của
   * đơn {@code AWAITING_PAYMENT}, link {@code ORDER_TOP_UP} của đơn {@code AWAITING_TOP_UP}); số đã
   * trả ròng (chỉ payment SUCCEEDED) trừ phí huỷ > 0 → tạo {@code ORDER_REFUND} phần đó.
   *
   * @param feeVnd phí huỷ giữ lại (0 khi huỷ không mất phí, kể cả hệ thống huỷ)
   * @return số tiền hoàn (0 nếu không còn gì để hoàn)
   */
  private long refundOnCancel(Long orderId, String reason, long feeVnd) {
    paymentService.cancelPendingOrderPayments(orderId, reason);
    long refund = paymentService.netPaidForOrder(orderId) - feeVnd;
    if (refund > 0) {
      paymentService.createOrderRefund(orderId, refund, reason);
      return refund;
    }
    return 0L;
  }

  /**
   * BR-25, UC04: đơn huỷ sau khi lab nhận phim; báo chủ lab trả phim (kèm số cuộn {@code RECEIVED})
   * và báo Photographer tới lab nhận lại phim (gửi sau khi commit).
   */
  private void notifyFilmReturnRequired(OrderingFilmLabResponse lab, ServiceOrder order) {
    long receivedCount =
        filmRollRepository.findByServiceOrderIdOrderByRollSequenceAsc(order.getId()).stream()
            .filter(roll -> roll.getStatus() == FilmRollStatus.RECEIVED)
            .count();
    String title = "Đơn " + order.getOrderCode() + " cần trả lại phim";
    eventPublisher.publishEvent(
        new NotificationEvent(
            lab.ownerAccountId(),
            NotificationType.ORDER_STATUS,
            title,
            "Đơn "
                + order.getOrderCode()
                + " đã huỷ sau khi nhận phim. Vui lòng trả lại "
                + receivedCount
                + " cuộn phim cho khách và ghi nhận trả phim kèm ảnh.",
            null));
    eventPublisher.publishEvent(
        new NotificationEvent(
            order.getPhotographerAccountId(),
            NotificationType.ORDER_STATUS,
            title,
            "Vui lòng tới Film Lab " + lab.labName() + " nhận lại phim.",
            null));
  }

  private static String systemCancellationReason(SystemCancellationReason reason, String note) {
    String text =
        note == null || note.isBlank() ? reason.label() : reason.label() + " — " + note.strip();
    return text.length() > CANCELLATION_REASON_MAX_LENGTH
        ? text.substring(0, CANCELLATION_REASON_MAX_LENGTH)
        : text;
  }

  /** UC04: báo Photographer đơn bị hệ thống huỷ, kèm lý do (gửi sau khi commit). */
  private void notifyPhotographerCancelled(ServiceOrder order, boolean refunded) {
    String body =
        "Đơn "
            + order.getOrderCode()
            + " đã bị huỷ. Lý do: "
            + order.getCancellationReason()
            + ".";
    if (refunded) {
      body += " Số tiền đã thanh toán sẽ được hoàn lại.";
    }
    eventPublisher.publishEvent(
        new NotificationEvent(
            order.getPhotographerAccountId(),
            NotificationType.ORDER_STATUS,
            "Đơn " + order.getOrderCode() + " đã bị huỷ",
            body,
            null));
  }

  /**
   * UC60, UC04: báo chủ lab đơn đã bị huỷ, kèm lý do (gửi sau khi commit).
   *
   * @param cancelledBy chủ thể huỷ hiển thị đầu câu ({@code Photographer}, {@code Hệ thống})
   */
  private void notifyLabOwnerCancelled(
      OrderingFilmLabResponse lab, ServiceOrder order, String cancelledBy) {
    eventPublisher.publishEvent(
        new NotificationEvent(
            lab.ownerAccountId(),
            NotificationType.ORDER_STATUS,
            "Đơn " + order.getOrderCode() + " đã bị huỷ",
            cancelledBy
                + " đã huỷ đơn "
                + order.getOrderCode()
                + " tại Film Lab "
                + lab.labName()
                + ". Lý do: "
                + order.getCancellationReason(),
            null));
  }

  /** UC28, UC04: báo chủ lab Photographer đã xác nhận, đơn đã đóng (gửi sau khi commit). */
  private void notifyLabOwnerClosed(OrderingFilmLabResponse lab, ServiceOrder order) {
    eventPublisher.publishEvent(
        new NotificationEvent(
            lab.ownerAccountId(),
            NotificationType.ORDER_STATUS,
            "Đơn " + order.getOrderCode() + " đã hoàn tất",
            "Photographer đã xác nhận nhận phim của đơn "
                + order.getOrderCode()
                + " tại Film Lab "
                + lab.labName()
                + ". Đơn đã đóng.",
            null));
  }

  /** UC29, UC04: báo Photographer và chủ lab đơn đã tự đóng (gửi sau khi commit). */
  private void notifyAutoClosed(OrderingFilmLabResponse lab, ServiceOrder order, int days) {
    String title = "Đơn " + order.getOrderCode() + " đã hoàn tất";
    String body =
        "Đơn "
            + order.getOrderCode()
            + " đã tự đóng sau "
            + days
            + " ngày kể từ khi lab trả phim.";
    eventPublisher.publishEvent(
        new NotificationEvent(
            order.getPhotographerAccountId(), NotificationType.ORDER_STATUS, title, body, null));
    eventPublisher.publishEvent(
        new NotificationEvent(
            lab.ownerAccountId(), NotificationType.ORDER_STATUS, title, body, null));
  }

  /** UC25, UC28: dựng chi tiết đơn cho Photographer (lab, cuộn, công đoạn, bàn giao, archive). */
  private ServiceOrderDetailResponse toDetailResponse(ServiceOrder order) {
    List<FilmHandoverResponse> handovers = filmHandoverService.getByServiceOrderId(order.getId());
    return toDetailResponse(
        order, handovers, CancelledOrderFilmReturn.isPending(order, handovers));
  }

  /** Như {@link #toDetailResponse(ServiceOrder)} khi đã đọc sẵn bàn giao (không đọc lại). */
  private ServiceOrderDetailResponse toDetailResponse(
      ServiceOrder order, List<FilmHandoverResponse> handovers, boolean filmReturnPending) {
    FilmLabBriefResponse lab =
        filmLabService.getLabBriefs(List.of(order.getFilmLabId())).stream()
            .findFirst()
            .orElse(null);
    OrderPaymentSummaryResponse payment =
        paymentService.getOrderPaymentSummary(order.getId(), "127.0.0.1");
    List<FilmRoll> rolls =
        filmRollRepository.findByServiceOrderIdOrderByRollSequenceAsc(order.getId());
    List<OrderPrintLine> printLines =
        orderPrintLineRepository.findByServiceOrderIdOrderByIdAsc(order.getId());
    PayAtLabCollectionResponse payAtLabCollection =
        order.getPaymentMethod() == PaymentMethod.PAY_AT_LAB
            ? orderPayAtLabPaymentService.getLatestCollection(order.getId())
            : null;
    return serviceOrderMapper.toDetailResponse(
        order,
        lab,
        rolls,
        filmRollContextLoader.loadByRollId(rolls),
        processingStageRecordRepository.findByServiceOrderIdOrderByRecordedAtAscIdAsc(
            order.getId()),
        handovers,
        loadDamagePhotos(rolls),
        archiveRollIds(order, rolls),
        scheduleChangeService.getByServiceOrderId(order.getId()),
        payment,
        filmReturnPending,
        printLineResponses(printLines, rolls),
        OrderPriceCalculator.billablePrintSubtotal(printLines, rolls),
        outstandingVnd(order, payment),
        payAtLabCollection);
  }

  /**
   * BR-18: số Photographer còn phải trả thêm = {@code max(0, final_total_vnd − netPaid)}; {@code
   * null} khi đơn không {@code ONLINE}, chưa chốt giá hoặc đã huỷ. {@code netPaid} lấy từ tóm tắt
   * thanh toán đã đọc (không gọi thêm payment); không có giao dịch nào → 0.
   */
  private static Long outstandingVnd(ServiceOrder order, OrderPaymentSummaryResponse payment) {
    if (order.getPaymentMethod() != PaymentMethod.ONLINE
        || order.getFinalTotalVnd() == null
        || order.getStatus() == ServiceOrderStatus.CANCELLED) {
      return null;
    }
    long netPaid =
        payment == null || payment.netPaidVnd() == null ? 0L : payment.netPaidVnd();
    return Math.max(0L, order.getFinalTotalVnd() - netPaid);
  }

  /** BR-63: dòng in kèm tên khổ (đọc gộp một lần qua masterdata) và cờ {@code billable}. */
  private List<OrderPrintLineResponse> printLineResponses(
      List<OrderPrintLine> printLines, List<FilmRoll> rolls) {
    if (printLines.isEmpty()) {
      return List.of();
    }
    Map<Long, PrintSizeResponse> sizes =
        printSizeService
            .getPrintSizes(
                printLines.stream().map(OrderPrintLine::getPrintSizeId).distinct().toList())
            .stream()
            .collect(Collectors.toMap(PrintSizeResponse::id, Function.identity()));
    return OrderPriceCalculator.printLineResponses(printLines, rolls, sizes, serviceOrderMapper);
  }

  private Map<Long, List<FilmRollDamagePhotoResponse>> loadDamagePhotos(List<FilmRoll> rolls) {
    List<Long> damagedRollIds =
        rolls.stream()
            .filter(roll -> roll.getStatus() == FilmRollStatus.DAMAGED)
            .map(FilmRoll::getId)
            .toList();
    if (damagedRollIds.isEmpty()) {
      return Map.of();
    }
    return filmRollDamagePhotoRepository
        .findByFilmRollIdInOrderByFilmRollIdAscIdAsc(damagedRollIds)
        .stream()
        .collect(
            Collectors.groupingBy(
                FilmRollDamagePhoto::getFilmRollId,
                LinkedHashMap::new,
                Collectors.mapping(
                    photo ->
                        serviceOrderMapper.toDamagePhotoResponse(
                            photo, storageClient.signedUrl(photo.getBlobKey())),
                    Collectors.toList())));
  }

  /**
   * UC28: {@code filmRollId → archiveRollId} của các cuộn {@code RECEIVED} khi đơn đã giao scan;
   * đơn chưa giao scan → rỗng (dòng archive tạo sớm lúc lab gửi link không bị lộ).
   */
  private Map<Long, Long> archiveRollIds(ServiceOrder order, List<FilmRoll> rolls) {
    if (!DigitalFilmArchiveService.SCANS_DELIVERED_STATUSES.contains(order.getStatus())) {
      return Map.of();
    }
    List<Long> receivedIds =
        rolls.stream()
            .filter(roll -> roll.getStatus() == FilmRollStatus.RECEIVED)
            .map(FilmRoll::getId)
            .toList();
    Map<Long, Long> result = new LinkedHashMap<>();
    archiveService
        .getScanStatuses(receivedIds)
        .forEach(
            (filmRollId, status) -> {
              if (status.archiveRollId() != null) {
                result.put(filmRollId, status.archiveRollId());
              }
            });
    return result;
  }

  /**
   * UC71, BR-61: ngày hẹn trả đổi do sự cố máy (domain machine phát {@link
   * PromisedDateChangedEvent}, mỗi đơn bị ảnh hưởng một event).
   *
   * <ul>
   *   <li>Đồng bộ, {@code MANDATORY}: chạy trong transaction tái xếp lịch của domain machine; cập
   *       nhật đơn lỗi thì việc tái xếp lịch cũng rollback. Publish ngoài transaction → {@code
   *       IllegalTransactionStateException}.
   *   <li>Bỏ qua (chỉ ghi log, idempotent): đơn không tồn tại; đơn đã {@code DELIVERED}, {@code
   *       CLOSED}, {@code CANCELLED}; đơn chưa xác nhận ngày hẹn ({@code
   *       ck_service_orders_promised}); ngày hẹn đã bằng ngày mới (event gửi lại).
   *   <li>Còn lại: {@code promised_return_at = newPromisedAt}; báo Photographer ngày cũ, ngày mới
   *       (giờ Việt Nam, CR-04) và, nếu {@code requiresCustomerResponse}, yêu cầu chọn Chờ / Huỷ /
   *       Chuyển lab (UC72).
   *   <li>BR-32: audit {@code ORDER_PROMISED_DATE_CHANGED}. Actor do {@code AuditLogService} lấy
   *       từ {@code SecurityContext} của thread phát event (không có thì System).
   * </ul>
   */
  @EventListener
  @Transactional(propagation = Propagation.MANDATORY)
  public void onPromisedDateChanged(PromisedDateChangedEvent event) {
    Optional<ServiceOrder> found = serviceOrderRepository.findById(event.serviceOrderId());
    if (found.isEmpty()) {
      log.warn(
          "PromisedDateChangedEvent for unknown service order {}, skipping",
          event.serviceOrderId());
      return;
    }
    ServiceOrder order = found.get();
    if (PROMISED_DATE_FINAL_STATUSES.contains(order.getStatus())) {
      log.info(
          "PromisedDateChangedEvent for service order {} in status {}, skipping",
          order.getId(),
          order.getStatus());
      return;
    }
    if (order.getMachineAssignmentConfirmedAt() == null) {
      log.warn(
          "PromisedDateChangedEvent for service order {} without confirmed promised date, skipping",
          order.getId());
      return;
    }
    if (event.newPromisedAt().equals(order.getPromisedReturnAt())) {
      log.info(
          "Service order {} already has promised date {}, skipping",
          order.getId(),
          event.newPromisedAt());
      return;
    }

    Instant previous = order.getPromisedReturnAt();
    order.setPromisedReturnAt(event.newPromisedAt());
    order = serviceOrderRepository.saveAndFlush(order);

    Map<String, Object> auditBefore = new LinkedHashMap<>();
    auditBefore.put("promisedReturnAt", previous == null ? null : previous.toString());
    Map<String, Object> auditAfter = new LinkedHashMap<>();
    auditAfter.put("promisedReturnAt", order.getPromisedReturnAt().toString());
    auditAfter.put("machineIncidentId", event.machineIncidentId());
    auditAfter.put("requiresCustomerResponse", event.requiresCustomerResponse());
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.ORDER_PROMISED_DATE_CHANGED,
            AuditTargetType.SERVICE_ORDER,
            order.getId(),
            null,
            auditBefore,
            auditAfter));
    notifyPhotographerPromisedDateChanged(order, event);
  }

  /**
   * UC30, BR-17 (SPEC-00 §4.5): khi khoản {@code ORDER_PAYMENT} thành công qua VNPay IPN, chuyển
   * đơn {@code AWAITING_PAYMENT -> AWAITING_LAB_CONFIRMATION} trong cùng transaction, gán hạn phản
   * hồi của lab và báo chủ lab. Khoản {@code ORDER_TOP_UP} → {@link #onTopUpSucceeded}.
   */
  @EventListener
  @Transactional(propagation = Propagation.MANDATORY)
  public void onPaymentSucceeded(PaymentSucceededEvent event) {
    if (event.serviceOrderId() == null) {
      return;
    }
    if (event.purpose() == PaymentPurpose.ORDER_TOP_UP) {
      onTopUpSucceeded(event);
      return;
    }
    if (event.purpose() != PaymentPurpose.ORDER_PAYMENT) {
      return;
    }
    Optional<ServiceOrder> found = serviceOrderRepository.findByIdForUpdate(event.serviceOrderId());
    if (found.isEmpty()) {
      log.warn(
          "PaymentSucceededEvent for unknown service order {}, skipping", event.serviceOrderId());
      return;
    }
    ServiceOrder order = found.get();
    if (order.getStatus() != ServiceOrderStatus.AWAITING_PAYMENT) {
      log.warn(
          "PaymentSucceededEvent for service order {} in status {}, skipping state transition",
          order.getId(),
          order.getStatus());
      if (order.getStatus() == ServiceOrderStatus.CANCELLED) {
        auditLogService.recordSuccess(
            new AuditEntry(
                AuditAction.ORDER_FLAGGED_FOR_ADMIN,
                AuditTargetType.SERVICE_ORDER,
                order.getId(),
                "Nhận PaymentSucceededEvent cho đơn dịch vụ đã CANCELLED; cần Admin đối soát hoàn"
                    + " tiền.",
                Map.of("status", order.getStatus().name()),
                Map.of(
                    "reason", "LATE_PAYMENT_ON_CANCELLED_ORDER",
                    "paymentId", event.paymentId(),
                    "amountVnd", event.amountVnd())));
      }
      return;
    }

    Instant now = clock.instant();
    order.setStatus(ServiceOrderStatus.AWAITING_LAB_CONFIRMATION);
    order.setLabResponseDueAt(now.plus(labResponseLimit()));
    order = serviceOrderRepository.saveAndFlush(order);

    Map<String, Object> auditAfter = new LinkedHashMap<>();
    auditAfter.put("status", order.getStatus().name());
    auditAfter.put("paymentId", event.paymentId());
    auditAfter.put("amountVnd", event.amountVnd());
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.ORDER_PAID,
            AuditTargetType.SERVICE_ORDER,
            order.getId(),
            null,
            Map.of("status", ServiceOrderStatus.AWAITING_PAYMENT.name()),
            auditAfter));
    notifyLabOwner(filmLabService.getLabForOrdering(order.getFilmLabId()), order);
  }

  /**
   * UC30, BR-18 (TC-SM05-14): khoản bổ sung {@code ORDER_TOP_UP} thành công qua IPN.
   *
   * <ul>
   *   <li>Khoá đơn ({@code SELECT ... FOR UPDATE}). Không có đơn → log, bỏ qua.
   *   <li>{@code netPaid} đọc bằng {@link PaymentService#netPaidForOrder} trong cùng transaction
   *       IPN: payment vừa {@code SUCCEEDED} là entity đang được quản lý trong cùng persistence
   *       context (đã {@code save} trước khi publish), query đọc danh sách payment trả lại đúng
   *       instance đó (và Hibernate auto-flush trước query) nên khoản vừa trả đã được tính.
   *   <li>{@code AWAITING_TOP_UP} và {@code netPaid ≥ final_total_vnd} → {@code
   *       READY_FOR_HANDOVER}; báo Photographer và chủ lab có thể bàn giao.
   *   <li>{@code AWAITING_MACHINE_ASSIGNMENT} / {@code IN_PROCESSING} (khách trả sớm) hoặc {@code
   *       AWAITING_TOP_UP} chưa đủ → không đổi trạng thái; báo chủ lab. Khi giao scan, đơn hết nợ
   *       đi thẳng {@code READY_FOR_HANDOVER}.
   *   <li>Trạng thái khác (đã huỷ…) → log, bỏ qua.
   *   <li>BR-32: audit {@code ORDER_TOP_UP_PAID} (before/after {@code status}, {@code paymentId},
   *       {@code amountVnd}, {@code netPaidVnd}).
   * </ul>
   */
  private void onTopUpSucceeded(PaymentSucceededEvent event) {
    Optional<ServiceOrder> found = serviceOrderRepository.findByIdForUpdate(event.serviceOrderId());
    if (found.isEmpty()) {
      log.warn(
          "Top-up PaymentSucceededEvent for unknown service order {}, skipping",
          event.serviceOrderId());
      return;
    }
    ServiceOrder order = found.get();
    ServiceOrderStatus before = order.getStatus();
    if (!TOP_UP_PAYABLE_STATUSES.contains(before)) {
      log.info(
          "Top-up PaymentSucceededEvent for service order {} in status {}, skipping",
          order.getId(),
          before);
      return;
    }

    long netPaid = paymentService.netPaidForOrder(order.getId());
    boolean settled = order.getFinalTotalVnd() != null && netPaid >= order.getFinalTotalVnd();
    if (before == ServiceOrderStatus.AWAITING_TOP_UP && settled) {
      order.setStatus(ServiceOrderStatus.READY_FOR_HANDOVER);
      order = serviceOrderRepository.saveAndFlush(order);
    }

    Map<String, Object> auditAfter = new LinkedHashMap<>();
    auditAfter.put("status", order.getStatus().name());
    auditAfter.put("paymentId", event.paymentId());
    auditAfter.put("amountVnd", event.amountVnd());
    auditAfter.put("netPaidVnd", netPaid);
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.ORDER_TOP_UP_PAID,
            AuditTargetType.SERVICE_ORDER,
            order.getId(),
            null,
            Map.of("status", before.name()),
            auditAfter));

    OrderingFilmLabResponse lab = filmLabService.getLabForOrdering(order.getFilmLabId());
    if (order.getStatus() == ServiceOrderStatus.READY_FOR_HANDOVER) {
      eventPublisher.publishEvent(
          new NotificationEvent(
              order.getPhotographerAccountId(),
              NotificationType.ORDER_STATUS,
              "Đã nhận thanh toán bổ sung đơn " + order.getOrderCode(),
              "Đã nhận thanh toán bổ sung. Kết quả đơn "
                  + order.getOrderCode()
                  + " sẵn sàng bàn giao.",
              null));
      eventPublisher.publishEvent(
          new NotificationEvent(
              lab.ownerAccountId(),
              NotificationType.ORDER_STATUS,
              "Đơn " + order.getOrderCode() + " đã thanh toán bổ sung",
              "Khách đã thanh toán bổ sung đơn " + order.getOrderCode() + ", có thể bàn giao.",
              null));
    } else {
      eventPublisher.publishEvent(
          new NotificationEvent(
              lab.ownerAccountId(),
              NotificationType.ORDER_STATUS,
              "Đơn " + order.getOrderCode() + " đã thanh toán bổ sung",
              "Khách đã thanh toán bổ sung đơn " + order.getOrderCode() + ".",
              null));
    }
  }

  /** UC71, UC04: báo Photographer ngày hẹn trả mới (gửi sau khi commit). */
  private void notifyPhotographerPromisedDateChanged(
      ServiceOrder order, PromisedDateChangedEvent event) {
    String body =
        "Do sự cố máy tại lab, ngày hẹn trả của đơn "
            + order.getOrderCode()
            + " đổi từ "
            + NOTIFICATION_TIME.format(event.oldPromisedAt().atZone(VIETNAM_ZONE))
            + " sang "
            + NOTIFICATION_TIME.format(event.newPromisedAt().atZone(VIETNAM_ZONE))
            + ".";
    if (event.requiresCustomerResponse()) {
      body +=
          " Ngày mới muộn hơn cam kết của dịch vụ. Vui lòng chọn Chờ, Huỷ đơn hoặc Chuyển lab"
              + " trong mục đơn hàng.";
    }
    eventPublisher.publishEvent(
        new NotificationEvent(
            order.getPhotographerAccountId(),
            NotificationType.ORDER_STATUS,
            "Đơn " + order.getOrderCode() + " đổi ngày hẹn trả",
            body,
            null));
  }

  /** UC22: báo chủ lab có đơn mới cần nhận / từ chối (gửi sau khi transaction commit). */
  private void notifyLabOwner(OrderingFilmLabResponse lab, ServiceOrder order) {
    eventPublisher.publishEvent(
        new NotificationEvent(
            lab.ownerAccountId(),
            NotificationType.ORDER_STATUS,
            "Đơn mới " + order.getOrderCode(),
            "Film Lab "
                + lab.labName()
                + " có đơn dịch vụ mới "
                + order.getOrderCode()
                + ". Vui lòng nhận hoặc từ chối đơn trước "
                + NOTIFICATION_TIME.format(order.getLabResponseDueAt().atZone(VIETNAM_ZONE))
                + ".",
            null));
  }

  private Duration labResponseLimit() {
    return Duration.ofHours(
        systemParameterService.getInteger(SystemParameterKey.LAB_RESPONSE_LIMIT_HOURS));
  }

  /** {@code SO} + {@code yyMMdd} + 6 ký tự base-32 ngẫu nhiên; thử lại nếu trùng. */
  private String generateOrderCode(Instant now) {
    String datePart = ORDER_CODE_DATE.format(now.atZone(VIETNAM_ZONE));
    for (int attempt = 0; attempt < ORDER_CODE_ATTEMPTS; attempt++) {
      StringBuilder code = new StringBuilder(ORDER_CODE_PREFIX).append(datePart);
      for (int i = 0; i < ORDER_CODE_RANDOM_LENGTH; i++) {
        code.append(BASE32[random.nextInt(BASE32.length)]);
      }
      String candidate = code.toString();
      if (!serviceOrderRepository.existsByOrderCode(candidate)) {
        return candidate;
      }
    }
    throw new IllegalStateException("Không sinh được mã đơn duy nhất sau nhiều lần thử.");
  }

  private ServiceOrderResponse toResponse(ServiceOrder order, String clientIp) {
    Object payment =
        order.getPaymentMethod() == PaymentMethod.ONLINE
                && order.getStatus() == ServiceOrderStatus.AWAITING_PAYMENT
            ? paymentService.createOrderPayment(
                order.getId(),
                order.getPhotographerAccountId(),
                order.getEstimatedTotalVnd(),
                clientIp)
            : paymentService.getOrderPaymentSummary(order.getId(), clientIp);
    List<FilmRoll> rolls =
        filmRollRepository.findByServiceOrderIdOrderByRollSequenceAsc(order.getId());
    return serviceOrderMapper.toResponse(
        order, rolls, filmRollContextLoader.loadByRollId(rolls), payment);
  }

  private static String blankToNull(String value) {
    if (value == null) {
      return null;
    }
    String stripped = value.strip();
    return stripped.isEmpty() ? null : stripped;
  }

  private static BusinessException notSupported(String field, String message) {
    return rollError(ErrorCode.ORDER_OPTION_NOT_SUPPORTED, field, message);
  }

  private static BusinessException rollError(ErrorCode errorCode, String field, String message) {
    return new BusinessException(
        errorCode, message, Map.of(ERRORS, List.of(new FieldViolation(field, message))));
  }

  private static BusinessException fieldError(String field, String message) {
    return rollError(ErrorCode.VALIDATION_ERROR, field, message);
  }

  /** Một cuộn đã kiểm rule và tính giá. */
  private record PricedRoll(
      int sequence,
      FilmRollRequest request,
      ServicePackageResponse servicePackage,
      ServicePackageScanOptionResponse scanOption,
      short pushPullStops,
      long unitPriceVnd,
      long scanOptionPriceVnd,
      long pushPullSurchargeVnd,
      long expressSurchargeVnd) {

    /** Giá trị dịch vụ của cuộn, chưa gồm phụ phí Express (BR-63). */
    long rollPriceVnd() {
      return unitPriceVnd + scanOptionPriceVnd + pushPullSurchargeVnd;
    }
  }

  /** BR-63: một dòng in đã kiểm rule và tính giá. */
  private record PricedPrintLine(
      PrintSizeResponse size, short quantity, Short rollSequence, long unitPriceVnd) {

    long amountVnd() {
      return quantity * unitPriceVnd;
    }
  }

  /**
   * Giá cả đơn. Giai đoạn này phí giao phim luôn 0. {@code subtotalVnd} là tiền
   * cuộn; {@code printSubtotalVnd} là tiền in (BR-63).
   */
  private record Pricing(
      OrderingFilmLabResponse lab,
      List<PricedRoll> rolls,
      long subtotalVnd,
      Instant expectedReturnAt,
      List<PricedPrintLine> printLines,
      long printSubtotalVnd) {

    /** BR-63: tổng phụ phí Express các cuộn; dòng in không chịu phụ phí. */
    long expressSurchargeVnd() {
      return rolls.stream().mapToLong(PricedRoll::expressSurchargeVnd).sum();
    }

    long deliveryFeeVnd() {
      return 0;
    }

    long estimatedTotalVnd() {
      return subtotalVnd + printSubtotalVnd + expressSurchargeVnd() + deliveryFeeVnd();
    }
  }

  /** BR-38: kết quả kiểm điều kiện huỷ và số tiền (xem {@link CancellationQuoteResponse}). */
  private record CancellationTerms(
      boolean cancellable,
      String reasonIfNot,
      long netPaidVnd,
      double feeRatePercent,
      long feeVnd,
      long refundVnd,
      boolean filmReturnRequired) {}

  /** UC21: danh sách vận đơn của đơn dịch vụ thuộc Photographer. */
  @Override
  @Transactional(readOnly = true)
  public List<ShipmentResponse> getMyOrderShipments(Long photographerAccountId, Long orderId) {
    serviceOrderRepository
        .findByIdAndPhotographerAccountId(orderId, photographerAccountId)
        .orElseThrow(
            () ->
                new BusinessException(
                    ErrorCode.ORDER_NOT_FOUND, "Không tìm thấy đơn dịch vụ."));
    return shipmentService.getShipmentsForOrder(orderId);
  }

  private record ActiveMasterdata(
      Set<Long> serviceTypeIds,
      Set<Long> filmProcessIds,
      Set<Long> filmFormatIds,
      Set<Long> filmStockIds) {}
}
