package com.fa26se088.filmlink.service.marketplace.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.client.storage.StoragePurpose;
import com.fa26se088.filmlink.dto.lab.response.FilmLabProfileResponse;
import com.fa26se088.filmlink.dto.lab.response.OrderingFilmLabResponse;
import com.fa26se088.filmlink.dto.marketplace.request.ConditionCheckItemRequest;
import com.fa26se088.filmlink.dto.marketplace.request.CreateConsignmentBookingRequest;
import com.fa26se088.filmlink.dto.marketplace.request.CreateConsignmentItemRequest;
import com.fa26se088.filmlink.dto.marketplace.request.RecordConditionReportRequest;
import com.fa26se088.filmlink.dto.marketplace.request.UpdateConsignmentSettingsRequest;
import com.fa26se088.filmlink.dto.marketplace.response.ConditionReportResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentBookingResponse;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.lab.FilmLab;
import com.fa26se088.filmlink.entity.marketplace.ConditionReport;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentBooking;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentItem;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentLabSettings;
import com.fa26se088.filmlink.entity.marketplace.enums.ConditionCheckCode;
import com.fa26se088.filmlink.entity.marketplace.enums.ConditionCheckResult;
import com.fa26se088.filmlink.entity.marketplace.enums.ConditionConclusion;
import com.fa26se088.filmlink.entity.marketplace.enums.ConditionGrade;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentBookingStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentItemStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentItemType;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.marketplace.ConsignmentMapper;
import com.fa26se088.filmlink.repository.marketplace.ConditionReportCheckRepository;
import com.fa26se088.filmlink.repository.marketplace.ConditionReportRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentBookingRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentItemPhotoRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentItemRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentLabSettingsRepository;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.marketplace.pricing.impl.AssetIdentityNormalizerImpl;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.multipart.MultipartFile;

@ExtendWith(MockitoExtension.class)
class ConsignmentInspectionServiceImplTest {

  private static final Instant NOW = Instant.parse("2026-11-28T01:00:00Z");
  private static final Instant SLOT_10_00_VN = Instant.parse("2026-11-28T03:00:00Z");
  private static final long LAB_ID = 10L;
  private static final long OWNER_ID = 20L;
  private static final long SELLER_ID = 30L;

  @Mock private ConsignmentLabSettingsRepository settingsRepository;
  @Mock private ConsignmentBookingRepository bookingRepository;
  @Mock private ConsignmentItemRepository itemRepository;
  @Mock private ConsignmentItemPhotoRepository itemPhotoRepository;
  @Mock private ConditionReportRepository reportRepository;
  @Mock private ConditionReportCheckRepository reportCheckRepository;
  @Mock private FilmLabService filmLabService;
  @Mock private LabAccessService labAccessService;
  @Mock private SystemParameterService systemParameterService;
  @Mock private StorageClient storageClient;
  @Mock private AuditLogService auditLogService;
  @Mock private ApplicationEventPublisher eventPublisher;

  private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

  private ConsignmentInspectionServiceImpl service;
  private AuthenticatedAccount ownerAuth;
  private AuthenticatedAccount sellerAuth;

  @BeforeEach
  void setUp() {
    service =
        new ConsignmentInspectionServiceImpl(
            settingsRepository,
            bookingRepository,
            itemRepository,
            itemPhotoRepository,
            reportRepository,
            reportCheckRepository,
            new ConsignmentMapper(storageClient),
            new AssetIdentityNormalizerImpl(),
            filmLabService,
            labAccessService,
            systemParameterService,
            storageClient,
            auditLogService,
            eventPublisher,
            clock);
    ownerAuth = new AuthenticatedAccount(OWNER_ID, "owner@test.com", UserAccountRole.FILM_LAB_OWNER);
    sellerAuth = new AuthenticatedAccount(SELLER_ID, "seller@test.com", UserAccountRole.PHOTOGRAPHER);
  }

