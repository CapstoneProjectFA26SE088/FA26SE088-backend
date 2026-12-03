package com.fa26se088.filmlink.dto.common.profile;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** BR-71: khoảng giá trị, kẹp và kiểm profile (UC77, B1-09). */
class ProfileValidatorTest {

  @Test
  @DisplayName("B1-09 BR-71 kẹp từng trường: 180 → 100, -300 → -100, density 3.7 → 2.0, cyan 80 → 50")
  void clamp_clampsEveryField() {
    ScanPrintProfile raw =
        new ScanPrintProfile(
            new ScanProfile(180, -300, 101, -101, new BigDecimal("3.7")),
            new PrintProfile(150, 80, -80, 51, PaperSurface.MATTE));

    ScanPrintProfile clamped = ProfileValidator.clamp(raw);

    assertThat(clamped.scan().temperature()).isEqualTo(100);
    assertThat(clamped.scan().tint()).isEqualTo(-100);
    assertThat(clamped.scan().saturation()).isEqualTo(100);
    assertThat(clamped.scan().contrast()).isEqualTo(-100);
    assertThat(clamped.scan().density()).isEqualByComparingTo("2.0");
    assertThat(clamped.print().brightness()).isEqualTo(100);
    assertThat(clamped.print().cyan()).isEqualTo(50);
    assertThat(clamped.print().magenta()).isEqualTo(-50);
    assertThat(clamped.print().yellow()).isEqualTo(50);
    assertThat(clamped.print().paperSurface()).isEqualTo(PaperSurface.MATTE);
    assertThat(ProfileValidator.clampedFields(raw))
        .containsExactly(
            "temperature", "tint", "saturation", "contrast", "density", "brightness", "cyan",
            "magenta", "yellow");
  }

  @Test
  @DisplayName("B1-09 BR-71 density làm tròn 0.1, -2.66 → -2.0; paperSurface null → LUSTRE")
  void clamp_roundsDensityAndDefaultsPaper() {
    ScanPrintProfile clamped =
        ProfileValidator.clamp(
            new ScanPrintProfile(
                new ScanProfile(10, 0, 0, 0, new BigDecimal("0.26")),
                new PrintProfile(0, 0, 0, 0, null)));
    assertThat(clamped.scan().density()).isEqualByComparingTo("0.3");
    assertThat(clamped.print().paperSurface()).isEqualTo(PaperSurface.LUSTRE);

    assertThat(
            ProfileValidator.clamp(
                    new ScanPrintProfile(
                        new ScanProfile(0, 0, 0, 0, new BigDecimal("-2.66")), null))
                .scan()
                .density())
        .isEqualByComparingTo("-2.0");
  }

  @Test
  @DisplayName("B1-09 BR-71 profile trung tính: mọi giá trị 0, giấy LUSTRE; null → trung tính")
  void neutral() {
    ScanPrintProfile neutral = ProfileValidator.NEUTRAL;
    assertThat(neutral.scan())
        .isEqualTo(new ScanProfile(0, 0, 0, 0, BigDecimal.ZERO.setScale(1)));
    assertThat(neutral.print()).isEqualTo(new PrintProfile(0, 0, 0, 0, PaperSurface.LUSTRE));
    assertThat(ProfileValidator.clamp(null)).isEqualTo(neutral);
    assertThat(ProfileValidator.violations(neutral)).isEmpty();
  }

  @Test
  @DisplayName("B1-09 BR-71 kiểm profile lab nhập tay: ngoài khoảng / density lệch bước / thiếu giấy là lỗi")
  void violations_reportsOutOfRange() {
    Map<String, String> errors =
        ProfileValidator.violations(
            new ScanPrintProfile(
                new ScanProfile(101, 0, 0, 0, new BigDecimal("0.15")),
                new PrintProfile(0, 51, 0, 0, null)));

    assertThat(errors)
        .containsOnlyKeys("scan.temperature", "scan.density", "print.cyan", "print.paperSurface");
    assertThat(ProfileValidator.violations(new ScanPrintProfile(null, null)))
        .containsOnlyKeys("scan", "print");
  }

  @Test
  @DisplayName("B1-09 BR-71 khoảng giá trị cho slider: scan ±100, density ±2.0 bước 0.1, CMY ±50")
  void ranges() {
    assertThat(ProfileValidator.scanRanges())
        .containsKeys("temperature", "tint", "saturation", "contrast", "density");
    assertThat(ProfileValidator.scanRanges().get("density").step()).isEqualByComparingTo("0.1");
    assertThat(ProfileValidator.printRanges().get("cyan").max()).isEqualByComparingTo("50");
    assertThat(ProfileValidator.printRanges().get("brightness").min())
        .isEqualByComparingTo("-100");
  }
}
