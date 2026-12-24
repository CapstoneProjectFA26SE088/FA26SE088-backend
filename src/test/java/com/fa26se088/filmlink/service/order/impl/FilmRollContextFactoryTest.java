package com.fa26se088.filmlink.service.order.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.fa26se088.filmlink.dto.masterdata.response.FilmFormatResponse;
import com.fa26se088.filmlink.dto.masterdata.response.FilmProcessResponse;
import com.fa26se088.filmlink.dto.masterdata.response.FilmStockResponse;
import com.fa26se088.filmlink.dto.order.response.FilmRollContextResponse;
import com.fa26se088.filmlink.dto.order.response.FilmRollWarningCode;
import com.fa26se088.filmlink.dto.order.response.FilmRollWarningResponse;
import com.fa26se088.filmlink.dto.order.response.FilmType;
import com.fa26se088.filmlink.dto.order.response.FilmTypeSource;
import com.fa26se088.filmlink.entity.masterdata.enums.CatalogStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** UC20, UC22 (N-05): quy tắc dựng thông tin cuộn phim, không cần Spring hay DB. */
class FilmRollContextFactoryTest {

  private static final FilmProcessResponse C41 = process(1L, "C41", "C-41");
  private static final FilmProcessResponse E6 = process(2L, "E6", "E-6");
  private static final FilmFormatResponse F120 =
      new FilmFormatResponse(2L, "120", "120", null, CatalogStatus.ACTIVE);
  private static final FilmStockResponse PORTRA = stock(2L, "Kodak", "Portra 400", 400, C41);
  private static final FilmStockResponse E100 = stock(8L, "Kodak", "Ektachrome E100", 100, E6);
  private static final FilmStockResponse XP2 = stock(27L, "Ilford", "XP2 Super", 400, C41);

  @ParameterizedTest(name = "Func105-UTCID01 [{index}] {0} -> {1}")
  @CsvSource({
    "C41, COLOR_NEGATIVE, Phim âm bản màu",
    "E6, COLOR_REVERSAL, Phim dương bản màu (slide)",
    "BW, BW_NEGATIVE, Phim âm bản đen trắng",
    "BW_REVERSAL, BW_REVERSAL, Phim dương bản đen trắng",
    "ECN2, MOTION_PICTURE_NEGATIVE, Phim điện ảnh âm bản màu (ECN-2)",
    "RA4, OTHER, Quy trình RA4"
  })
  @DisplayName("Func105-UTCID01 create derives film type and label from process code (6 codes)")
  void filmTypeFollowsProcessCode(String code, FilmType expected, String label) {
    FilmProcessResponse process = process(9L, code, "Quy trình " + code);

    FilmRollContextResponse fromStock =
        FilmRollContextFactory.create(
            stock(1L, "Hãng", "Phim", 100, process), process, null, F120, process, null, (short) 0);
    FilmRollContextResponse fromProcess =
        FilmRollContextFactory.create(null, null, "Phim lạ", F120, process, null, (short) 0);

    assertThat(fromStock.filmType()).isEqualTo(expected);
    assertThat(fromStock.filmTypeLabel()).isEqualTo(label);
    assertThat(fromStock.filmTypeSource()).isEqualTo(FilmTypeSource.STOCK);
    assertThat(fromProcess.filmType()).isEqualTo(expected);
    assertThat(fromProcess.filmTypeLabel()).isEqualTo(label);
    assertThat(fromProcess.filmTypeSource()).isEqualTo(FilmTypeSource.PROCESS);
  }

  @Test
  @DisplayName(
      "Func105-UTCID02 create displayName is maker + name for catalog, raw text for free text")
  void displayName() {
    FilmRollContextResponse catalog = portra(800, 1);
    assertThat(catalog.displayName()).isEqualTo("Kodak Portra 400");
    assertThat(catalog.filmStock().manufacturer()).isEqualTo("Kodak");
    assertThat(catalog.filmStock().name()).isEqualTo("Portra 400");
    assertThat(catalog.filmStock().nominalIso()).isEqualTo((short) 400);
    assertThat(catalog.filmStockNameText()).isNull();
    assertThat(catalog.format().code()).isEqualTo("120");
    assertThat(catalog.process().displayName()).isEqualTo("C-41");

    FilmRollContextResponse freeText = freeText("Phim cuộn tay", 800);
    assertThat(freeText.displayName()).isEqualTo("Phim cuộn tay");
    assertThat(freeText.filmStock()).isNull();
    assertThat(freeText.filmStockNameText()).isEqualTo("Phim cuộn tay");
  }