  @Test
  @DisplayName("TC-SM13-01 UC45 booking created -> booking BOOKED, item AWAITING_DROP_OFF")
  void tcSm1301_createBooking_setsBookedAndAwaitingDropOff() {
    ConsignmentLabSettings settings = acceptingSettings((short) 30, (short) 1);
    when(filmLabService.getLabForOrdering(LAB_ID))
        .thenReturn(new OrderingFilmLabResponse(LAB_ID, OWNER_ID, "Lab B", true));
    when(filmLabService.getMyProfile(OWNER_ID)).thenReturn(emptyHoursProfile());
    when(settingsRepository.findByFilmLabIdForUpdate(LAB_ID)).thenReturn(Optional.of(settings));
    when(systemParameterService.getInteger(SystemParameterKey.CONSIGNMENT_MAX_PENDING_BOOKINGS))
        .thenReturn(5);
    when(bookingRepository.countBySellerAccountIdAndStatus(SELLER_ID, ConsignmentBookingStatus.BOOKED))
        .thenReturn(0L);
    when(bookingRepository.countByFilmLabIdAndSlotStartAtAndStatusIn(eq(LAB_ID), eq(SLOT_10_00_VN), any()))
        .thenReturn(0L);
    when(bookingRepository.save(any(ConsignmentBooking.class)))
        .thenAnswer(
            i -> {
              ConsignmentBooking b = i.getArgument(0);
              ReflectionTestUtils.setField(b, "id", 100L);
              return b;
            });
    when(itemRepository.save(any(ConsignmentItem.class)))
        .thenAnswer(
            i -> {
              ConsignmentItem item = i.getArgument(0);
              ReflectionTestUtils.setField(item, "id", 200L);
              return item;
            });

    CreateConsignmentBookingRequest req =
        new CreateConsignmentBookingRequest(
            LAB_ID,
            SLOT_10_00_VN,
            new CreateConsignmentItemRequest(
                ConsignmentItemType.CAMERA_BODY,
                "Nikon FM2 Chrome",
                "Máy cơ hoạt động hoàn hảo, đo sáng chuẩn, ngoại hình đẹp.",
                3_200_000L));

    ConsignmentBookingResponse res = service.createBooking(req, sellerAuth);

    assertThat(res.status()).isEqualTo(ConsignmentBookingStatus.BOOKED);
    assertThat(res.item().status()).isEqualTo(ConsignmentItemStatus.AWAITING_DROP_OFF);
  }

  @Test
  @DisplayName("TC-SM13-02 UC46 check-in -> booking CHECKED_IN, item AWAITING_INSPECTION")
  void tcSm1302_checkInBooking_setsCheckedInAndAwaitingInspection() {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);

    ConsignmentBooking booking = new ConsignmentBooking();
    ReflectionTestUtils.setField(booking, "id", 100L);
    booking.setBookingCode("CBK1234567890");
    booking.setFilmLabId(LAB_ID);
    booking.setSellerAccountId(SELLER_ID);
    booking.setStatus(ConsignmentBookingStatus.BOOKED);

    ConsignmentItem item = new ConsignmentItem();
    ReflectionTestUtils.setField(item, "id", 200L);
    item.setBooking(booking);
    item.setItemType(ConsignmentItemType.CAMERA_BODY);
    item.setItemName("Nikon FM2");
    item.setSellerDescription("Máy cơ hoạt động tốt, buồng phim sạch sẽ.");
    item.setStatus(ConsignmentItemStatus.AWAITING_DROP_OFF);

    when(bookingRepository.findById(100L)).thenReturn(Optional.of(booking));
    when(itemRepository.findByBookingId(100L)).thenReturn(Optional.of(item));
    when(bookingRepository.save(any())).thenAnswer(i -> i.getArgument(0));
    when(itemRepository.save(any())).thenAnswer(i -> i.getArgument(0));

    ConsignmentBookingResponse res = service.checkInBooking(100L, ownerAuth);

