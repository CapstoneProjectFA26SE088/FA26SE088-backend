package com.fa26se088.filmlink.service.ai.quality;

import static com.fa26se088.filmlink.service.ai.quality.ScanQualityTestImages.blackBorder;
import static com.fa26se088.filmlink.service.ai.quality.ScanQualityTestImages.boxBlur;
import static com.fa26se088.filmlink.service.ai.quality.ScanQualityTestImages.checkerboard;
import static com.fa26se088.filmlink.service.ai.quality.ScanQualityTestImages.gradient;
import static com.fa26se088.filmlink.service.ai.quality.ScanQualityTestImages.gray;
import static com.fa26se088.filmlink.service.ai.quality.ScanQualityTestImages.noisy;
import static com.fa26se088.filmlink.service.ai.quality.ScanQualityTestImages.split;
import static com.fa26se088.filmlink.service.ai.quality.ScanQualityTestImages.uniform;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import com.fa26se088.filmlink.entity.ai.enums.ExposureAssessment;
import com.fa26se088.filmlink.service.ai.image.ImageCodec;
import com.fa26se088.filmlink.service.ai.quality.ScanQualityCalculator.ExposureMeasurement;
import java.awt.image.BufferedImage;
import java.math.BigDecimal;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * UC57, BR-30: Func157 sharpness, Func158 exposure, Func159 resolutionSufficient, Func160 assess,
 * Func163 lumaStdDev, Func164 assess (ảnh ít chi tiết).
 * Số đo của từng ảnh mẫu được log DEBUG (tiền tố {@code MEASURE}) để hiệu chỉnh ngưỡng.
 */
@Slf4j
class ScanQualityCalculatorTest {

  /** Ngưỡng mặc định của migration seed. */
  private static final ScanQualityThresholds DEFAULTS =
      thresholds("12.00");

  // --- Func157 sharpness ---

  @Test
  @DisplayName("Func157-UTCID01 sharpness of a crisp checkerboard is above the blur threshold")
  void sharpness_checkerboard() {
    assertThat(measureSharpness("checkerboard 200x200, cell 8, luma 40/215", crisp()))
        .isGreaterThan(DEFAULTS.minSharpness());
  }

  @Test
  @DisplayName("Func157-UTCID02 sharpness of the box-blurred checkerboard drops by over 90%")
  void sharpness_blurred() {
    BigDecimal sharp = measureSharpness("checkerboard 200x200, cell 8, luma 40/215", crisp());
    BigDecimal blurred =
        measureSharpness("same checkerboard, box blur radius 3", boxBlur(crisp(), 3));

    assertThat(blurred.doubleValue()).isPositive().isLessThan(sharp.doubleValue() * 0.1);
  }

  @Test
  @DisplayName("Func157-UTCID03 sharpness of a uniform image is 0.00")
  void sharpness_uniform() {
    assertThat(measureSharpness("uniform luma 128", uniform(50, 40, 128))).isEqualTo("0.00");
  }

  @Test
  @DisplayName("Func157-UTCID04 sharpness of a 1x1 image is 0.00")
  void sharpness_onePixel() {
    assertThat(ScanQualityCalculator.sharpness(uniform(1, 1, 255))).isEqualTo("0.00");
  }

  @Test
  @DisplayName("Func157-UTCID05 sharpness of a 2x2 image is 0.00")
  void sharpness_twoByTwo() {
    assertThat(ScanQualityCalculator.sharpness(checkerboard(2, 2, 1, 0, 255))).isEqualTo("0.00");
  }

  @Test
  @DisplayName("Func157-UTCID06 sharpness is the population variance: Laplacians -40, 10 give 625.00")
  void sharpness_exactVariance() {
    BufferedImage dot = gray(4, 3, (x, y) -> x == 1 && y == 1 ? 10 : 0);

    assertThat(ScanQualityCalculator.sharpness(dot)).isEqualTo("625.00");
  }

  @Test
  @DisplayName("Func157-UTCID07 sharpness of a null image throws IllegalArgumentException")
  void sharpness_null() {
    assertThatThrownBy(() -> ScanQualityCalculator.sharpness(null))
        .isInstanceOf(IllegalArgumentException.class);
  }

  // --- Func158 exposure ---

  @Test
  @DisplayName("Func158-UTCID01 exposure of mid grey 128 is CORRECT")
  void exposure_midGrey() {
    ExposureMeasurement result = measureExposure("uniform luma 128", uniform(100, 40, 128));

    assertThat(result).isEqualTo(new ExposureMeasurement(ExposureAssessment.CORRECT, 0, 0, 128));
  }