  @ParameterizedTest(name = "Func105-UTCID03 [{index}] {0} -> {1}")
  @CsvSource({"2, Push +2", "-1, Pull −1", "0, Tráng chuẩn"})
  @DisplayName("Func105-UTCID03 create pushPullLabel for push, pull and normal development")
  void pushPullLabel(int stops, String expected) {
    FilmRollContextResponse film = portra(null, stops);

    assertThat(film.pushPullLabel()).isEqualTo(expected);
    assertThat(film.pushPullStops()).isEqualTo((short) stops);
  }

  @Test
  @DisplayName(
      "Func105-UTCID04 create isoOffsetStops = log2(shooting/nominal), null when ISO missing")
  void isoOffsetStops() {
    assertThat(portra(1600, 2).isoOffsetStops()).hasToString("2.0");
    assertThat(portra(200, 0).isoOffsetStops()).hasToString("-1.0");
    assertThat(portra(400, 0).isoOffsetStops()).hasToString("0.0");
    assertThat(portra(500, 0).isoOffsetStops()).hasToString("0.3");
    assertThat(portra(null, 0).isoOffsetStops()).isNull();
    assertThat(freeText("Phim lạ", 800).isoOffsetStops()).isNull();
  }

  @Test
  @DisplayName("Func105-UTCID05 create warns UNDEREXPOSED_NOT_PUSHED only when push is not enough")
  void underexposedNotPushed() {
    assertThat(portra(1600, 0).warnings())
        .containsExactly(
            new FilmRollWarningResponse(
                FilmRollWarningCode.UNDEREXPOSED_NOT_PUSHED,
                "Chụp ở ISO 1600, cao hơn ISO danh định 400 khoảng 2 stop, nhưng chỉ yêu cầu Push"
                    + " +0: ảnh có thể thiếu sáng. Cân nhắc Push +2."));
    assertThat(portra(1600, 1).warnings())
        .extracting(FilmRollWarningResponse::code)
        .containsExactly(FilmRollWarningCode.UNDEREXPOSED_NOT_PUSHED);
    assertThat(portra(1600, 2).warnings()).isEmpty();
    assertThat(portra(200, 0).warnings()).isEmpty();
  }

  @Test
  @DisplayName("Func105-UTCID06 create underexposed threshold is exactly 0.7 stop")
  void underexposedThreshold() {
    assertThat(portra(600, 0).isoOffsetStops()).hasToString("0.6");
    assertThat(portra(600, 0).warnings()).isEmpty();
    assertThat(portra(650, 0).isoOffsetStops()).hasToString("0.7");
    assertThat(portra(650, 0).warnings()).hasSize(1);
  }

  @Test
  @DisplayName("Func105-UTCID07 create never advises more than Push +3 when 4 stops under")
  void underexposedBeyondMaxPush() {
    assertThat(portra(6400, 0).warnings().getFirst().message())
        .contains("khoảng 4 stop")
        .endsWith("Cân nhắc Push +3 (mức tối đa).");
    assertThat(portra(6400, 3).warnings().getFirst().message())
        .endsWith("Đây đã là mức push tối đa.");
  }