    assertThat(res.status()).isEqualTo(ConsignmentBookingStatus.CHECKED_IN);
    assertThat(res.checkedInAt()).isEqualTo(NOW);
    assertThat(res.item().status()).isEqualTo(ConsignmentItemStatus.AWAITING_INSPECTION);
  }

  @Test
  @DisplayName(
      "TC-F20-01 lab checks in and records Condition Report grade B, 5 checklist lines, 4 photos -> ACCEPTED")
  void tcF2001_recordConditionReport_gradeB5Checks4Photos() {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);

    ConsignmentBooking booking = new ConsignmentBooking();
    ReflectionTestUtils.setField(booking, "id", 100L);
    booking.setFilmLabId(LAB_ID);
    booking.setSellerAccountId(SELLER_ID);
    booking.setStatus(ConsignmentBookingStatus.CHECKED_IN);

    ConsignmentItem item = new ConsignmentItem();
    ReflectionTestUtils.setField(item, "id", 200L);
    item.setBooking(booking);
    item.setItemType(ConsignmentItemType.CAMERA_BODY);
    item.setItemName("Nikon FM2");
    item.setSellerDescription("Máy cơ hoạt động tốt, đo sáng chuẩn xác.");
    item.setStatus(ConsignmentItemStatus.AWAITING_INSPECTION);

    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));
    when(reportRepository.findByConsignmentItemId(200L)).thenReturn(Optional.empty());
    when(reportRepository.save(any(ConditionReport.class)))
        .thenAnswer(
            i -> {
              ConditionReport r = i.getArgument(0);
              ReflectionTestUtils.setField(r, "id", 300L);
              return r;
            });
    when(reportCheckRepository.saveAll(any())).thenAnswer(i -> i.getArgument(0));
    when(itemPhotoRepository.saveAll(any())).thenAnswer(i -> i.getArgument(0));
    when(storageClient.upload(eq(StoragePurpose.CONSIGNMENT_PHOTO), anyString(), any(), anyLong()))
        .thenReturn("consignment-photo/2026/11/p.jpg");
    when(storageClient.signedUrl(anyString()))
        .thenReturn(URI.create("http://localhost:8080/files/p.jpg"));

    RecordConditionReportRequest req =
        new RecordConditionReportRequest(
            ConditionGrade.B,
            ConditionConclusion.ACCEPTED,
            null,
            null,
            null,
            null,
            List.of(
                new ConditionCheckItemRequest(ConditionCheckCode.SHUTTER, ConditionCheckResult.PASS, null),
                new ConditionCheckItemRequest(ConditionCheckCode.LIGHT_METERING, ConditionCheckResult.PASS, null),
                new ConditionCheckItemRequest(ConditionCheckCode.MIRROR, ConditionCheckResult.PASS, null),
                new ConditionCheckItemRequest(ConditionCheckCode.BATTERY_COMPARTMENT, ConditionCheckResult.PASS, null),
                new ConditionCheckItemRequest(ConditionCheckCode.LIGHT_SEALS, ConditionCheckResult.PASS, null)));

    List<MultipartFile> photos =
        List.of(photo("1.jpg"), photo("2.jpg"), photo("3.jpg"), photo("4.jpg"));

    ConditionReportResponse res = service.recordConditionReport(200L, req, photos, ownerAuth);

    assertThat(res.overallGrade()).isEqualTo(ConditionGrade.B);
    assertThat(res.conclusion()).isEqualTo(ConditionConclusion.ACCEPTED);
    assertThat(res.checks()).hasSize(5);
    assertThat(res.photos()).hasSize(4);
  }

  @Test
  @DisplayName("TC-F20-02 slot đầy (appointmentsPerSlot = 1) -> từ chối CONSIGNMENT_SLOT_FULL")
  void tcF2002_slotFull_rejected() {
    ConsignmentLabSettings settings = acceptingSettings((short) 30, (short) 1);
    when(filmLabService.getLabForOrdering(LAB_ID))
        .thenReturn(new OrderingFilmLabResponse(LAB_ID, OWNER_ID, "Lab B", true));
    when(filmLabService.getMyProfile(OWNER_ID)).thenReturn(emptyHoursProfile());
    when(settingsRepository.findByFilmLabIdForUpdate(LAB_ID)).thenReturn(Optional.of(settings));
    when(systemParameterService.getInteger(SystemParameterKey.CONSIGNMENT_MAX_PENDING_BOOKINGS))
        .thenReturn(5);
    when(bookingRepository.countBySellerAccountIdAndStatus(SELLER_ID, ConsignmentBookingStatus.BOOKED))
        .thenReturn(0L);
    when(bookingRepository.countByFilmLabIdAndSlotStartAtAndStatusIn(eq(LAB_ID), eq(SLOT_10_00_VN), any()))
        .thenReturn(1L);

    CreateConsignmentBookingRequest req =
        new CreateConsignmentBookingRequest(
            LAB_ID,
            SLOT_10_00_VN,
            new CreateConsignmentItemRequest(
                ConsignmentItemType.CAMERA_BODY,
                "Canon AE-1",
                "Máy phim hoạt động bình thường, cần kiểm định thêm.",
                2_500_000L));

    assertThatThrownBy(() -> service.createBooking(req, sellerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.CONSIGNMENT_SLOT_FULL));
  }

  @Test
  @DisplayName("TC-F20-03 gửi mã check của CAMERA_BODY cho LENS -> từ chối CONSIGNMENT_CHECK_CODE_INVALID")
  void tcF2003_cameraCheckCodeOnLens_rejected() {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);

    ConsignmentBooking booking = new ConsignmentBooking();
    booking.setFilmLabId(LAB_ID);
    ConsignmentItem lensItem = new ConsignmentItem();
    ReflectionTestUtils.setField(lensItem, "id", 201L);
    lensItem.setBooking(booking);
    lensItem.setItemType(ConsignmentItemType.LENS);
    lensItem.setStatus(ConsignmentItemStatus.AWAITING_INSPECTION);

    when(itemRepository.findByIdWithBooking(201L)).thenReturn(Optional.of(lensItem));
    when(reportRepository.findByConsignmentItemId(201L)).thenReturn(Optional.empty());

    RecordConditionReportRequest req =
        new RecordConditionReportRequest(
            ConditionGrade.A,
            ConditionConclusion.ACCEPTED,
            null,
            null,
            null,
            null,
            List.of(
                new ConditionCheckItemRequest(
                    ConditionCheckCode.SHUTTER, ConditionCheckResult.PASS, null)));
    List<MultipartFile> photos =
        List.of(photo("1.jpg"), photo("2.jpg"), photo("3.jpg"), photo("4.jpg"));

    assertThatThrownBy(() -> service.recordConditionReport(201L, req, photos, ownerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex ->
                assertThat(ex.getErrorCode())
                    .isEqualTo(ErrorCode.CONSIGNMENT_CHECK_CODE_INVALID));
  }

  // -------------------------------------------------------------------------
  // Additional Unit Test Matrix Cases (Func10, Func11)
  // -------------------------------------------------------------------------

  private static CreateConsignmentBookingRequest validBookingRequest() {
    return new CreateConsignmentBookingRequest(
        LAB_ID,
        SLOT_10_00_VN,
        new CreateConsignmentItemRequest(
            ConsignmentItemType.CAMERA_BODY,
            "Canon AE-1",
            "Máy phim hoạt động bình thường, cần kiểm định thêm.",
            2_500_000L));
  }

  @Test
  @DisplayName("Func10-UTCID02 createBooking boundary pending == maxPending-1 (4 of 5) succeeds")
  void createBooking_pendingAtMaxMinusOne_succeeds() {
    ConsignmentLabSettings settings = acceptingSettings((short) 30, (short) 2);
    when(filmLabService.getLabForOrdering(LAB_ID))
        .thenReturn(new OrderingFilmLabResponse(LAB_ID, OWNER_ID, "Lab B", true));
    when(filmLabService.getMyProfile(OWNER_ID)).thenReturn(emptyHoursProfile());
    when(settingsRepository.findByFilmLabIdForUpdate(LAB_ID)).thenReturn(Optional.of(settings));
    when(systemParameterService.getInteger(SystemParameterKey.CONSIGNMENT_MAX_PENDING_BOOKINGS))
        .thenReturn(5);
    when(bookingRepository.countBySellerAccountIdAndStatus(SELLER_ID, ConsignmentBookingStatus.BOOKED))
        .thenReturn(4L);
    when(bookingRepository.countByFilmLabIdAndSlotStartAtAndStatusIn(eq(LAB_ID), eq(SLOT_10_00_VN), any()))
        .thenReturn(1L);
    when(bookingRepository.save(any(ConsignmentBooking.class)))
        .thenAnswer(
            i -> {
              ConsignmentBooking b = i.getArgument(0);
              ReflectionTestUtils.setField(b, "id", 101L);
              return b;
            });
    when(itemRepository.save(any(ConsignmentItem.class)))
        .thenAnswer(
            i -> {
              ConsignmentItem it = i.getArgument(0);
              ReflectionTestUtils.setField(it, "id", 202L);
              return it;
            });

    ConsignmentBookingResponse res = service.createBooking(validBookingRequest(), sellerAuth);

    assertThat(res.status()).isEqualTo(ConsignmentBookingStatus.BOOKED);
  }

  @Test
  @DisplayName("Func10-UTCID03 createBooking boundary pending == maxPending throws CONSIGNMENT_BOOKING_LIMIT_EXCEEDED")
  void createBooking_pendingAtLimit_rejected() {
    ConsignmentLabSettings settings = acceptingSettings((short) 30, (short) 2);
    when(filmLabService.getLabForOrdering(LAB_ID))
        .thenReturn(new OrderingFilmLabResponse(LAB_ID, OWNER_ID, "Lab B", true));
    when(settingsRepository.findByFilmLabIdForUpdate(LAB_ID)).thenReturn(Optional.of(settings));
    when(systemParameterService.getInteger(SystemParameterKey.CONSIGNMENT_MAX_PENDING_BOOKINGS))
        .thenReturn(5);
    when(bookingRepository.countBySellerAccountIdAndStatus(SELLER_ID, ConsignmentBookingStatus.BOOKED))
        .thenReturn(5L);

    assertThatThrownBy(() -> service.createBooking(validBookingRequest(), sellerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex ->
                assertThat(ex.getErrorCode())
                    .isEqualTo(ErrorCode.CONSIGNMENT_BOOKING_LIMIT_EXCEEDED));
  }

  @Test
  @DisplayName("Func10-UTCID05 createBooking lab owner self-booking throws CONSIGNMENT_NOT_ACCEPTING")
  void createBooking_ownerSelfBooking_rejected() {
    when(filmLabService.getLabForOrdering(LAB_ID))
        .thenReturn(new OrderingFilmLabResponse(LAB_ID, OWNER_ID, "Lab B", true));

    assertThatThrownBy(() -> service.createBooking(validBookingRequest(), ownerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.CONSIGNMENT_NOT_ACCEPTING));
  }

  @Test
  @DisplayName("Func10-UTCID06 createBooking lab settings missing throws CONSIGNMENT_NOT_ACCEPTING")
  void createBooking_missingSettings_rejected() {
    when(filmLabService.getLabForOrdering(LAB_ID))
        .thenReturn(new OrderingFilmLabResponse(LAB_ID, OWNER_ID, "Lab B", true));
    when(settingsRepository.findByFilmLabIdForUpdate(LAB_ID)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.createBooking(validBookingRequest(), sellerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.CONSIGNMENT_NOT_ACCEPTING));
  }

  @Test
  @DisplayName("Func10-UTCID07 createBooking lab acceptingConsignments=false throws CONSIGNMENT_NOT_ACCEPTING")
  void createBooking_notAccepting_rejected() {
    ConsignmentLabSettings settings = acceptingSettings((short) 30, (short) 2);
    settings.setAcceptingConsignments(false);
    when(filmLabService.getLabForOrdering(LAB_ID))
        .thenReturn(new OrderingFilmLabResponse(LAB_ID, OWNER_ID, "Lab B", true));
    when(settingsRepository.findByFilmLabIdForUpdate(LAB_ID)).thenReturn(Optional.of(settings));

    assertThatThrownBy(() -> service.createBooking(validBookingRequest(), sellerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.CONSIGNMENT_NOT_ACCEPTING));
  }

  @Test
  @DisplayName("Func10-UTCID08 createBooking misaligned slot throws CONSIGNMENT_SLOT_INVALID")
  void createBooking_slotMisaligned_rejected() {
    ConsignmentLabSettings settings = acceptingSettings((short) 30, (short) 2);
    when(filmLabService.getLabForOrdering(LAB_ID))
        .thenReturn(new OrderingFilmLabResponse(LAB_ID, OWNER_ID, "Lab B", true));
    when(filmLabService.getMyProfile(OWNER_ID)).thenReturn(emptyHoursProfile());
    when(settingsRepository.findByFilmLabIdForUpdate(LAB_ID)).thenReturn(Optional.of(settings));
    when(systemParameterService.getInteger(SystemParameterKey.CONSIGNMENT_MAX_PENDING_BOOKINGS))
        .thenReturn(5);
    when(bookingRepository.countBySellerAccountIdAndStatus(SELLER_ID, ConsignmentBookingStatus.BOOKED))
        .thenReturn(0L);

    CreateConsignmentBookingRequest misalignedReq =
        new CreateConsignmentBookingRequest(
            LAB_ID,
            SLOT_10_00_VN.plusSeconds(10 * 60),
            new CreateConsignmentItemRequest(
                ConsignmentItemType.CAMERA_BODY,
                "Canon AE-1",
                "Máy phim hoạt động bình thường, cần kiểm định thêm.",
                2_500_000L));

    assertThatThrownBy(() -> service.createBooking(misalignedReq, sellerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.CONSIGNMENT_SLOT_INVALID));
  }

  @Test
  @DisplayName("Func10-UTCID09 createBooking short sellerDescription (<20 chars) throws VALIDATION_ERROR")
  void createBooking_shortDescription_rejected() {
    ConsignmentLabSettings settings = acceptingSettings((short) 30, (short) 2);
    when(filmLabService.getLabForOrdering(LAB_ID))
        .thenReturn(new OrderingFilmLabResponse(LAB_ID, OWNER_ID, "Lab B", true));
    when(filmLabService.getMyProfile(OWNER_ID)).thenReturn(emptyHoursProfile());
    when(settingsRepository.findByFilmLabIdForUpdate(LAB_ID)).thenReturn(Optional.of(settings));
    when(systemParameterService.getInteger(SystemParameterKey.CONSIGNMENT_MAX_PENDING_BOOKINGS))
        .thenReturn(5);
    when(bookingRepository.countBySellerAccountIdAndStatus(SELLER_ID, ConsignmentBookingStatus.BOOKED))
        .thenReturn(0L);
    when(bookingRepository.countByFilmLabIdAndSlotStartAtAndStatusIn(eq(LAB_ID), eq(SLOT_10_00_VN), any()))
        .thenReturn(0L);

    CreateConsignmentBookingRequest shortDescReq =
        new CreateConsignmentBookingRequest(
            LAB_ID,
            SLOT_10_00_VN,
            new CreateConsignmentItemRequest(
                ConsignmentItemType.CAMERA_BODY, "Canon AE-1", "Quá ngắn", 2_500_000L));

    assertThatThrownBy(() -> service.createBooking(shortDescReq, sellerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
  }

  @Test
  @DisplayName("Func11-UTCID02 recordConditionReport DECLINED transitions item to AWAITING_COLLECTION")
  void recordConditionReport_declined_transitionsToAwaitingCollection() {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);

    ConsignmentBooking booking = new ConsignmentBooking();
    booking.setFilmLabId(LAB_ID);
    booking.setSellerAccountId(SELLER_ID);
    ConsignmentItem item = new ConsignmentItem();
    ReflectionTestUtils.setField(item, "id", 205L);
    item.setBooking(booking);
    item.setItemType(ConsignmentItemType.CAMERA_BODY);
    item.setItemName("Canon AE-1");
    item.setStatus(ConsignmentItemStatus.AWAITING_INSPECTION);

    when(itemRepository.findByIdWithBooking(205L)).thenReturn(Optional.of(item));
    when(reportRepository.findByConsignmentItemId(205L)).thenReturn(Optional.empty());
    when(reportRepository.save(any(ConditionReport.class)))
        .thenAnswer(
            i -> {
              ConditionReport r = i.getArgument(0);
              ReflectionTestUtils.setField(r, "id", 305L);
              return r;
            });
    when(itemPhotoRepository.saveAll(any())).thenAnswer(i -> i.getArgument(0));
    when(itemRepository.save(any(ConsignmentItem.class))).thenAnswer(i -> i.getArgument(0));
    when(storageClient.upload(any(), anyString(), any(), anyLong())).thenReturn("p/d.jpg");
    when(storageClient.signedUrl(anyString())).thenReturn(URI.create("http://localhost:8080/d.jpg"));

    RecordConditionReportRequest req =
        new RecordConditionReportRequest(
            null,
            ConditionConclusion.DECLINED,
            "Màn trập kẹt hoàn toàn, không đủ điều kiện ký gửi.",
            null,
            null,
            null,
            List.of());

    ConditionReportResponse res =
        service.recordConditionReport(205L, req, List.of(photo("1.jpg")), ownerAuth);

    assertThat(res.conclusion()).isEqualTo(ConditionConclusion.DECLINED);
    assertThat(item.getStatus()).isEqualTo(ConsignmentItemStatus.AWAITING_COLLECTION);
    assertThat(item.getCollectionDueAt()).isNotNull();
  }

  @Test
  @DisplayName("Func11-UTCID03 recordConditionReport boundary 3 photos for ACCEPTED throws VALIDATION_ERROR")
  void recordConditionReport_acceptedWith3Photos_rejected() {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);

    ConsignmentBooking booking = new ConsignmentBooking();
    booking.setFilmLabId(LAB_ID);
    ConsignmentItem item = new ConsignmentItem();
    ReflectionTestUtils.setField(item, "id", 206L);
    item.setBooking(booking);
    item.setItemType(ConsignmentItemType.CAMERA_BODY);
    item.setStatus(ConsignmentItemStatus.AWAITING_INSPECTION);

    when(itemRepository.findByIdWithBooking(206L)).thenReturn(Optional.of(item));
    when(reportRepository.findByConsignmentItemId(206L)).thenReturn(Optional.empty());

    RecordConditionReportRequest req =
        new RecordConditionReportRequest(
            ConditionGrade.A,
            ConditionConclusion.ACCEPTED,
            null,
            null,
            null,
            null,
            List.of(
                new ConditionCheckItemRequest(
                    ConditionCheckCode.SHUTTER, ConditionCheckResult.PASS, null)));

    assertThatThrownBy(
            () ->
                service.recordConditionReport(
                    206L, req, List.of(photo("1.jpg"), photo("2.jpg"), photo("3.jpg")), ownerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
  }

  @Test
  @DisplayName("Func11-UTCID04 recordConditionReport boundary 21 photos throws VALIDATION_ERROR")
  void recordConditionReport_21Photos_rejected() {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);

    ConsignmentBooking booking = new ConsignmentBooking();
    booking.setFilmLabId(LAB_ID);
    ConsignmentItem item = new ConsignmentItem();
    ReflectionTestUtils.setField(item, "id", 207L);
    item.setBooking(booking);
    item.setItemType(ConsignmentItemType.CAMERA_BODY);
    item.setStatus(ConsignmentItemStatus.AWAITING_INSPECTION);

    when(itemRepository.findByIdWithBooking(207L)).thenReturn(Optional.of(item));
    when(reportRepository.findByConsignmentItemId(207L)).thenReturn(Optional.empty());

    List<MultipartFile> twentyOne = new java.util.ArrayList<>();
    for (int i = 0; i < 21; i++) {
      twentyOne.add(photo(i + ".jpg"));
    }
    RecordConditionReportRequest req =
        new RecordConditionReportRequest(
            ConditionGrade.A,
            ConditionConclusion.ACCEPTED,
            null,
            null,
            null,
            null,
            List.of(
                new ConditionCheckItemRequest(
                    ConditionCheckCode.SHUTTER, ConditionCheckResult.PASS, null)));

    assertThatThrownBy(() -> service.recordConditionReport(207L, req, twentyOne, ownerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
  }

  @Test
  @DisplayName("Func11-UTCID05 recordConditionReport item not found throws CONSIGNMENT_ITEM_NOT_FOUND")
  void recordConditionReport_itemNotFound_rejected() {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);
    when(itemRepository.findByIdWithBooking(999L)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.recordConditionReport(999L, null, List.of(), ownerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.CONSIGNMENT_ITEM_NOT_FOUND));
  }

  @Test
  @DisplayName("Func11-UTCID06 recordConditionReport item belonging to another lab throws CONSIGNMENT_ITEM_NOT_FOUND")
  void recordConditionReport_wrongLab_rejected() {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);

    ConsignmentBooking otherBooking = new ConsignmentBooking();
    otherBooking.setFilmLabId(999L);
    ConsignmentItem item = new ConsignmentItem();
    ReflectionTestUtils.setField(item, "id", 208L);
    item.setBooking(otherBooking);
    when(itemRepository.findByIdWithBooking(208L)).thenReturn(Optional.of(item));

    assertThatThrownBy(() -> service.recordConditionReport(208L, null, List.of(), ownerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.CONSIGNMENT_ITEM_NOT_FOUND));
  }

  @Test
  @DisplayName("Func11-UTCID07 recordConditionReport wrong item status throws CONSIGNMENT_STATUS_CONFLICT")
  void recordConditionReport_wrongStatus_rejected() {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);

    ConsignmentBooking booking = new ConsignmentBooking();
    booking.setFilmLabId(LAB_ID);
    ConsignmentItem item = new ConsignmentItem();
    ReflectionTestUtils.setField(item, "id", 209L);
    item.setBooking(booking);
    item.setStatus(ConsignmentItemStatus.AWAITING_DROP_OFF);
    when(itemRepository.findByIdWithBooking(209L)).thenReturn(Optional.of(item));

    assertThatThrownBy(() -> service.recordConditionReport(209L, null, List.of(), ownerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.CONSIGNMENT_STATUS_CONFLICT));
  }

  @Test
  @DisplayName("Func11-UTCID08 recordConditionReport ACCEPTED without overallGrade throws VALIDATION_ERROR")
  void recordConditionReport_acceptedWithoutGrade_rejected() {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);

    ConsignmentBooking booking = new ConsignmentBooking();
    booking.setFilmLabId(LAB_ID);
    ConsignmentItem item = new ConsignmentItem();
    ReflectionTestUtils.setField(item, "id", 210L);
    item.setBooking(booking);
    item.setItemType(ConsignmentItemType.CAMERA_BODY);
    item.setStatus(ConsignmentItemStatus.AWAITING_INSPECTION);
    when(itemRepository.findByIdWithBooking(210L)).thenReturn(Optional.of(item));
    when(reportRepository.findByConsignmentItemId(210L)).thenReturn(Optional.empty());

    RecordConditionReportRequest req =
        new RecordConditionReportRequest(
            null,
            ConditionConclusion.ACCEPTED,
            null,
            null,
            null,
            null,
            List.of(
                new ConditionCheckItemRequest(
                    ConditionCheckCode.SHUTTER, ConditionCheckResult.PASS, null)));

    assertThatThrownBy(
            () ->
                service.recordConditionReport(
                    210L,
                    req,
                    List.of(photo("1.jpg"), photo("2.jpg"), photo("3.jpg"), photo("4.jpg")),
                    ownerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
  }

  @Test
  @DisplayName("TC-FIN-01 updateMySettings rejects consignmentFeeRate > 50% and fee + platform >= 100%")
  void tcFin01_updateMySettings_rejectsRateAbove50OrSumAtLeast100() {
    UpdateConsignmentSettingsRequest over50 =
        new UpdateConsignmentSettingsRequest(true, new BigDecimal("50.01"), (short) 30, (short) 2);
    assertThatThrownBy(() -> service.updateMySettings(over50, ownerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));

    when(systemParameterService.getDecimal(SystemParameterKey.CONSIGNMENT_COMMISSION_RATE))
        .thenReturn(new BigDecimal("50.00"));
    UpdateConsignmentSettingsRequest sum100 =
        new UpdateConsignmentSettingsRequest(true, new BigDecimal("50.00"), (short) 30, (short) 2);
    assertThatThrownBy(() -> service.updateMySettings(sum100, ownerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
  }

  @Test
  @DisplayName("TC-TYPE-01 ACCESSORY booking persists optional identity fields and accepts ACCESSORY checklist")
  void tcType01_accessoryBookingAndConditionReport_succeeds() {
    ConsignmentLabSettings settings = acceptingSettings((short) 30, (short) 2);
    when(filmLabService.getLabForOrdering(LAB_ID))
        .thenReturn(new OrderingFilmLabResponse(LAB_ID, OWNER_ID, "Lab B", true));
    when(settingsRepository.findByFilmLabIdForUpdate(LAB_ID)).thenReturn(Optional.of(settings));
    when(systemParameterService.getInteger(SystemParameterKey.CONSIGNMENT_MAX_PENDING_BOOKINGS))
        .thenReturn(5);
    when(bookingRepository.countBySellerAccountIdAndStatus(
            SELLER_ID, ConsignmentBookingStatus.BOOKED))
        .thenReturn(0L);
    when(filmLabService.getMyProfile(OWNER_ID)).thenReturn(emptyHoursProfile());
    when(bookingRepository.countByFilmLabIdAndSlotStartAtAndStatusIn(anyLong(), any(), any()))
        .thenReturn(0L);
    when(bookingRepository.save(any(ConsignmentBooking.class)))
        .thenAnswer(
            inv -> {
              ConsignmentBooking b = inv.getArgument(0);
              ReflectionTestUtils.setField(b, "id", 150L);
              return b;
            });
    when(itemRepository.save(any(ConsignmentItem.class)))
        .thenAnswer(
            inv -> {
              ConsignmentItem i = inv.getArgument(0);
              ReflectionTestUtils.setField(i, "id", 250L);
              return i;
            });

    CreateConsignmentItemRequest itemReq =
        new CreateConsignmentItemRequest(
            ConsignmentItemType.ACCESSORY,
            "Sekonic L-308X Light Meter",
            "Đo sáng cầm tay còn rất mới, kèm bao da zin hoạt động chuẩn.",
            3_500_000L,
            "Sekonic",
            "L-308X",
            "Flashmate",
            null,
            false);
    ConsignmentBookingResponse bookingRes =
        service.createBooking(
            new CreateConsignmentBookingRequest(LAB_ID, SLOT_10_00_VN, itemReq), sellerAuth);

    assertThat(bookingRes.item().itemType()).isEqualTo(ConsignmentItemType.ACCESSORY);
    assertThat(bookingRes.item().brand()).isEqualTo("Sekonic");
    assertThat(bookingRes.item().modelName()).isEqualTo("L-308X");
    assertThat(bookingRes.item().variant()).isEqualTo("Flashmate");
    assertThat(bookingRes.item().lensMount()).isNull();
    assertThat(bookingRes.item().isComboBundle()).isFalse();

    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);
    ConsignmentBooking booking = new ConsignmentBooking();
    ReflectionTestUtils.setField(booking, "id", 150L);
    booking.setFilmLabId(LAB_ID);
    booking.setSellerAccountId(SELLER_ID);
    ConsignmentItem item = new ConsignmentItem();
    ReflectionTestUtils.setField(item, "id", 250L);
    item.setBooking(booking);
    item.setItemType(ConsignmentItemType.ACCESSORY);
    item.setItemName("Sekonic L-308X Light Meter");
    item.setStatus(ConsignmentItemStatus.AWAITING_INSPECTION);
    when(itemRepository.findByIdWithBooking(250L)).thenReturn(Optional.of(item));
    when(reportRepository.findByConsignmentItemId(250L)).thenReturn(Optional.empty());
    when(reportRepository.save(any(ConditionReport.class)))
        .thenAnswer(
            inv -> {
              ConditionReport r = inv.getArgument(0);
              ReflectionTestUtils.setField(r, "id", 350L);
              return r;
            });
    when(reportCheckRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));
    when(itemPhotoRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));
    when(storageClient.upload(eq(StoragePurpose.CONSIGNMENT_PHOTO), anyString(), any(), anyLong()))
        .thenReturn("consignment/acc-photo.jpg");
    when(storageClient.signedUrl(anyString()))
        .thenReturn(URI.create("https://cdn.test/acc-photo.jpg"));

    RecordConditionReportRequest reportReq =
        new RecordConditionReportRequest(
            ConditionGrade.A,
            ConditionConclusion.ACCEPTED,
            null,
            null,
            null,
            null,
            List.of(
                new ConditionCheckItemRequest(
                    ConditionCheckCode.COSMETIC_CONDITION, ConditionCheckResult.PASS, "Rất đẹp"),
                new ConditionCheckItemRequest(
                    ConditionCheckCode.FUNCTIONALITY, ConditionCheckResult.PASS, "Đo sáng chính xác"),
                new ConditionCheckItemRequest(
                    ConditionCheckCode.COMPATIBILITY_MOUNT,
                    ConditionCheckResult.PASS,
                    "Không dùng ngàm ống kính (phụ kiện độc lập)")));

    ConditionReportResponse reportRes =
        service.recordConditionReport(
            250L,
            reportReq,
            List.of(photo("1.jpg"), photo("2.jpg"), photo("3.jpg"), photo("4.jpg")),
            ownerAuth);

    assertThat(reportRes.checks()).hasSize(3);
    assertThat(reportRes.overallGrade()).isEqualTo(ConditionGrade.A);
  }

  private static ConsignmentLabSettings acceptingSettings(short slotMinutes, short capacity) {
    ConsignmentLabSettings s = new ConsignmentLabSettings();
    s.setFilmLabId(LAB_ID);
    s.setAcceptingConsignments(true);
    s.setSlotMinutes(slotMinutes);
    s.setAppointmentsPerSlot(capacity);
    return s;
  }

  private static FilmLabProfileResponse emptyHoursProfile() {
    return new FilmLabProfileResponse(
        LAB_ID,
        "Lab B",
        null,
        "12 Nguyễn Huệ",
        "Quận 1",
        "TP.HCM",
        null,
        null,
        "lab@test.com",
        "0901234567",
        true,
        (short) 2,
        null,
        null,
        (short) 0,
        List.of(),
        List.of(),
        NOW,
        NOW);
  }

  private static MockMultipartFile photo(String name) {
    return new MockMultipartFile("photos", name, "image/jpeg", new byte[] {1, 2, 3, 4});
  }
}
