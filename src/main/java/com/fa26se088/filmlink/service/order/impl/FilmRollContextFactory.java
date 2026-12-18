package com.fa26se088.filmlink.service.order.impl;

import com.fa26se088.filmlink.dto.masterdata.response.FilmFormatResponse;
import com.fa26se088.filmlink.dto.masterdata.response.FilmProcessResponse;
import com.fa26se088.filmlink.dto.masterdata.response.FilmStockResponse;
import com.fa26se088.filmlink.dto.order.response.FilmRollCatalogItemResponse;
import com.fa26se088.filmlink.dto.order.response.FilmRollContextResponse;
import com.fa26se088.filmlink.dto.order.response.FilmRollStockResponse;
import com.fa26se088.filmlink.dto.order.response.FilmRollWarningCode;
import com.fa26se088.filmlink.dto.order.response.FilmRollWarningResponse;
import com.fa26se088.filmlink.dto.order.response.FilmType;
import com.fa26se088.filmlink.dto.order.response.FilmTypeSource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * UC20, UC22 (N-05): toàn bộ quy tắc dựng {@link FilmRollContextResponse}. Hàm thuần, tất định,
 * không truy vấn; báo giá, tạo đơn và chi tiết đơn dùng chung (qua {@link FilmRollContextLoader})
 * để ba nơi không lệch nhau.
 */
final class FilmRollContextFactory {

  /** Giới hạn push của {@code ck_film_rolls_push_pull}: không gợi ý mức khách không đặt được. */
  private static final int MAX_PUSH_STOPS = 3;

  /** Chụp vượt ISO danh định từ mức này trở lên mới xét cảnh báo thiếu sáng. */
  private static final BigDecimal UNDEREXPOSED_THRESHOLD = new BigDecimal("0.7");

  private FilmRollContextFactory() {}

  /**
   * @param stock dòng phim trong danh mục; {@code null} khi khách gõ tên tự do
   * @param stockDefaultProcess quy trình mặc định của {@code stock}; {@code null} khi {@code stock}
   *     là {@code null}
   * @param stockNameText tên khách gõ tự do; {@code null} khi chọn từ danh mục
   * @param process quy trình của cuộn (theo gói)
   */
  static FilmRollContextResponse create(
      FilmStockResponse stock,
      FilmProcessResponse stockDefaultProcess,
      String stockNameText,
      FilmFormatResponse format,
      FilmProcessResponse process,
      Short shootingIso,
      short pushPullStops) {
    FilmProcessResponse typeProcess = stock == null ? process : stockDefaultProcess;
    FilmType filmType = filmType(typeProcess.code());
    BigDecimal isoOffset = isoOffsetStops(shootingIso, stock == null ? null : stock.iso());
    boolean crossProcess = stock != null && !stockDefaultProcess.id().equals(process.id());

    List<FilmRollWarningResponse> warnings = new ArrayList<>();
    if (crossProcess) {
      warnings.add(crossProcessWarning(stock.stockName(), filmType, stockDefaultProcess, process));
    }
    if (isoOffset != null && isoOffset.compareTo(UNDEREXPOSED_THRESHOLD) >= 0) {
      int neededStops = isoOffset.setScale(0, RoundingMode.HALF_UP).intValue();
      if (pushPullStops < neededStops) {
        warnings.add(
            new FilmRollWarningResponse(
                FilmRollWarningCode.UNDEREXPOSED_NOT_PUSHED,
                underexposedMessage(shootingIso, stock.iso(), neededStops, pushPullStops)));
      }
    }
    if (stock == null) {
      warnings.add(
          new FilmRollWarningResponse(
              FilmRollWarningCode.FREE_TEXT_STOCK,
              "Dòng phim gõ tay, chưa có trong danh mục: hệ thống không kiểm được ISO và quy"
                  + " trình."));
    }

    return new FilmRollContextResponse(
        stock == null ? stockNameText : stock.manufacturer() + " " + stock.stockName(),
        stock == null
            ? null
            : new FilmRollStockResponse(
                stock.id(), stock.manufacturer(), stock.stockName(), stock.iso()),
        stock == null ? stockNameText : null,
        new FilmRollCatalogItemResponse(format.id(), format.code(), format.displayName()),
        new FilmRollCatalogItemResponse(process.id(), process.code(), process.displayName()),
        filmType,
        filmTypeLabel(filmType, typeProcess),
        stock == null ? FilmTypeSource.PROCESS : FilmTypeSource.STOCK,
        shootingIso,
        pushPullStops,
        pushPullStops == 0 ? "Tráng chuẩn" : signedStops(pushPullStops),
        isoOffset,
        crossProcess,
        List.copyOf(warnings));
  }