  @Test
  @DisplayName("Func105-UTCID08 create flags E100 in C-41 as CROSS_PROCESS, not Portra or XP2")
  void crossProcess() {
    FilmRollContextResponse e100 =
        FilmRollContextFactory.create(E100, E6, null, F120, C41, null, (short) 0);
    assertThat(e100.crossProcess()).isTrue();
    assertThat(e100.filmType()).isEqualTo(FilmType.COLOR_REVERSAL);
    assertThat(e100.process().code()).isEqualTo("C41");
    assertThat(e100.warnings())
        .containsExactly(
            new FilmRollWarningResponse(
                FilmRollWarningCode.CROSS_PROCESS,
                "Ektachrome E100 là phim slide (E-6), tráng C-41 là cross-process có chủ đích: màu"
                    + " bão hoà, tương phản mạnh, ám màu."));

    assertThat(portra(null, 0).crossProcess()).isFalse();
    assertThat(portra(null, 0).warnings()).isEmpty();

    FilmRollContextResponse xp2 =
        FilmRollContextFactory.create(XP2, C41, null, F120, C41, null, (short) 0);
    assertThat(xp2.crossProcess()).isFalse();
    assertThat(xp2.warnings()).isEmpty();
  }

  @ParameterizedTest(name = "Func105-UTCID09 [{index}] {0} -> {1}")
  @CsvSource(
      delimiter = '|',
      value = {
        "C41 | E6 | Phim X là phim âm bản màu (C-41), tráng E-6 cho ra dương bản ám màu, tương phản cao.",
        "C41 | BW | Phim X là phim màu, tráng B&W chỉ cho âm bản đen trắng đặc, mất toàn bộ màu.",
        "E6 | BW | Phim X là phim màu, tráng B&W chỉ cho âm bản đen trắng đặc, mất toàn bộ màu.",
        "C41 | ECN2 | Phim X thường tráng C-41, đơn này tráng ECN-2: kết quả khác thường.",
        "BW | BW_REVERSAL | Phim X thường tráng B&W, đơn này tráng B&W Reversal: kết quả khác thường.",
        "ECN2 | BW | Phim X thường tráng ECN-2, đơn này tráng B&W: kết quả khác thường.",
        "BW | RA4 | Phim X thường tráng B&W, đơn này tráng RA-4: kết quả khác thường.",
        "RA4 | C41 | Phim X thường tráng RA-4, đơn này tráng C-41: kết quả khác thường."
      })
  @DisplayName("Func105-UTCID09 create gives CROSS_PROCESS with a message for each direction")
  void crossProcessNeedsConfirmation(String defaultCode, String processCode, String message) {
    assertCrossProcess(defaultCode, processCode, FilmRollWarningCode.CROSS_PROCESS, message);
  }

  @ParameterizedTest(name = "Func105-UTCID10 [{index}] {0} -> {1}")
  @CsvSource({
    "BW, C41, C-41",
    "BW, E6, E-6",
    "BW, ECN2, ECN-2",
    "BW_REVERSAL, C41, C-41",
    "BW_REVERSAL, E6, E-6",
    "BW_REVERSAL, ECN2, ECN-2"
  })
  @DisplayName("Func105-UTCID10 create gives INCOMPATIBLE_PROCESS for B&W film in C-41/E-6/ECN-2")
  void silverFilmInColorProcess_isIncompatible(
      String defaultCode, String processCode, String processName) {
    assertCrossProcess(
        defaultCode,
        processCode,
        FilmRollWarningCode.INCOMPATIBLE_PROCESS,
        "Phim X là phim đen trắng truyền thống: bước tẩy của "
            + processName
            + " loại bỏ bạc nên phim gần như mất hết hình. Hãy chọn gói B&W.");
  }

  @ParameterizedTest(name = "Func105-UTCID11 [{index}] ECN2 -> {0}")
  @CsvSource({"C41, C-41", "E6, E-6"})
  @DisplayName("Func105-UTCID11 create gives INCOMPATIBLE_PROCESS for ECN-2 film in C-41/E-6")
  void motionPictureFilmInStillProcess_isIncompatible(String processCode, String processName) {
    assertCrossProcess(
        "ECN2",
        processCode,
        FilmRollWarningCode.INCOMPATIBLE_PROCESS,
        "Phim X là phim điện ảnh ECN-2 có lớp remjet, làm bẩn hoá chất "
            + processName
            + " của lab. Hãy chọn gói ECN-2.");
  }

  @Test
  @DisplayName("Func105-UTCID12 create warns FREE_TEXT_STOCK and no cross-process for free text")
  void freeTextStock() {
    FilmRollContextResponse film = freeText("Ektachrome gì đó", 1600);

    assertThat(film.crossProcess()).isFalse();
    assertThat(film.warnings())
        .containsExactly(
            new FilmRollWarningResponse(
                FilmRollWarningCode.FREE_TEXT_STOCK,
                "Dòng phim gõ tay, chưa có trong danh mục: hệ thống không kiểm được ISO và quy"
                    + " trình."));
  }

