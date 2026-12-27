package com.fa26se088.filmlink.service.marketplace.impl;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.client.storage.StoragePurpose;
import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.lab.response.OrderingFilmLabResponse;
import com.fa26se088.filmlink.dto.marketplace.request.CancelConsignmentRequest;
import com.fa26se088.filmlink.dto.marketplace.request.CreateConsignmentPurchaseRequest;
import com.fa26se088.filmlink.dto.marketplace.request.RecordConsignmentHandoverRequest;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentHandoverResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentItemResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentSaleResponse;
import com.fa26se088.filmlink.dto.payment.CompletedSaleCommission;
import com.fa26se088.filmlink.dto.payment.response.PaymentLink;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.lab.FilmLab;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentHandover;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentHandoverPhoto;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentItem;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentLabSettings;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentListing;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentPriceAgreement;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentSale;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentClosingReason;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentHandoverMethod;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentItemStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentListingStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentPaymentMethod;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentReturnRequestStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentSaleCancellationReason;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentSaleStatus;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.entity.payment.enums.PaymentPurpose;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.marketplace.ConsignmentMapper;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentHandoverPhotoRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentHandoverRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentItemRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentLabSettingsRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentListingRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentPriceAgreementRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentReturnRequestRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentSaleRepository;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.marketplace.ConsignmentSaleService;
import com.fa26se088.filmlink.service.marketplace.event.ConsignmentSaleCompletedEvent;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import com.fa26se088.filmlink.service.payment.CommissionService;
import com.fa26se088.filmlink.service.payment.PaymentService;
import com.fa26se088.filmlink.service.payment.PayoutService;
import com.fa26se088.filmlink.service.payment.event.PaymentSucceededEvent;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

/** Thực thi mua thiết bị ký gửi, bàn giao bằng chứng và phân chia doanh thu (F-22, UC62–UC64). */
@Slf4j
@Service
public class ConsignmentSaleServiceImpl implements ConsignmentSaleService {

  private static final BigDecimal DEFAULT_CONSIGNMENT_FEE_RATE = new BigDecimal("10.00");
  private static final BigDecimal DEFAULT_CONSIGNMENT_COMMISSION_RATE = new BigDecimal("5.00");
  private static final int DEFAULT_PAYMENT_TTL_MINUTES = 15;
  private static final int DEFAULT_RETURN_WINDOW_DAYS = 7;
  private static final int MAX_HANDOVER_PHOTOS = 10;
  private static final int MAX_EXPIRED_LOCKS_PER_LISTING_24H = 2;
  private static final Duration ANTI_HOARDING_WINDOW = Duration.ofHours(24);

  private static final SecureRandom RANDOM = new SecureRandom();
  private static final String CODE_ALPHABET = "0123456789ABCDEFGHJKLMNPQRSTUVWXYZ";

  private final ConsignmentListingRepository listingRepository;
  private final ConsignmentItemRepository itemRepository;
  private final ConsignmentPriceAgreementRepository priceAgreementRepository;
  private final ConsignmentLabSettingsRepository settingsRepository;
  private final ConsignmentSaleRepository saleRepository;
  private final ConsignmentReturnRequestRepository returnRequestRepository;
  private final ConsignmentHandoverRepository handoverRepository;
  private final ConsignmentHandoverPhotoRepository handoverPhotoRepository;
  private final ConsignmentMapper consignmentMapper;
  private final PaymentService paymentService;
  private final CommissionService commissionService;
  private final PayoutService payoutService;
  private final FilmLabService filmLabService;
  private final LabAccessService labAccessService;
  private final SystemParameterService systemParameterService;
  private final StorageClient storageClient;
  private final AuditLogService auditLogService;
  private final ApplicationEventPublisher eventPublisher;
  private final Clock clock;
  private final NamedParameterJdbcTemplate jdbcTemplate;
  private final TransactionTemplate requiresNewTx;

  @Autowired
  public ConsignmentSaleServiceImpl(
      ConsignmentListingRepository listingRepository,
      ConsignmentItemRepository itemRepository,
      ConsignmentPriceAgreementRepository priceAgreementRepository,
      ConsignmentLabSettingsRepository settingsRepository,
      ConsignmentSaleRepository saleRepository,
      ConsignmentReturnRequestRepository returnRequestRepository,
      ConsignmentHandoverRepository handoverRepository,
      ConsignmentHandoverPhotoRepository handoverPhotoRepository,
      ConsignmentMapper consignmentMapper,
      PaymentService paymentService,
      CommissionService commissionService,
      PayoutService payoutService,
      FilmLabService filmLabService,
      LabAccessService labAccessService,
      SystemParameterService systemParameterService,
      StorageClient storageClient,
      AuditLogService auditLogService,
      ApplicationEventPublisher eventPublisher,
      Clock clock,
      NamedParameterJdbcTemplate jdbcTemplate,
      PlatformTransactionManager transactionManager) {
    this.listingRepository = listingRepository;
    this.itemRepository = itemRepository;
    this.priceAgreementRepository = priceAgreementRepository;
    this.settingsRepository = settingsRepository;
    this.saleRepository = saleRepository;
    this.returnRequestRepository = returnRequestRepository;
    this.handoverRepository = handoverRepository;
    this.handoverPhotoRepository = handoverPhotoRepository;
    this.consignmentMapper = consignmentMapper;
    this.paymentService = paymentService;
    this.commissionService = commissionService;
    this.payoutService = payoutService;
    this.filmLabService = filmLabService;
    this.labAccessService = labAccessService;
    this.systemParameterService = systemParameterService;
    this.storageClient = storageClient;
    this.auditLogService = auditLogService;
    this.eventPublisher = eventPublisher;
    this.clock = clock;
    this.jdbcTemplate = jdbcTemplate;
    if (transactionManager != null) {
      TransactionTemplate template = new TransactionTemplate(transactionManager);
      template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
      this.requiresNewTx = template;
    } else {
      this.requiresNewTx = null;
    }
  }

