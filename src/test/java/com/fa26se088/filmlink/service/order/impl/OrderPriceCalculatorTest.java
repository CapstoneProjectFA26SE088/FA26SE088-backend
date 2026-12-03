package com.fa26se088.filmlink.service.order.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.fa26se088.filmlink.entity.order.FilmRoll;
import com.fa26se088.filmlink.entity.order.OrderPrintLine;
import com.fa26se088.filmlink.entity.order.enums.FilmRollStatus;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** BR-26, BR-63: giá chốt gồm tiền cuộn RECEIVED và tiền in tương ứng. */
class OrderPriceCalculatorTest {

  @Test
  @DisplayName("B1-20 cuộn hỏng: dòng in của cuộn đó không tính, dòng in cả đơn vẫn tính")
  void damagedRollExcludesItsPrintLine() {
    FilmRoll first = roll(1L, FilmRollStatus.DAMAGED);
    FilmRoll second = roll(2L, FilmRollStatus.RECEIVED);
    List<FilmRoll> rolls = List.of(first, second);
    OrderPrintLine ofFirst = line(1L, 100_000);
    OrderPrintLine ofSecond = line(2L, 50_000);
    OrderPrintLine wholeOrder = line(null, 24_000);
    List<OrderPrintLine> lines = List.of(ofFirst, ofSecond, wholeOrder);

    assertThat(OrderPriceCalculator.finalTotal(rolls, lines)).isEqualTo(110_000 + 50_000 + 24_000);
    assertThat(OrderPriceCalculator.isBillable(ofFirst, rolls)).isFalse();
    assertThat(OrderPriceCalculator.isBillable(ofSecond, rolls)).isTrue();
    assertThat(OrderPriceCalculator.isBillable(wholeOrder, rolls)).isTrue();
    assertThat(OrderPriceCalculator.billablePrintSubtotal(lines, rolls)).isEqualTo(74_000);
  }

  @Test
  @DisplayName("B1-20 không còn cuộn RECEIVED: dòng in cả đơn không tính tiền")
  void noReceivedRollExcludesWholeOrderLine() {
    List<FilmRoll> rolls =
        List.of(roll(1L, FilmRollStatus.DAMAGED), roll(2L, FilmRollStatus.NOT_RECEIVED));
    OrderPrintLine wholeOrder = line(null, 24_000);

    assertThat(OrderPriceCalculator.finalTotal(rolls, List.of(wholeOrder))).isZero();
    assertThat(OrderPriceCalculator.isBillable(wholeOrder, rolls)).isFalse();
  }

  @Test
  @DisplayName("B1-20 đơn chưa nhận phim: mọi dòng in đều billable")
  void declaredRollsAreBillable() {
    List<FilmRoll> rolls = List.of(roll(1L, FilmRollStatus.DECLARED));
    List<OrderPrintLine> lines = List.of(line(1L, 100_000), line(null, 24_000));

    assertThat(OrderPriceCalculator.billablePrintSubtotal(lines, rolls)).isEqualTo(124_000);
  }

  /** Cuộn 60.000 + scan 50.000 = 110.000. */
  private static FilmRoll roll(Long id, FilmRollStatus status) {
    FilmRoll roll = new FilmRoll();
    ReflectionTestUtils.setField(roll, "id", id);
    roll.setUnitPriceVnd(60_000L);
    roll.setScanOptionPriceVnd(50_000L);
    roll.setPushPullSurchargeVnd(0L);
    roll.setExpressSurchargeVnd(0L);
    roll.setStatus(status);
    return roll;
  }

  private static OrderPrintLine line(Long filmRollId, long amountVnd) {
    OrderPrintLine line = new OrderPrintLine();
    line.setFilmRollId(filmRollId);
    line.setAmountVnd(amountVnd);
    return line;
  }
}