  /**
   * Hai mức: tổ hợp làm hỏng phim hoặc hoá chất của lab → {@code INCOMPATIBLE_PROCESS} (bị chặn
   * khi tạo đơn); mọi tổ hợp lệch khác, kể cả quy trình Admin thêm sau → {@code CROSS_PROCESS}.
   */
  private static FilmRollWarningResponse crossProcessWarning(
      String stockName,
      FilmType filmType,
      FilmProcessResponse defaultProcess,
      FilmProcessResponse process) {
    String code = process.code();
    boolean bleachedColorProcess = "C41".equals(code) || "E6".equals(code);
    boolean silverFilm = filmType == FilmType.BW_NEGATIVE || filmType == FilmType.BW_REVERSAL;
    if (silverFilm && (bleachedColorProcess || "ECN2".equals(code))) {
      return new FilmRollWarningResponse(
          FilmRollWarningCode.INCOMPATIBLE_PROCESS,
          ("%s là phim đen trắng truyền thống: bước tẩy của %s loại bỏ bạc nên phim gần như mất"
                  + " hết hình. Hãy chọn gói B&W.")
              .formatted(stockName, process.displayName()));
    }
    if (filmType == FilmType.MOTION_PICTURE_NEGATIVE && bleachedColorProcess) {
      return new FilmRollWarningResponse(
          FilmRollWarningCode.INCOMPATIBLE_PROCESS,
          ("%s là phim điện ảnh ECN-2 có lớp remjet, làm bẩn hoá chất %s của lab. Hãy chọn gói"
                  + " ECN-2.")
              .formatted(stockName, process.displayName()));
    }

    boolean colorFilm = filmType == FilmType.COLOR_NEGATIVE || filmType == FilmType.COLOR_REVERSAL;
    String message;
    if (filmType == FilmType.COLOR_REVERSAL && "C41".equals(code)) {
      message =
          "%s là phim slide (E-6), tráng C-41 là cross-process có chủ đích: màu bão hoà, tương phản mạnh, ám màu."
              .formatted(stockName);
    } else if (filmType == FilmType.COLOR_NEGATIVE && "E6".equals(code)) {
      message =
          "%s là phim âm bản màu (C-41), tráng E-6 cho ra dương bản ám màu, tương phản cao."
              .formatted(stockName);
    } else if (colorFilm && "BW".equals(code)) {
      message =
          "%s là phim màu, tráng B&W chỉ cho âm bản đen trắng đặc, mất toàn bộ màu."
              .formatted(stockName);
    } else {
      message =
          "%s thường tráng %s, đơn này tráng %s: kết quả khác thường."
              .formatted(stockName, defaultProcess.displayName(), process.displayName());
    }
    return new FilmRollWarningResponse(FilmRollWarningCode.CROSS_PROCESS, message);
  }

  private static FilmType filmType(String processCode) {
    return switch (processCode) {
      case "C41" -> FilmType.COLOR_NEGATIVE;
      case "E6" -> FilmType.COLOR_REVERSAL;
      case "BW" -> FilmType.BW_NEGATIVE;
      case "BW_REVERSAL" -> FilmType.BW_REVERSAL;
      case "ECN2" -> FilmType.MOTION_PICTURE_NEGATIVE;
      default -> FilmType.OTHER;
    };
  }

  private static String filmTypeLabel(FilmType filmType, FilmProcessResponse process) {
    return switch (filmType) {
      case COLOR_NEGATIVE -> "Phim âm bản màu";
      case COLOR_REVERSAL -> "Phim dương bản màu (slide)";
      case BW_NEGATIVE -> "Phim âm bản đen trắng";
      case BW_REVERSAL -> "Phim dương bản đen trắng";
      case MOTION_PICTURE_NEGATIVE -> "Phim điện ảnh âm bản màu (ECN-2)";
      case OTHER -> process.displayName();
    };
  }

  private static BigDecimal isoOffsetStops(Short shootingIso, Short nominalIso) {
    if (shootingIso == null || nominalIso == null) {
      return null;
    }
    double stops = Math.log((double) shootingIso / nominalIso) / Math.log(2);
    return BigDecimal.valueOf(stops).setScale(1, RoundingMode.HALF_UP);
  }

  private static String underexposedMessage(
      short shootingIso, short nominalIso, int neededStops, short pushPullStops) {
    String advice;
    if (neededStops <= MAX_PUSH_STOPS) {
      advice = "Cân nhắc " + signedStops(neededStops) + ".";
    } else if (pushPullStops < MAX_PUSH_STOPS) {
      advice = "Cân nhắc " + signedStops(MAX_PUSH_STOPS) + " (mức tối đa).";
    } else {
      advice = "Đây đã là mức push tối đa.";
    }
    return ("Chụp ở ISO %d, cao hơn ISO danh định %d khoảng %d stop, nhưng chỉ yêu cầu %s: ảnh có"
            + " thể thiếu sáng. %s")
        .formatted(shootingIso, nominalIso, neededStops, signedStops(pushPullStops), advice);
  }

  /** {@code "Push +2"}, {@code "Push +0"}, {@code "Pull −1"} (dấu trừ U+2212). */
  private static String signedStops(int stops) {
    return stops < 0 ? "Pull −" + -stops : "Push +" + stops;
  }
}
