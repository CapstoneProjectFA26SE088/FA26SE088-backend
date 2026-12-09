package com.fa26se088.filmlink.service.order.impl;

import com.fa26se088.filmlink.dto.masterdata.response.PrintSizeResponse;
import com.fa26se088.filmlink.dto.order.response.OrderPrintLineResponse;
import com.fa26se088.filmlink.entity.order.FilmRoll;
import com.fa26se088.filmlink.entity.order.OrderPrintLine;
import com.fa26se088.filmlink.entity.order.enums.FilmRollStatus;
import com.fa26se088.filmlink.mapper.order.ServiceOrderMapper;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * UC23, BR-26, BR-63: tính tiền đơn từ các giá đã chụp lúc tạo đơn ({@code film_rolls}, {@code
 * order_print_lines}), không đọc lại bảng giá. Dùng chung cho {@link ServiceOrderServiceImpl} và
 * {@link LabServiceOrderServiceImpl} để chốt giá khi nhận phim, khi cuộn hỏng và cờ {@code
 * billable} khi hiển thị không lệch nhau.
 */
final class OrderPriceCalculator {

  /** Cuộn ở các trạng thái này không làm được: dòng in của cuộn không tính tiền. */
  private static final Set<FilmRollStatus> UNUSABLE_ROLL_STATUSES =
      EnumSet.of(FilmRollStatus.NOT_RECEIVED, FilmRollStatus.DAMAGED);

  private OrderPriceCalculator() {}

  /** UC23: giá một cuộn theo các giá đã chụp lúc tạo đơn. */
  static long rollPrice(FilmRoll roll) {
    return roll.getUnitPriceVnd()
        + roll.getScanOptionPriceVnd()
        + roll.getPushPullSurchargeVnd()
        + roll.getExpressSurchargeVnd();
  }

  /**
   * UC23, BR-26, BR-63: giá chốt của đơn.
   *
   * <pre>
   * finalTotal = Σ giá cuộn RECEIVED
   *            + Σ amount_vnd của dòng in có film_roll_id = cuộn RECEIVED
   *            + Σ amount_vnd của dòng in cả đơn (film_roll_id NULL), chỉ khi còn ≥ 1 cuộn RECEIVED
   * </pre>
   */
  static long finalTotal(List<FilmRoll> rolls, List<OrderPrintLine> printLines) {
    Set<Long> receivedRollIds =
        rolls.stream()
            .filter(roll -> roll.getStatus() == FilmRollStatus.RECEIVED)
            .map(FilmRoll::getId)
            .collect(Collectors.toSet());
    long total =
        rolls.stream()
            .filter(roll -> roll.getStatus() == FilmRollStatus.RECEIVED)
            .mapToLong(OrderPriceCalculator::rollPrice)
            .sum();
    for (OrderPrintLine line : printLines) {
      boolean counted =
          line.getFilmRollId() == null
              ? !receivedRollIds.isEmpty()
              : receivedRollIds.contains(line.getFilmRollId());
      if (counted) {
        total += line.getAmountVnd();
      }
    }
    return total;
  }

  /**
   * BR-63: dòng in có được tính tiền không, tính lúc đọc. Dòng của một cuộn: cuộn chưa ở {@code
   * NOT_RECEIVED} / {@code DAMAGED}. Dòng cả đơn: còn ít nhất một cuộn như vậy. Sau khi lab nhận
   * phim (mọi cuộn đã là RECEIVED / NOT_RECEIVED / DAMAGED) quy tắc này khớp {@link #finalTotal}.
   */
  static boolean isBillable(OrderPrintLine line, List<FilmRoll> rolls) {
    if (line.getFilmRollId() == null) {
      return rolls.stream().anyMatch(OrderPriceCalculator::isUsable);
    }
    return rolls.stream()
        .filter(roll -> roll.getId().equals(line.getFilmRollId()))
        .anyMatch(OrderPriceCalculator::isUsable);
  }

  /** BR-63: tổng tiền các dòng in có {@code billable = true}. */
  static long billablePrintSubtotal(List<OrderPrintLine> printLines, List<FilmRoll> rolls) {
    return printLines.stream()
        .filter(line -> isBillable(line, rolls))
        .mapToLong(OrderPrintLine::getAmountVnd)
        .sum();
  }

  /**
   * BR-63: các dòng in cho response chi tiết đơn (Photographer và lab).
   *
   * @param sizes {@code printSizeId →} khổ in, đọc gộp một lần qua domain masterdata
   */
  static List<OrderPrintLineResponse> printLineResponses(
      List<OrderPrintLine> printLines,
      List<FilmRoll> rolls,
      Map<Long, PrintSizeResponse> sizes,
      ServiceOrderMapper mapper) {
    Map<Long, FilmRoll> rollsById =
        rolls.stream().collect(Collectors.toMap(FilmRoll::getId, Function.identity()));
    return printLines.stream()
        .map(
            line -> {
              FilmRoll roll =
                  line.getFilmRollId() == null ? null : rollsById.get(line.getFilmRollId());
              return mapper.toPrintLineResponse(
                  line,
                  roll == null ? null : roll.getRollSequence(),
                  sizes.get(line.getPrintSizeId()),
                  isBillable(line, rolls));
            })
        .toList();
  }

  private static boolean isUsable(FilmRoll roll) {
    return !UNUSABLE_ROLL_STATUSES.contains(roll.getStatus());
  }
}