  @Test
  @DisplayName("Func158-UTCID02 exposure of a black image is UNDEREXPOSED")
  void exposure_black() {
    ExposureMeasurement result = measureExposure("uniform luma 0", uniform(100, 40, 0));

    assertThat(result).isEqualTo(new ExposureMeasurement(ExposureAssessment.UNDEREXPOSED, 100, 0, 0));
  }

  @Test
  @DisplayName("Func158-UTCID03 exposure of a white image is OVEREXPOSED")
  void exposure_white() {
    ExposureMeasurement result = measureExposure("uniform luma 255", uniform(100, 40, 255));

    assertThat(result)
        .isEqualTo(new ExposureMeasurement(ExposureAssessment.OVEREXPOSED, 0, 100, 255));
  }

  @Test
  @DisplayName("Func158-UTCID04 exposure with 30% crushed pixels (at threshold) is UNDEREXPOSED")
  void exposure_darkAtThreshold() {
    ExposureMeasurement result = measureExposure("30% luma 5 + 70% luma 128", split(30, 5, 128));

    assertThat(result.assessment()).isEqualTo(ExposureAssessment.UNDEREXPOSED);
    assertThat(result.darkPct()).isEqualTo(30);
  }

  @Test
  @DisplayName("Func158-UTCID05 exposure with 29% crushed pixels is CORRECT")
  void exposure_darkBelowThreshold() {
    ExposureMeasurement result = measureExposure("29% luma 5 + 71% luma 128", split(29, 5, 128));

    assertThat(result.assessment()).isEqualTo(ExposureAssessment.CORRECT);
    assertThat(result.darkPct()).isEqualTo(29);
  }

  @Test
  @DisplayName("Func158-UTCID06 exposure with 30% blown pixels (at threshold) is OVEREXPOSED")
  void exposure_brightAtThreshold() {
    ExposureMeasurement result =
        measureExposure("30% luma 250 + 70% luma 128", split(30, 250, 128));

    assertThat(result.assessment()).isEqualTo(ExposureAssessment.OVEREXPOSED);
    assertThat(result.brightPct()).isEqualTo(30);
  }

  @Test
  @DisplayName("Func158-UTCID07 exposure with 60% black and 40% white is UNDEREXPOSED")
  void exposure_bothMoreDark() {
    assertThat(measureExposure("60% luma 0 + 40% luma 255", split(60, 0, 255)).assessment())
        .isEqualTo(ExposureAssessment.UNDEREXPOSED);
  }

  @Test
  @DisplayName("Func158-UTCID08 exposure with 40% black and 60% white is OVEREXPOSED")
  void exposure_bothMoreBright() {
    assertThat(measureExposure("40% luma 0 + 60% luma 255", split(40, 0, 255)).assessment())
        .isEqualTo(ExposureAssessment.OVEREXPOSED);
  }

  @Test
  @DisplayName("Func158-UTCID09 exposure with equal black and white is UNDEREXPOSED")
  void exposure_bothEqual() {
    assertThat(measureExposure("50% luma 0 + 50% luma 255", split(50, 0, 255)).assessment())
        .isEqualTo(ExposureAssessment.UNDEREXPOSED);
  }

  @Test
  @DisplayName("Func158-UTCID10 exposure with mean luma 50 (at minimum) is CORRECT")
  void exposure_meanAtMinimum() {
    assertThat(measureExposure("uniform luma 50", uniform(100, 40, 50)).assessment())
        .isEqualTo(ExposureAssessment.CORRECT);
  }

  @Test
  @DisplayName("Func158-UTCID11 exposure with mean luma 49 is UNDEREXPOSED")
  void exposure_meanBelowMinimum() {
    assertThat(measureExposure("uniform luma 49", uniform(100, 40, 49)).assessment())
        .isEqualTo(ExposureAssessment.UNDEREXPOSED);
  }

  @Test
  @DisplayName("Func158-UTCID12 exposure with mean luma 205 (at maximum) is CORRECT")
  void exposure_meanAtMaximum() {
    assertThat(measureExposure("uniform luma 205", uniform(100, 40, 205)).assessment())
        .isEqualTo(ExposureAssessment.CORRECT);
  }

  @Test
  @DisplayName("Func158-UTCID13 exposure with mean luma 206 is OVEREXPOSED")
  void exposure_meanAboveMaximum() {
    assertThat(measureExposure("uniform luma 206", uniform(100, 40, 206)).assessment())
        .isEqualTo(ExposureAssessment.OVEREXPOSED);
  }