  public ConsignmentSaleServiceImpl(
      ConsignmentListingRepository listingRepository,
      ConsignmentItemRepository itemRepository,
      ConsignmentLabSettingsRepository settingsRepository,
      ConsignmentSaleRepository saleRepository,
      ConsignmentHandoverRepository handoverRepository,
      ConsignmentHandoverPhotoRepository handoverPhotoRepository,
      ConsignmentMapper consignmentMapper,
      PaymentService paymentService,
      CommissionService commissionService,
      PayoutService payoutService,
      FilmLabService filmLabService,
      LabAccessService labAccessService,
      SystemParameterService systemParameterService,
      StorageClient storageClient,
      AuditLogService auditLogService,
      ApplicationEventPublisher eventPublisher,
      Clock clock,
      NamedParameterJdbcTemplate jdbcTemplate,
      PlatformTransactionManager transactionManager) {
    this(
        listingRepository,
        itemRepository,
        settingsRepository,
        saleRepository,
        null,
        handoverRepository,
        handoverPhotoRepository,
        consignmentMapper,
        paymentService,
        commissionService,
        payoutService,
        filmLabService,
        labAccessService,
        systemParameterService,
        storageClient,
        auditLogService,
        eventPublisher,
        clock,
        jdbcTemplate,
        transactionManager);
  }

  public ConsignmentSaleServiceImpl(
      ConsignmentListingRepository listingRepository,
      ConsignmentItemRepository itemRepository,
      ConsignmentLabSettingsRepository settingsRepository,
      ConsignmentSaleRepository saleRepository,
      ConsignmentReturnRequestRepository returnRequestRepository,
      ConsignmentHandoverRepository handoverRepository,
      ConsignmentHandoverPhotoRepository handoverPhotoRepository,
      ConsignmentMapper consignmentMapper,
      PaymentService paymentService,
      CommissionService commissionService,
      PayoutService payoutService,
      FilmLabService filmLabService,
      LabAccessService labAccessService,
      SystemParameterService systemParameterService,
      StorageClient storageClient,
      AuditLogService auditLogService,
      ApplicationEventPublisher eventPublisher,
      Clock clock) {
    this(
        listingRepository,
        itemRepository,
        settingsRepository,
        saleRepository,
        returnRequestRepository,
        handoverRepository,
        handoverPhotoRepository,
        consignmentMapper,
        paymentService,
        commissionService,
        payoutService,
        filmLabService,
        labAccessService,
        systemParameterService,
        storageClient,
        auditLogService,
        eventPublisher,
        clock,
        null,
        null);
  }

  public ConsignmentSaleServiceImpl(
      ConsignmentListingRepository listingRepository,
      ConsignmentItemRepository itemRepository,
      ConsignmentLabSettingsRepository settingsRepository,
      ConsignmentSaleRepository saleRepository,
      ConsignmentReturnRequestRepository returnRequestRepository,
      ConsignmentHandoverRepository handoverRepository,
      ConsignmentHandoverPhotoRepository handoverPhotoRepository,
      ConsignmentMapper consignmentMapper,
      PaymentService paymentService,
      CommissionService commissionService,
      PayoutService payoutService,
      FilmLabService filmLabService,
      LabAccessService labAccessService,
      SystemParameterService systemParameterService,
      StorageClient storageClient,
      AuditLogService auditLogService,
      ApplicationEventPublisher eventPublisher,
      Clock clock) {
    this(
        listingRepository,
        itemRepository,
        null,
        settingsRepository,
        saleRepository,
        returnRequestRepository,
        handoverRepository,
        handoverPhotoRepository,
        consignmentMapper,
        paymentService,
        commissionService,
        payoutService,
        filmLabService,
        labAccessService,
        systemParameterService,
        storageClient,
        auditLogService,
        eventPublisher,
        clock);
  }

  public ConsignmentSaleServiceImpl(
      ConsignmentListingRepository listingRepository,
      ConsignmentItemRepository itemRepository,
      ConsignmentLabSettingsRepository settingsRepository,
      ConsignmentSaleRepository saleRepository,
      ConsignmentHandoverRepository handoverRepository,
      ConsignmentHandoverPhotoRepository handoverPhotoRepository,
      ConsignmentMapper consignmentMapper,
      PaymentService paymentService,
      CommissionService commissionService,
      PayoutService payoutService,
      FilmLabService filmLabService,
      LabAccessService labAccessService,
      SystemParameterService systemParameterService,
      StorageClient storageClient,
      AuditLogService auditLogService,
      ApplicationEventPublisher eventPublisher,
      Clock clock) {
    this(
        listingRepository,
        itemRepository,
        null,
        settingsRepository,
        saleRepository,
        null,
        handoverRepository,
        handoverPhotoRepository,
        consignmentMapper,
        paymentService,
        commissionService,
        payoutService,
        filmLabService,
        labAccessService,
        systemParameterService,
        storageClient,
        auditLogService,
        eventPublisher,
        clock);
  }