  @Test
  @DisplayName("Func105-UTCID13 create is deterministic and keeps warning order")
  void deterministic() {
    FilmRollContextResponse first =
        FilmRollContextFactory.create(E100, E6, null, F120, C41, (short) 400, (short) 0);
    FilmRollContextResponse second =
        FilmRollContextFactory.create(E100, E6, null, F120, C41, (short) 400, (short) 0);

    assertThat(second).isEqualTo(first);
    assertThat(first.warnings())
        .extracting(FilmRollWarningResponse::code)
        .containsExactly(
            FilmRollWarningCode.CROSS_PROCESS, FilmRollWarningCode.UNDEREXPOSED_NOT_PUSHED);
  }

  @Test
  @DisplayName("Func105-UTCID14 create with 3 stops under and Push +3 (max) has no warning")
  void exactlyThreeStopsPushedThreeHasNoWarning() {
    FilmRollContextResponse film = portra(3200, 3);

    assertThat(film.isoOffsetStops()).hasToString("3.0");
    assertThat(film.pushPullLabel()).isEqualTo("Push +3");
    assertThat(film.warnings()).isEmpty();
  }

  @Test
  @DisplayName("Func105-UTCID15 create free text without shooting ISO: offset null, 1 warning")
  void freeTextWithoutIsoHasOnlyFreeTextWarning() {
    FilmRollContextResponse film =
        FilmRollContextFactory.create(null, null, "Phim lạ", F120, C41, null, (short) 0);

    assertThat(film.isoOffsetStops()).isNull();
    assertThat(film.shootingIso()).isNull();
    assertThat(film.filmTypeSource()).isEqualTo(FilmTypeSource.PROCESS);
    assertThat(film.warnings())
        .extracting(FilmRollWarningResponse::code)
        .containsExactly(FilmRollWarningCode.FREE_TEXT_STOCK);
  }

  private static void assertCrossProcess(
      String defaultCode, String processCode, FilmRollWarningCode code, String message) {
    FilmProcessResponse defaultProcess = catalogProcess(defaultCode);
    FilmRollContextResponse film =
        FilmRollContextFactory.create(
            stock(1L, "Hãng", "Phim X", 400, defaultProcess),
            defaultProcess,
            null,
            F120,
            catalogProcess(processCode),
            null,
            (short) 0);

    assertThat(film.crossProcess()).isTrue();
    assertThat(film.warnings()).containsExactly(new FilmRollWarningResponse(code, message));
  }

  private static FilmProcessResponse catalogProcess(String code) {
    return switch (code) {
      case "C41" -> C41;
      case "E6" -> E6;
      case "BW" -> process(3L, code, "B&W");
      case "ECN2" -> process(4L, code, "ECN-2");
      case "BW_REVERSAL" -> process(5L, code, "B&W Reversal");
      default -> process(6L, code, "RA-4");
    };
  }

  private static FilmRollContextResponse portra(Integer shootingIso, int stops) {
    return FilmRollContextFactory.create(
        PORTRA,
        C41,
        null,
        F120,
        C41,
        shootingIso == null ? null : shootingIso.shortValue(),
        (short) stops);
  }

  private static FilmRollContextResponse freeText(String name, int shootingIso) {
    return FilmRollContextFactory.create(
        null, null, name, F120, C41, (short) shootingIso, (short) 0);
  }

  private static FilmProcessResponse process(Long id, String code, String displayName) {
    return new FilmProcessResponse(id, code, displayName, null, CatalogStatus.ACTIVE);
  }

  private static FilmStockResponse stock(
      Long id, String manufacturer, String name, int iso, FilmProcessResponse defaultProcess) {
    return new FilmStockResponse(
        id,
        name,
        manufacturer,
        (short) iso,
        defaultProcess.id(),
        defaultProcess.displayName(),
        CatalogStatus.ACTIVE);
  }
}