  @Test
  @DisplayName("Func158-UTCID14 exposure with a 5% black border around grey 128 is CORRECT")
  void exposure_blackBorder() {
    ExposureMeasurement result =
        measureExposure("5% black border + luma 128", blackBorder(200, 200, 0.05, 128));

    assertThat(result.assessment()).isEqualTo(ExposureAssessment.CORRECT);
    assertThat(result.darkPct()).isEqualTo(19, within(1e-9));
  }

  @Test
  @DisplayName("Func158-UTCID15 exposure of a null image throws IllegalArgumentException")
  void exposure_null() {
    assertThatThrownBy(() -> ScanQualityCalculator.exposure(null, DEFAULTS))
        .isInstanceOf(IllegalArgumentException.class);
  }

  // --- Func159 resolutionSufficient ---

  @Test
  @DisplayName("Func159-UTCID01 resolutionSufficient with long edge 1200 (at minimum) returns true")
  void resolution_atMinimum() {
    assertThat(ScanQualityCalculator.resolutionSufficient(1200, 800, 1200)).isTrue();
  }

  @Test
  @DisplayName("Func159-UTCID02 resolutionSufficient with long edge 1199 returns false")
  void resolution_onePixelShort() {
    assertThat(ScanQualityCalculator.resolutionSufficient(1199, 800, 1200)).isFalse();
  }

  @Test
  @DisplayName("Func159-UTCID03 resolutionSufficient uses the height of a portrait 800x1200 image")
  void resolution_portrait() {
    assertThat(ScanQualityCalculator.resolutionSufficient(800, 1200, 1200)).isTrue();
  }

  @Test
  @DisplayName("Func159-UTCID04 resolutionSufficient with 0x0 returns false")
  void resolution_zero() {
    assertThat(ScanQualityCalculator.resolutionSufficient(0, 0, 1200)).isFalse();
  }