  /**
   * UC62, UH-46, BR-54: khoá dòng tin đăng bằng {@code PESSIMISTIC_WRITE}, chuyển {@code ON_SALE ->
   * LOCKED}, tạo bản ghi {@code ConsignmentSale(AWAITING_PAYMENT)} kèm snapshot tỷ lệ chia tiền và
   * trả về link thanh toán VNPay.
   */
  @Override
  @Transactional
  public ConsignmentSaleResponse createPurchase(
      Long listingId,
      CreateConsignmentPurchaseRequest request,
      String clientIp,
      AuthenticatedAccount buyerAccount) {
    if (request.paymentMethod() == ConsignmentPaymentMethod.PAY_AT_LAB
        && request.handoverMethod() == ConsignmentHandoverMethod.DELIVERY) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          "Thanh toán tại Lab (PAY_AT_LAB) chỉ áp dụng khi nhận thiết bị tại Lab (PICKUP_AT_LAB).");
    }
    if (request.handoverMethod() != ConsignmentHandoverMethod.PICKUP_AT_LAB) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          "Giai đoạn hiện tại chỉ hỗ trợ nhận thiết bị tại Lab (PICKUP_AT_LAB).");
    }

    Optional<ConsignmentSale> idempotent =
        saleRepository.findByBuyerAccountIdAndIdempotencyKey(
            buyerAccount.id(), request.idempotencyKey());
    if (idempotent.isPresent()) {
      return buildExistingSaleResponse(idempotent.get(), clientIp, request.returnUrl());
    }

    ConsignmentListing listing =
        listingRepository
            .findByIdForUpdate(listingId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_LISTING_NOT_FOUND,
                        "Không tìm thấy tin đăng ký gửi."));
    if (listing.getStatus() != ConsignmentListingStatus.ON_SALE) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_LISTING_UNAVAILABLE,
          "Tin đăng ký gửi hiện không còn ở trạng thái mở bán (ON_SALE).");
    }
    final Instant now = clock.instant();
    if (listing.getExpiresAt() != null && !listing.getExpiresAt().isAfter(now)) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_LISTING_UNAVAILABLE,
          "Tin đăng ký gửi đã hết thời hạn ký gửi, không thể đặt mua.");
    }
    if (!listing.isPickupAtLab()) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, "Tin đăng này không hỗ trợ nhận thiết bị trực tiếp tại Lab.");
    }

    // AUD-07: chống giữ hàng lặp lại — tối đa 2 lần hết hạn thanh toán trong 24 giờ trên cùng tin
    long recentExpiredLocks =
        saleRepository
            .countByBuyerAccountIdAndConsignmentListingIdAndStatusAndCancellationReasonAndCancelledAtAfter(
                buyerAccount.id(),
                listing.getId(),
                ConsignmentSaleStatus.CANCELLED,
                ConsignmentSaleCancellationReason.PAYMENT_EXPIRED,
                now.minus(ANTI_HOARDING_WINDOW));
    if (recentExpiredLocks >= MAX_EXPIRED_LOCKS_PER_LISTING_24H) {
      throw new BusinessException(
          ErrorCode.RATE_LIMIT_EXCEEDED,
          "Bạn đã để hết hạn thanh toán cho sản phẩm này quá "
              + MAX_EXPIRED_LOCKS_PER_LISTING_24H
              + " lần trong 24 giờ. Vui lòng thử lại sau.");
    }

    ConsignmentItem item =
        itemRepository
            .findByIdWithBooking(listing.getConsignmentItemId())
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_ITEM_NOT_FOUND, "Không tìm thấy thiết bị ký gửi."));
    if (Objects.equals(item.getBooking().getSellerAccountId(), buyerAccount.id())) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_SELF_PURCHASE_FORBIDDEN,
          "Người bán không thể tự đặt mua thiết bị ký gửi của chính mình.");
    }

    final int ttlMinutes =
        intParam(SystemParameterKey.PAYMENT_LINK_TTL_MINUTES, DEFAULT_PAYMENT_TTL_MINUTES);

    BigDecimal feeRate = resolveConsignmentFeeRate(listing.getFilmLabId());
    BigDecimal commRate = resolveCommissionRate();
    if (feeRate.add(commRate).compareTo(BigDecimal.valueOf(100)) >= 0) {
      throw new BusinessException(
          ErrorCode.BUSINESS_RULE_VIOLATION,
          "Tổng tỷ lệ phí ký gửi và hoa hồng nền tảng phải nhỏ hơn 100% (BR-54, BR-55).");
    }
    long itemPrice = listing.getPriceVnd();
    long feeVnd = percentOf(itemPrice, feeRate);
    long commVnd = percentOf(itemPrice, commRate);
    final long sellerPayoutVnd = itemPrice - feeVnd - commVnd;

    listing.setStatus(ConsignmentListingStatus.LOCKED);
    listingRepository.save(listing);

    boolean isOnline = request.paymentMethod() == ConsignmentPaymentMethod.ONLINE;

    ConsignmentSale sale = new ConsignmentSale();
    sale.setSaleCode(generateUniqueSaleCode());
    sale.setIdempotencyKey(request.idempotencyKey());
    sale.setConsignmentListingId(listing.getId());
    sale.setFilmLabId(listing.getFilmLabId());
    sale.setBuyerAccountId(buyerAccount.id());
    sale.setPaymentMethod(request.paymentMethod());
    sale.setHandoverMethod(ConsignmentHandoverMethod.PICKUP_AT_LAB);
    sale.setStatus(
        isOnline ? ConsignmentSaleStatus.AWAITING_PAYMENT : ConsignmentSaleStatus.AWAITING_HANDOVER);
    sale.setItemPriceVnd(itemPrice);
    sale.setShippingFeeVnd(0L);
    sale.setTotalVnd(itemPrice);
    sale.setPaymentDueAt(isOnline ? now.plus(Duration.ofMinutes(ttlMinutes)) : null);
    sale.setConsignmentFeeRate(feeRate);
    sale.setConsignmentFeeVnd(feeVnd);
    sale.setCommissionRate(commRate);
    sale.setCommissionVnd(commVnd);
    sale.setSellerPayoutVnd(sellerPayoutVnd);

    ConsignmentSale savedSale = saleRepository.save(sale);
    PaymentLink link =
        isOnline
            ? createSaleLink(
                savedSale.getId(),
                buyerAccount.id(),
                savedSale.getTotalVnd(),
                clientIp,
                request.returnUrl())
            : null;

    if (!isOnline) {
      OrderingFilmLabResponse lab = filmLabService.getLabForOrdering(savedSale.getFilmLabId());
      eventPublisher.publishEvent(
          new NotificationEvent(
              lab.ownerAccountId(),
              NotificationType.MARKETPLACE,
              "Đơn ký gửi " + savedSale.getSaleCode() + " chờ bàn giao tại Lab",
              "Người mua đã đặt mua thiết bị với hình thức thanh toán tại Lab (PAY_AT_LAB).",
              null));
      eventPublisher.publishEvent(
          new NotificationEvent(
              item.getBooking().getSellerAccountId(),
              NotificationType.MARKETPLACE,
              "Thiết bị " + item.getItemName() + " đã có người đặt mua",
              "Đơn mua " + savedSale.getSaleCode() + " (PAY_AT_LAB) đang chờ bàn giao tại Lab.",
              null));
    }

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.CONSIGNMENT_SALE_CREATED,
            AuditTargetType.CONSIGNMENT_SALE,
            savedSale.getId(),
            "Người mua #"
                + buyerAccount.id()
                + " đặt mua tin ký gửi #"
                + listing.getId()
                + " mã "
                + savedSale.getSaleCode(),
            Map.of("listingStatus", ConsignmentListingStatus.ON_SALE.name()),
            Map.of(
                "saleStatus", savedSale.getStatus().name(),
                "listingStatus", listing.getStatus().name(),
                "totalVnd", savedSale.getTotalVnd())));

    return consignmentMapper.toSaleResponse(savedSale, listing, item, link, null);
  }

  /**
   * UC30, UC62: chạy đồng bộ trong cùng transaction với VNPay IPN ({@code MANDATORY}); khi khoản
   * {@code SALE_PAYMENT} thành công, chuyển giao dịch sang {@code AWAITING_HANDOVER}.
   */
  @EventListener
  @Transactional(propagation = Propagation.MANDATORY)
  public void onPaymentSucceeded(PaymentSucceededEvent event) {
    if (event.purpose() != PaymentPurpose.SALE_PAYMENT || event.consignmentSaleId() == null) {
      return;
    }

    ConsignmentSale sale =
        saleRepository
            .findByIdForUpdate(event.consignmentSaleId())
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_SALE_NOT_FOUND,
                        "Không tìm thấy giao dịch mua ký gửi."));
    if (sale.getStatus() != ConsignmentSaleStatus.AWAITING_PAYMENT) {
      return;
    }

    sale.setStatus(ConsignmentSaleStatus.AWAITING_HANDOVER);
    ConsignmentSale saved = saleRepository.save(sale);

    ConsignmentListing listing =
        listingRepository
            .findById(saved.getConsignmentListingId())
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_LISTING_NOT_FOUND,
                        "Không tìm thấy tin đăng ký gửi."));
    ConsignmentItem item =
        itemRepository
            .findByIdWithBooking(listing.getConsignmentItemId())
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_ITEM_NOT_FOUND, "Không tìm thấy thiết bị ký gửi."));

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.CONSIGNMENT_SALE_PAID,
            AuditTargetType.CONSIGNMENT_SALE,
            saved.getId(),
            "Thanh toán thành công cho giao dịch ký gửi " + saved.getSaleCode(),
            Map.of("status", ConsignmentSaleStatus.AWAITING_PAYMENT.name()),
            Map.of("status", saved.getStatus().name())));

    OrderingFilmLabResponse lab = filmLabService.getLabForOrdering(saved.getFilmLabId());
    eventPublisher.publishEvent(
        new NotificationEvent(
            lab.ownerAccountId(),
            NotificationType.MARKETPLACE,
            "Đơn ký gửi " + saved.getSaleCode() + " đã thanh toán",
            "Người mua đã thanh toán trực tuyến; thiết bị sẵn sàng bàn giao tại quầy.",
            null));
    eventPublisher.publishEvent(
        new NotificationEvent(
            item.getBooking().getSellerAccountId(),
            NotificationType.MARKETPLACE,
            "Thiết bị " + item.getItemName() + " đã có người mua thanh toán",
            "Đơn mua " + saved.getSaleCode() + " đang chờ bàn giao cho người mua tại Lab.",
            null));
  }

  /**
   * UC63, UC64, BR-54, BR-55: bàn giao thiết bị tại quầy Lab kèm tối thiểu 1 ảnh bằng chứng;
   * chuyển giao dịch sang {@code COMPLETED}, tin đăng & thiết bị sang {@code SOLD}, và ghi nhận
   * {@code Commission(kind = SALE)}.
   */
  @Override
  @Transactional
  public ConsignmentSaleResponse recordHandover(
      Long saleId,
      RecordConsignmentHandoverRequest request,
      List<MultipartFile> photos,
      AuthenticatedAccount ownerAccount) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccount.id());
    ConsignmentSale sale =
        saleRepository
            .findByIdForUpdate(saleId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_SALE_NOT_FOUND,
                        "Không tìm thấy giao dịch mua ký gửi."));
    if (!Objects.equals(sale.getFilmLabId(), lab.getId())) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_SALE_NOT_FOUND, "Không tìm thấy giao dịch mua ký gửi.");
    }
    if (sale.getStatus() != ConsignmentSaleStatus.AWAITING_HANDOVER) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Chỉ được bàn giao cho giao dịch đang ở trạng thái AWAITING_HANDOVER.");
    }

    if (request != null
        && request.saleCode() != null
        && !request.saleCode().isBlank()
        && !sale.getSaleCode().equalsIgnoreCase(request.saleCode().strip())) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, "Mã nhận hàng (saleCode) không khớp với giao dịch.");
    }

    List<MultipartFile> nonEmptyPhotos =
        photos == null
            ? List.of()
            : photos.stream().filter(f -> f != null && !f.isEmpty()).toList();
    if (nonEmptyPhotos.isEmpty() || nonEmptyPhotos.size() > MAX_HANDOVER_PHOTOS) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          "Bàn giao thiết bị ký gửi bắt buộc đính kèm từ 1 đến 10 ảnh bằng chứng.");
    }

    ConsignmentListing listing =
        listingRepository
            .findByIdForUpdate(sale.getConsignmentListingId())
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_LISTING_NOT_FOUND,
                        "Không tìm thấy tin đăng ký gửi."));
    final ConsignmentItem item =
        itemRepository
            .findByIdWithBooking(listing.getConsignmentItemId())
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_ITEM_NOT_FOUND, "Không tìm thấy thiết bị ký gửi."));

    Instant now = clock.instant();
    int returnDays =
        intParam(SystemParameterKey.CONSIGNMENT_RETURN_WINDOW_DAYS, DEFAULT_RETURN_WINDOW_DAYS);
    final Instant returnWindowEndsAt = now.plus(Duration.ofDays(returnDays));

    ConsignmentHandover handover = new ConsignmentHandover();
    handover.setConsignmentSaleId(sale.getId());
    handover.setHandoverMethod(ConsignmentHandoverMethod.PICKUP_AT_LAB);
    handover.setRecipientCodeVerified(true);
    if (sale.getPaymentMethod() == ConsignmentPaymentMethod.PAY_AT_LAB) {
      handover.setAmountCollectedVnd(sale.getTotalVnd());
    }
    handover.setNote(request != null ? blankToNull(request.note()) : null);
    handover.setPerformedByAccountId(ownerAccount.id());
    handover.setOccurredAt(now);
    ConsignmentHandover savedHandover = handoverRepository.save(handover);

    final List<ConsignmentHandoverPhoto> savedPhotos =
        uploadHandoverPhotos(savedHandover.getId(), nonEmptyPhotos, now);

    if (sale.getPaymentMethod() == ConsignmentPaymentMethod.PAY_AT_LAB) {
      paymentService.recordSalePayAtLabCollection(
          sale.getId(), sale.getTotalVnd(), sale.getBuyerAccountId(), ownerAccount.id());
    }

    sale.setStatus(ConsignmentSaleStatus.COMPLETED);
    sale.setHandedOverAt(now);
    sale.setReturnWindowEndsAt(returnWindowEndsAt);
    final ConsignmentSale savedSale = saleRepository.save(sale);

    listing.setStatus(ConsignmentListingStatus.SOLD);
    listingRepository.save(listing);

    item.setStatus(ConsignmentItemStatus.SOLD);
    itemRepository.save(item);

    commissionService.recordForCompletedSale(
        new CompletedSaleCommission(
            savedSale.getId(),
            savedSale.getFilmLabId(),
            savedSale.getItemPriceVnd(),
            savedSale.getCommissionRate(),
            savedSale.getCommissionVnd(),
            returnWindowEndsAt,
            savedSale.getPaymentMethod().name()));

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.CONSIGNMENT_SALE_COMPLETED,
            AuditTargetType.CONSIGNMENT_SALE,
            savedSale.getId(),
            "Bàn giao hoàn tất giao dịch ký gửi " + savedSale.getSaleCode(),
            Map.of("status", ConsignmentSaleStatus.AWAITING_HANDOVER.name()),
            Map.of(
                "status", savedSale.getStatus().name(),
                "consignmentFeeVnd", savedSale.getConsignmentFeeVnd(),
                "commissionVnd", savedSale.getCommissionVnd(),
                "sellerPayoutVnd", savedSale.getSellerPayoutVnd())));

    eventPublisher.publishEvent(
        new ConsignmentSaleCompletedEvent(
            savedSale.getId(), item.getId(), savedSale.getItemPriceVnd(), now));

    eventPublisher.publishEvent(
        new NotificationEvent(
            item.getBooking().getSellerAccountId(),
            NotificationType.MARKETPLACE,
            "Đã bàn giao thiết bị " + item.getItemName(),
            "Người mua đã nhận thiết bị; khoản thanh toán "
                + savedSale.getSellerPayoutVnd()
                + " VND sẽ được giải ngân sau thời hạn đổi trả.",
            null));

    ConsignmentHandoverResponse handoverDto =
        consignmentMapper.toHandoverResponse(savedHandover, savedPhotos);
    return consignmentMapper.toSaleResponse(savedSale, listing, item, null, handoverDto);
  }

  @Override
  @Transactional
  public int generateDueSellerPayouts() {
    Instant now = clock.instant();
    List<ConsignmentSale> dueSales =
        saleRepository.findByStatusAndReturnWindowEndsAtLessThanEqualOrderByIdAsc(
            ConsignmentSaleStatus.COMPLETED, now);
    int created = 0;
    List<ConsignmentReturnRequestStatus> blockingReturnStatuses =
        List.of(
            ConsignmentReturnRequestStatus.PENDING,
            ConsignmentReturnRequestStatus.ESCALATED,
            ConsignmentReturnRequestStatus.ACCEPTED,
            ConsignmentReturnRequestStatus.COMPLETED);
    for (ConsignmentSale sale : dueSales) {
      if (returnRequestRepository != null
          && returnRequestRepository.existsByConsignmentSaleIdAndStatusIn(
              sale.getId(), blockingReturnStatuses)) {
        continue;
      }
      Optional<ConsignmentListing> listing =
          listingRepository.findById(sale.getConsignmentListingId());
      if (listing.isEmpty()) {
        continue;
      }
      Optional<ConsignmentItem> item =
          itemRepository.findByIdWithBooking(listing.get().getConsignmentItemId());
      if (item.isEmpty()) {
        continue;
      }
      Long sellerAccountId = item.get().getBooking().getSellerAccountId();
      if (payoutService.createSellerPayoutIfAbsent(
          sellerAccountId, sale.getId(), sale.getSellerPayoutVnd())) {
        created++;
      }
      // BR-54: với giao dịch ONLINE, sàn đang giữ toàn bộ tiền nên giải ngân thêm phí ký gửi (10%) cho Lab.
      if (sale.getPaymentMethod() == ConsignmentPaymentMethod.ONLINE
          && sale.getConsignmentFeeVnd() != null
          && sale.getConsignmentFeeVnd() > 0) {
        payoutService.createLabConsignmentFeePayoutIfAbsent(
            sale.getFilmLabId(), sale.getId(), sale.getConsignmentFeeVnd());
      }
    }
    log.info(
        "[ConsignmentSaleService] Quét {} giao dịch đủ hạn đổi trả, tạo {} đợt payout người bán.",
        dueSales.size(),
        created);
    return created;
  }

  @Override
  public int expireUnpaidSales() {
    Instant now = clock.instant();
    List<Long> overdueIds =
        saleRepository.findOverdueIds(ConsignmentSaleStatus.AWAITING_PAYMENT, now);
    int expiredCount = 0;
    for (Long saleId : overdueIds) {
      try {
        boolean expired = executeInRequiresNew(() -> expireSingleUnpaidSale(saleId, now));
        if (expired) {
          expiredCount++;
        }
      } catch (RuntimeException ex) {
        log.error(
            "[ConsignmentSaleService] Lỗi khi hết hạn giao dịch ký gửi saleId={}, bỏ qua để tiếp"
                + " tục batch: {}",
            saleId,
            ex.getMessage());
      }
    }
    log.info(
        "[ConsignmentSaleService] Hết hạn thanh toán {}/{} giao dịch ký gửi.",
        expiredCount,
        overdueIds.size());
    return expiredCount;
  }

  private boolean expireSingleUnpaidSale(Long saleId, Instant now) {
    Optional<ConsignmentSale> optSale = saleRepository.findByIdForUpdate(saleId);
    if (optSale.isEmpty()) {
      return false;
    }
    ConsignmentSale sale = optSale.get();
    if (sale.getStatus() != ConsignmentSaleStatus.AWAITING_PAYMENT
        || sale.getPaymentDueAt() == null
        || !sale.getPaymentDueAt().isBefore(now)) {
      return false;
    }

    sale.setStatus(ConsignmentSaleStatus.CANCELLED);
    sale.setCancellationReason(ConsignmentSaleCancellationReason.PAYMENT_EXPIRED);
    sale.setCancelledAt(now);
    saleRepository.save(sale);

    listingRepository
        .findByIdForUpdate(sale.getConsignmentListingId())
        .filter(listing -> listing.getStatus() == ConsignmentListingStatus.LOCKED)
        .ifPresent(listing -> releaseLockedListingSafely(listing, now));

    paymentService.expirePendingSalePayments(sale.getId(), "Quá hạn thanh toán giao dịch ký gửi");

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.CONSIGNMENT_SALE_EXPIRED,
            AuditTargetType.CONSIGNMENT_SALE,
            sale.getId(),
            "Giao dịch ký gửi " + sale.getSaleCode() + " quá hạn thanh toán",
            Map.of("status", ConsignmentSaleStatus.AWAITING_PAYMENT.name()),
            Map.of(
                "status", ConsignmentSaleStatus.CANCELLED.name(),
                "cancellationReason", ConsignmentSaleCancellationReason.PAYMENT_EXPIRED.name())));

    eventPublisher.publishEvent(
        new NotificationEvent(
            sale.getBuyerAccountId(),
            NotificationType.MARKETPLACE,
            "Giao dịch " + sale.getSaleCode() + " đã hết hạn thanh toán",
            "Bạn chưa thanh toán trong thời hạn nên giao dịch đã bị huỷ.",
            null));
    return true;
  }

  /**
   * AUD-07: trước khi nhả tin đăng {@code LOCKED -> ON_SALE}, kiểm tra:
   * (1) chưa vượt quá thời hạn ký gửi 60 ngày ({@code expires_at <= now} -> chuyển {@code HIDDEN}
   * và item sang {@code AWAITING_COLLECTION});
   * (2) tài khoản người bán và chủ Lab vẫn {@code ACTIVE} (BR-36);
   * (3) tin đăng chưa bị ẩn/gỡ bởi Lab hay Moderator (đã lọc {@code status == LOCKED}).
   */
  private void releaseLockedListingSafely(ConsignmentListing listing, Instant now) {
    if (listing.getExpiresAt() != null && !listing.getExpiresAt().isAfter(now)) {
      listing.setStatus(ConsignmentListingStatus.HIDDEN);
      listing.setHiddenReason("Hết hạn ký gửi");
      listingRepository.save(listing);
      itemRepository
          .findByIdWithBooking(listing.getConsignmentItemId())
          .ifPresent(
              item -> {
                if (item.getStatus() == ConsignmentItemStatus.LISTED) {
                  item.setStatus(ConsignmentItemStatus.AWAITING_COLLECTION);
                  item.setClosingReason(ConsignmentClosingReason.EXPIRED_NO_RESPONSE);
                  itemRepository.save(item);
                }
              });
      return;
    }

    if (!areSellerAndLabAccountsActive(listing)) {
      listing.setStatus(ConsignmentListingStatus.HIDDEN);
      listing.setHiddenReason("Tài khoản người bán hoặc Lab không còn hoạt động");
      listingRepository.save(listing);
      return;
    }

    listing.setStatus(ConsignmentListingStatus.ON_SALE);
    listingRepository.save(listing);
  }

  private boolean areSellerAndLabAccountsActive(ConsignmentListing listing) {
    if (jdbcTemplate == null) {
      return true;
    }
    List<String> statuses =
        jdbcTemplate.queryForList(
            """
            SELECT ua.status
            FROM user_accounts ua
            WHERE ua.id IN (
              SELECT cb.seller_account_id
              FROM consignment_items ci
              JOIN consignment_bookings cb ON cb.id = ci.consignment_booking_id
              WHERE ci.id = :itemId
              UNION
              SELECT fl.owner_account_id
              FROM film_labs fl
              WHERE fl.id = :labId
            )
            """,
            Map.of("itemId", listing.getConsignmentItemId(), "labId", listing.getFilmLabId()),
            String.class);
    if (statuses.isEmpty()) {
      return true;
    }
    return statuses.stream().allMatch("ACTIVE"::equals);
  }

  private boolean executeInRequiresNew(BooleanSupplier action) {
    if (requiresNewTx == null) {
      return action.getAsBoolean();
    }
    Boolean result = requiresNewTx.execute(status -> action.getAsBoolean());
    return Boolean.TRUE.equals(result);
  }

  /** P-13: người mua huỷ giao dịch ở trạng thái {@code AWAITING_HANDOVER}; hoàn tiền nếu ONLINE. */
  @Override
  @Transactional
  public ConsignmentSaleResponse cancelSaleByBuyer(
      Long saleId, CancelConsignmentRequest request, AuthenticatedAccount buyerAccount) {
    ConsignmentSale sale =
        saleRepository
            .findByIdForUpdate(saleId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_SALE_NOT_FOUND,
                        "Không tìm thấy giao dịch mua ký gửi."));
    if (!Objects.equals(sale.getBuyerAccountId(), buyerAccount.id())) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_SALE_NOT_FOUND, "Không tìm thấy giao dịch mua ký gửi.");
    }
    return cancelAwaitingHandoverSale(
        sale,
        request != null ? blankToNull(request.reason()) : null,
        "Người mua huỷ giao dịch ký gửi " + sale.getSaleCode());
  }

  /** P-13: chủ Lab huỷ giao dịch ở trạng thái {@code AWAITING_HANDOVER}; hoàn tiền nếu ONLINE. */
  @Override
  @Transactional
  public ConsignmentSaleResponse cancelSaleByLab(
      Long saleId, CancelConsignmentRequest request, AuthenticatedAccount ownerAccount) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccount.id());
    ConsignmentSale sale =
        saleRepository
            .findByIdForUpdate(saleId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_SALE_NOT_FOUND,
                        "Không tìm thấy giao dịch mua ký gửi."));
    if (!Objects.equals(sale.getFilmLabId(), lab.getId())) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_SALE_NOT_FOUND, "Không tìm thấy giao dịch mua ký gửi.");
    }
    return cancelAwaitingHandoverSale(
        sale,
        request != null ? blankToNull(request.reason()) : null,
        "Lab huỷ giao dịch ký gửi " + sale.getSaleCode());
  }

  private ConsignmentSaleResponse cancelAwaitingHandoverSale(
      ConsignmentSale sale, String customReason, String defaultDescription) {
    if (sale.getStatus() != ConsignmentSaleStatus.AWAITING_HANDOVER) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Chỉ được huỷ giao dịch ký gửi đang ở trạng thái AWAITING_HANDOVER.");
    }

    Instant now = clock.instant();
    sale.setStatus(ConsignmentSaleStatus.CANCELLED);
    sale.setCancellationReason(ConsignmentSaleCancellationReason.BUYER_ABANDONED);
    sale.setCancelledAt(now);
    ConsignmentSale savedSale = saleRepository.save(sale);

    ConsignmentListing listing =
        listingRepository
            .findByIdForUpdate(savedSale.getConsignmentListingId())
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_LISTING_NOT_FOUND,
                        "Không tìm thấy tin đăng ký gửi."));
    if (listing.getStatus() == ConsignmentListingStatus.LOCKED) {
      listing.setStatus(ConsignmentListingStatus.ON_SALE);
      listingRepository.save(listing);
    }

    ConsignmentItem item =
        itemRepository
            .findByIdWithBooking(listing.getConsignmentItemId())
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_ITEM_NOT_FOUND, "Không tìm thấy thiết bị ký gửi."));

    String refundReason = customReason != null ? customReason : defaultDescription;
    if (savedSale.getPaymentMethod() == ConsignmentPaymentMethod.ONLINE) {
      paymentService.createSaleRefund(savedSale.getId(), savedSale.getTotalVnd(), refundReason);
    }

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.CONSIGNMENT_SALE_CANCELLED,
            AuditTargetType.CONSIGNMENT_SALE,
            savedSale.getId(),
            refundReason,
            Map.of("status", ConsignmentSaleStatus.AWAITING_HANDOVER.name()),
            Map.of(
                "status", savedSale.getStatus().name(),
                "listingStatus", listing.getStatus().name())));

    OrderingFilmLabResponse lab = filmLabService.getLabForOrdering(savedSale.getFilmLabId());
    eventPublisher.publishEvent(
        new NotificationEvent(
            savedSale.getBuyerAccountId(),
            NotificationType.MARKETPLACE,
            "Giao dịch ký gửi " + savedSale.getSaleCode() + " đã bị huỷ",
            savedSale.getPaymentMethod() == ConsignmentPaymentMethod.ONLINE
                ? "Giao dịch đã bị huỷ và khoản thanh toán trực tuyến đã được ghi nhận hoàn 100%."
                : "Giao dịch đã bị huỷ và tin đăng đã được mở bán lại.",
            null));
    eventPublisher.publishEvent(
        new NotificationEvent(
            lab.ownerAccountId(),
            NotificationType.MARKETPLACE,
            "Giao dịch ký gửi " + savedSale.getSaleCode() + " đã bị huỷ",
            "Tin đăng cho thiết bị " + item.getItemName() + " đã quay lại trạng thái mở bán.",
            null));
    eventPublisher.publishEvent(
        new NotificationEvent(
            item.getBooking().getSellerAccountId(),
            NotificationType.MARKETPLACE,
            "Giao dịch mua " + item.getItemName() + " đã bị huỷ",
            "Tin đăng ký gửi đã tự động mở bán lại trên sàn.",
            null));

    return consignmentMapper.toSaleResponse(savedSale, listing, item, null, null);
  }

  /**
   * BR-50, P-13: chủ Lab báo thiết bị bị mất hoặc hư hỏng tại Lab -> {@code LOST_OR_DAMAGED}; gỡ
   * tin đăng (nếu có) và huỷ + hoàn tiền giao dịch đang mở (nếu có).
   */
  @Override
  @Transactional
  public ConsignmentItemResponse markItemLostOrDamaged(
      Long itemId, CancelConsignmentRequest request, AuthenticatedAccount ownerAccount) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccount.id());
    ConsignmentItem item =
        itemRepository
            .findByIdWithBooking(itemId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_ITEM_NOT_FOUND, "Không tìm thấy thiết bị ký gửi."));
    if (!Objects.equals(item.getBooking().getFilmLabId(), lab.getId())) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_ITEM_NOT_FOUND, "Không tìm thấy thiết bị ký gửi.");
    }
    if (item.getStatus() != ConsignmentItemStatus.AWAITING_INSPECTION
        && item.getStatus() != ConsignmentItemStatus.AWAITING_SELLER_CONFIRMATION
        && item.getStatus() != ConsignmentItemStatus.NEGOTIATING
        && item.getStatus() != ConsignmentItemStatus.READY_TO_LIST
        && item.getStatus() != ConsignmentItemStatus.LISTED) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Không thể báo mất/hư hỏng cho thiết bị ở trạng thái " + item.getStatus() + ".");
    }

    Instant now = clock.instant();
    String reasonText =
        request != null && blankToNull(request.reason()) != null
            ? blankToNull(request.reason())
            : "Thiết bị bị mất hoặc hư hỏng trong quá trình lưu giữ tại Lab (BR-50).";

    ConsignmentItemStatus beforeStatus = item.getStatus();
    Long compensationAnchor = resolveCompensationAnchor(item);
    item.setStatus(ConsignmentItemStatus.LOST_OR_DAMAGED);
    item.setClosingReason(ConsignmentClosingReason.LOST_OR_DAMAGED_AT_LAB);
    item.setCompensationAmountVnd(compensationAnchor);
    ConsignmentItem savedItem = itemRepository.save(item);

    Optional<ConsignmentListing> optListing =
        listingRepository.findByConsignmentItemId(savedItem.getId());
    if (optListing.isPresent()) {
      ConsignmentListing listing =
          listingRepository.findByIdForUpdate(optListing.get().getId()).orElse(optListing.get());
      listing.setStatus(ConsignmentListingStatus.REMOVED);
      listing.setHiddenReason(reasonText);
      listingRepository.save(listing);

      List<ConsignmentSale> openSales =
          saleRepository.findByConsignmentListingIdAndStatusIn(
              listing.getId(),
              List.of(
                  ConsignmentSaleStatus.AWAITING_PAYMENT,
                  ConsignmentSaleStatus.AWAITING_HANDOVER));
      for (ConsignmentSale sale : openSales) {
        ConsignmentSaleStatus saleBefore = sale.getStatus();
        sale.setStatus(ConsignmentSaleStatus.CANCELLED);
        sale.setCancellationReason(ConsignmentSaleCancellationReason.ITEM_LOST_OR_DAMAGED);
        sale.setCancelledAt(now);
        saleRepository.save(sale);

        if (saleBefore == ConsignmentSaleStatus.AWAITING_PAYMENT) {
          paymentService.expirePendingSalePayments(sale.getId(), reasonText);
        } else if (sale.getPaymentMethod() == ConsignmentPaymentMethod.ONLINE) {
          paymentService.createSaleRefund(sale.getId(), sale.getTotalVnd(), reasonText);
        }

        eventPublisher.publishEvent(
            new NotificationEvent(
                sale.getBuyerAccountId(),
                NotificationType.MARKETPLACE,
                "Giao dịch ký gửi " + sale.getSaleCode() + " bị huỷ do sự cố thiết bị tại Lab",
                "Thiết bị gặp sự cố tại Lab nên giao dịch bị huỷ; khoản thanh toán trực tuyến (nếu có) sẽ được hoàn 100%.",
                null));
      }
    }

    Map<String, Object> auditAfter = new java.util.LinkedHashMap<>();
    auditAfter.put("itemStatus", savedItem.getStatus().name());
    auditAfter.put("closingReason", savedItem.getClosingReason().name());
    if (savedItem.getCompensationAmountVnd() != null) {
      auditAfter.put("compensationAmountVnd", savedItem.getCompensationAmountVnd());
    }
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.CONSIGNMENT_ITEM_LOST_OR_DAMAGED,
            AuditTargetType.CONSIGNMENT_ITEM,
            savedItem.getId(),
            reasonText,
            Map.of("itemStatus", beforeStatus.name()),
            auditAfter));

    eventPublisher.publishEvent(
        new NotificationEvent(
            savedItem.getBooking().getSellerAccountId(),
            NotificationType.MARKETPLACE,
            "Thông báo sự cố thiết bị ký gửi " + savedItem.getItemName(),
            "Film Lab đã ghi nhận thiết bị bị mất hoặc hư hỏng tại Lab. Admin sẽ hỗ trợ xử lý bồi thường theo BR-50.",
            null));

    return consignmentMapper.toItemResponse(savedItem);
  }

  /**
   * BR-50: xác định mức bồi thường gắn chặt với {@code agreed_price_vnd} (ưu tiên phiên bản mới
   * nhất trong {@code consignment_price_agreements}, fallback về {@code
   * consignment_items.agreed_price_vnd} cho dữ liệu cũ; trả về {@code null} nếu thiết bị hư hỏng
   * trước khi chốt giá).
   */
  private Long resolveCompensationAnchor(ConsignmentItem item) {
    if (priceAgreementRepository != null && item.getId() != null) {
      return priceAgreementRepository
          .findTopByConsignmentItemIdOrderByVersionNumberDesc(item.getId())
          .map(ConsignmentPriceAgreement::getAgreedPriceVnd)
          .orElse(item.getAgreedPriceVnd());
    }
    return item.getAgreedPriceVnd();
  }

  private PaymentLink createSaleLink(
      Long saleId, Long buyerId, long amountVnd, String clientIp, String returnUrl) {
    if (returnUrl == null || returnUrl.isBlank()) {
      return paymentService.createSalePayment(saleId, buyerId, amountVnd, clientIp);
    }
    return paymentService.createSalePayment(saleId, buyerId, amountVnd, clientIp, returnUrl);
  }

  private ConsignmentSaleResponse buildExistingSaleResponse(
      ConsignmentSale sale, String clientIp, String returnUrl) {
    ConsignmentListing listing =
        listingRepository
            .findById(sale.getConsignmentListingId())
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_LISTING_NOT_FOUND,
                        "Không tìm thấy tin đăng ký gửi."));
    ConsignmentItem item =
        itemRepository
            .findByIdWithBooking(listing.getConsignmentItemId())
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_ITEM_NOT_FOUND, "Không tìm thấy thiết bị ký gửi."));
    PaymentLink link =
        sale.getStatus() == ConsignmentSaleStatus.AWAITING_PAYMENT
            ? createSaleLink(
                sale.getId(), sale.getBuyerAccountId(), sale.getTotalVnd(), clientIp, returnUrl)
            : null;
    ConsignmentHandoverResponse handoverDto =
        handoverRepository
            .findByConsignmentSaleId(sale.getId())
            .map(
                h ->
                    consignmentMapper.toHandoverResponse(
                        h,
                        handoverPhotoRepository.findByConsignmentHandoverIdOrderByDisplayOrderAsc(
                            h.getId())))
            .orElse(null);
    return consignmentMapper.toSaleResponse(sale, listing, item, link, handoverDto);
  }

  private List<ConsignmentHandoverPhoto> uploadHandoverPhotos(
      Long handoverId, List<MultipartFile> files, Instant now) {
    List<ConsignmentHandoverPhoto> entities = new ArrayList<>(files.size());
    short order = 1;
    for (MultipartFile file : files) {
      String blobKey = uploadFile(file);
      ConsignmentHandoverPhoto photo = new ConsignmentHandoverPhoto();
      photo.setConsignmentHandoverId(handoverId);
      photo.setBlobKey(blobKey);
      photo.setDisplayOrder(order++);
      photo.setCreatedAt(now);
      entities.add(photo);
    }
    return handoverPhotoRepository.saveAll(entities);
  }

  private String uploadFile(MultipartFile file) {
    try (InputStream in = file.getInputStream()) {
      return storageClient.upload(
          StoragePurpose.CONSIGNMENT_PHOTO, file.getOriginalFilename(), in, file.getSize());
    } catch (IOException ex) {
      throw new BusinessException(
          ErrorCode.STORAGE_UNAVAILABLE, "Không đọc được file ảnh bàn giao.");
    }
  }

  private BigDecimal resolveConsignmentFeeRate(Long filmLabId) {
    Optional<ConsignmentLabSettings> settings = settingsRepository.findById(filmLabId);
    if (settings.isPresent() && settings.get().getConsignmentFeeRate() != null) {
      return settings.get().getConsignmentFeeRate();
    }
    BigDecimal param = systemParameterService.getDecimal(SystemParameterKey.CONSIGNMENT_FEE_RATE);
    return param != null ? param : DEFAULT_CONSIGNMENT_FEE_RATE;
  }

  private BigDecimal resolveCommissionRate() {
    BigDecimal param =
        systemParameterService.getDecimal(SystemParameterKey.CONSIGNMENT_COMMISSION_RATE);
    return param != null ? param : DEFAULT_CONSIGNMENT_COMMISSION_RATE;
  }

  private static long percentOf(long baseVnd, BigDecimal ratePercent) {
    return BigDecimal.valueOf(baseVnd)
        .multiply(ratePercent)
        .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP)
        .longValue();
  }

  private String generateUniqueSaleCode() {
    for (int attempt = 0; attempt < 5; attempt++) {
      String code = "CSL" + randomChars(10);
      if (!saleRepository.existsBySaleCode(code)) {
        return code;
      }
    }
    return "CSL" + randomChars(12);
  }

  private static String randomChars(int len) {
    StringBuilder sb = new StringBuilder(len);
    for (int i = 0; i < len; i++) {
      sb.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
    }
    return sb.toString();
  }

  private static String blankToNull(String value) {
    if (value == null) {
      return null;
    }
    String stripped = value.strip();
    return stripped.isEmpty() ? null : stripped;
  }

  private int intParam(SystemParameterKey key, int fallback) {
    Integer val = systemParameterService.getInteger(key);
    return val != null ? val : fallback;
  }
}