  @Test
  @DisplayName("Func159-UTCID05 resolutionSufficient with negative width throws")
  void resolution_negativeWidth() {
    assertThatThrownBy(() -> ScanQualityCalculator.resolutionSufficient(-1, 1200, 1200))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("Func159-UTCID06 resolutionSufficient with negative height throws")
  void resolution_negativeHeight() {
    assertThatThrownBy(() -> ScanQualityCalculator.resolutionSufficient(1200, -1, 1200))
        .isInstanceOf(IllegalArgumentException.class);
  }

  // --- Func160 assess ---

  @Test
  @DisplayName("Func160-UTCID01 assess of a sharp, well exposed 2048x1365 preview has no warning")
  void assess_good() {
    assertFlags(assess(crisp(), 2048, 1365), false, ExposureAssessment.CORRECT, true);
  }

  @Test
  @DisplayName("Func160-UTCID02 assess of a smooth gradient warns blurry only")
  void assess_blurry() {
    assertFlags(assess(gradient(300, 200), 2048, 1365), true, ExposureAssessment.CORRECT, true);
  }

  @Test
  @DisplayName("Func160-UTCID03 assess of a sharp dark checkerboard warns UNDEREXPOSED only")
  void assess_underexposed() {
    assertFlags(
        assess(checkerboard(200, 200, 8, 0, 60), 2048, 1365),
        false,
        ExposureAssessment.UNDEREXPOSED,
        true);
  }

  @Test
  @DisplayName("Func160-UTCID04 assess of a good image with long edge 1199 warns resolution only")
  void assess_lowResolution() {
    assertFlags(assess(crisp(), 1199, 800), false, ExposureAssessment.CORRECT, false);
  }

  @Test
  @DisplayName("Func160-UTCID05 assess of a small white image raises all three warnings")
  void assess_allWarnings() {
    // Gần trắng, chuyển sáng đều: đủ tương phản để không bị coi là ảnh ít chi tiết.
    assertFlags(
        assess(ScanQualityTestImages.gradient(64, 48, 200, 255), 64, 48),
        true,
        ExposureAssessment.OVEREXPOSED,
        false);
  }

  @Test
  @DisplayName("Func160-UTCID06 assess measures an image over 512 px after downscaling to 512 px")
  void assess_downscales() {
    BufferedImage large = checkerboard(2048, 1366, 48, 40, 215);
    BufferedImage downscaled = ImageCodec.resizeToMaxEdge(large, 512);

    ScanQualityResult result = assess(large, 2048, 1366);

    assertThat(result.sharpnessScore())
        .isEqualTo(assess(downscaled, 2048, 1366).sharpnessScore())
        .isNotEqualTo(
            ScanQualityCalculator.assess(
                    large,
                    2048,
                    1366,
                    new ScanQualityThresholds(
                        4096, BigDecimal.ZERO, 30, 50, 205, 1200, new BigDecimal("12.00")))
                .sharpnessScore());
    assertFlags(result, false, ExposureAssessment.CORRECT, true);
  }

  @Test
  @DisplayName("Func160-UTCID07 assess does not upscale a 200 px image to the 512 px edge")
  void assess_doesNotUpscale() {
    BufferedImage cropped = ImageCodec.toRgb(crisp().getSubimage(10, 10, 180, 180));

    assertThat(assess(crisp(), 2048, 1365).sharpnessScore())
        .isEqualTo(ScanQualityCalculator.sharpness(cropped));
  }

  @Test
  @DisplayName("Func160-UTCID08 assess crops a 5% black border before measuring exposure")
  void assess_cropsBorder() {
    BufferedImage framed = blackBorder(200, 200, 0.05, 60);
    assertThat(ScanQualityCalculator.exposure(framed, DEFAULTS).assessment())
        .isEqualTo(ExposureAssessment.UNDEREXPOSED);

    ScanQualityResult result = assess(framed, 2048, 1365);

    assertThat(result.exposure()).isEqualTo(ExposureAssessment.CORRECT);
    assertThat(result.meanLuma()).isEqualTo(60);
    assertThat(result.darkPct()).isZero();
  }

  @Test
  @DisplayName("Func160-UTCID09 assess of a 4x4 image keeps the whole image when cropping is too small")
  void assess_tinyImage() {
    BufferedImage tiny = gray(4, 4, (x, y) -> x == 0 ? 0 : 200);

    assertThat(assess(tiny, 2048, 1365).darkPct()).isEqualTo(25);
  }

  @Test
  @DisplayName("Func160-UTCID10 assess of a null image throws IllegalArgumentException")
  void assess_nullImage() {
    assertThatThrownBy(() -> ScanQualityCalculator.assess(null, 100, 100, DEFAULTS))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("Func160-UTCID11 assess with null thresholds throws IllegalArgumentException")
  void assess_nullThresholds() {
    BufferedImage image = crisp();
    assertThatThrownBy(() -> ScanQualityCalculator.assess(image, 100, 100, null))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("Func160-UTCID12 assess with a negative width throws IllegalArgumentException")
  void assess_negativeSize() {
    BufferedImage image = crisp();
    assertThatThrownBy(() -> ScanQualityCalculator.assess(image, -1, 100, DEFAULTS))
        .isInstanceOf(IllegalArgumentException.class);
  }

  // --- Func163 lumaStdDev ---

  @Test
  @DisplayName("Func163-UTCID01 lumaStdDev of a uniform image is 0.00")
  void lumaStdDev_uniform() {
    assertThat(ScanQualityCalculator.lumaStdDev(uniform(50, 40, 128))).isEqualTo("0.00");
  }

  @Test
  @DisplayName("Func163-UTCID02 lumaStdDev of a 40/215 checkerboard is 87.50")
  void lumaStdDev_checkerboard() {
    assertThat(ScanQualityCalculator.lumaStdDev(checkerboard(160, 160, 8, 40, 215)))
        .isEqualTo("87.50");
  }

  @Test
  @DisplayName("Func163-UTCID03 lumaStdDev of a 1x1 image is 0.00")
  void lumaStdDev_onePixel() {
    assertThat(ScanQualityCalculator.lumaStdDev(uniform(1, 1, 255))).isEqualTo("0.00");
  }

  @Test
  @DisplayName("Func163-UTCID04 lumaStdDev of a half black, half white image is the maximum 127.50")
  void lumaStdDev_maximum() {
    assertThat(ScanQualityCalculator.lumaStdDev(split(50, 0, 255))).isEqualTo("127.50");
  }

  @Test
  @DisplayName("Func163-UTCID05 lumaStdDev of a null image throws IllegalArgumentException")
  void lumaStdDev_null() {
    assertThatThrownBy(() -> ScanQualityCalculator.lumaStdDev(null))
        .isInstanceOf(IllegalArgumentException.class);
  }

  // --- Func164 assess, ảnh ít chi tiết ---

  @Test
  @DisplayName("Func164-UTCID01 assess of a plain sky with light grain is low detail, not blurry")
  void assess_lowDetail() {
    ScanQualityResult result = assess(noisy(200, 200, 150, 2), 2048, 1365);

    assertThat(result.lowDetail()).isTrue();
    assertThat(result.sharpnessScore()).isPositive().isLessThan(DEFAULTS.minSharpness());
    assertFlags(result, false, ExposureAssessment.CORRECT, true);
  }

  @Test
  @DisplayName("Func164-UTCID02 assess of a blurred checkerboard is still blurry, not low detail")
  void assess_blurredCheckerboard() {
    ScanQualityResult result = assess(boxBlur(checkerboard(200, 200, 40, 60, 200), 8), 2048, 1365);

    assertThat(result.lowDetail()).isFalse();
    assertThat(result.lumaStdDev()).isGreaterThan(new BigDecimal("40"));
    assertFlags(result, true, ExposureAssessment.CORRECT, true);
  }

  @Test
  @DisplayName("Func164-UTCID03 assess with lumaStdDev equal to the threshold is judged for blur")
  void assess_stdDevAtThreshold() {
    ScanQualityResult result =
        ScanQualityCalculator.assess(split(50, 100, 124), 2048, 1365, thresholds("12.00"));

    assertThat(result.lumaStdDev()).isEqualTo("12.00");
    assertThat(result.lowDetail()).isFalse();
    assertFlags(result, true, ExposureAssessment.CORRECT, true);
  }

  @Test
  @DisplayName("Func164-UTCID04 assess with lumaStdDev 0.01 below the threshold is low detail")
  void assess_stdDevBelowThreshold() {
    ScanQualityResult result =
        ScanQualityCalculator.assess(split(50, 100, 124), 2048, 1365, thresholds("12.01"));

    assertThat(result.lumaStdDev()).isEqualTo("12.00");
    assertThat(result.lowDetail()).isTrue();
    assertFlags(result, false, ExposureAssessment.CORRECT, true);
  }

  @Test
  @DisplayName("Func164-UTCID05 assess of a dark low detail image still warns UNDEREXPOSED")
  void assess_lowDetailUnderexposed() {
    ScanQualityResult result = assess(uniform(200, 200, 20), 2048, 1365);

    assertThat(result.lowDetail()).isTrue();
    assertFlags(result, false, ExposureAssessment.UNDEREXPOSED, true);
  }

  @Test
  @DisplayName("Func164-UTCID06 assess without a low detail threshold throws")
  void assess_missingLowDetailThreshold() {
    BufferedImage image = crisp();
    ScanQualityThresholds incomplete =
        new ScanQualityThresholds(512, BigDecimal.TEN, 30, 50, 205, 1200, null);

    assertThatThrownBy(() -> ScanQualityCalculator.assess(image, 2048, 1365, incomplete))
        .isInstanceOf(IllegalArgumentException.class);
  }

  // --- helpers ---

  private static ScanQualityThresholds thresholds(String lowDetailStdDev) {
    return new ScanQualityThresholds(
        512, new BigDecimal("100.00"), 30, 50, 205, 1200, new BigDecimal(lowDetailStdDev));
  }

  private static BufferedImage crisp() {
    return checkerboard(200, 200, 8, 40, 215);
  }

  private static ScanQualityResult assess(BufferedImage image, int widthPx, int heightPx) {
    return ScanQualityCalculator.assess(image, widthPx, heightPx, DEFAULTS);
  }

  private static BigDecimal measureSharpness(String name, BufferedImage image) {
    BigDecimal score = ScanQualityCalculator.sharpness(image);
    logMeasure(name, image);
    return score;
  }

  private static ExposureMeasurement measureExposure(String name, BufferedImage image) {
    logMeasure(name, image);
    return ScanQualityCalculator.exposure(image, DEFAULTS);
  }

  private static void logMeasure(String name, BufferedImage image) {
    ExposureMeasurement exposure = ScanQualityCalculator.exposure(image, DEFAULTS);
    log.debug(
        "MEASURE | {} | {} | {} | {} | {} | {}",
        name,
        ScanQualityCalculator.sharpness(image),
        exposure.darkPct(),
        exposure.brightPct(),
        exposure.meanLuma(),
        exposure.assessment());
  }

  /** Ba cờ đúng như mong đợi và {@code warning} khớp {@code ck_scan_quality_assessments_warning}. */
  private static void assertFlags(
      ScanQualityResult result,
      boolean blurry,
      ExposureAssessment exposure,
      boolean resolutionSufficient) {
    assertThat(result.blurry()).isEqualTo(blurry);
    assertThat(result.exposure()).isEqualTo(exposure);
    assertThat(result.resolutionSufficient()).isEqualTo(resolutionSufficient);
    assertThat(result.warning())
        .isEqualTo(blurry || exposure != ExposureAssessment.CORRECT || !resolutionSufficient);
  }
}
