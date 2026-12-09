package com.fa26se088.filmlink.service.ai.negative;

import static org.assertj.core.api.Assertions.assertThat;

import com.fa26se088.filmlink.entity.ai.enums.NegativeFilmType;
import com.fa26se088.filmlink.service.ai.image.ImageCodec;
import com.fa26se088.filmlink.service.ai.impl.ColorBalanceSuggestionParser;
import com.fa26se088.filmlink.service.ai.impl.ColorBalanceSuggestionParser.Suggestion;
import com.fa26se088.filmlink.service.ai.negative.FrameDetector.Frame;
import com.fa26se088.filmlink.service.ai.negative.NegativeDetector.Verdict;
import java.awt.image.BufferedImage;
import java.util.Optional;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** B1-10 (UC78, BR-72): các bước thuần của pipeline âm bản, ảnh tự sinh 600×400. */
class NegativePipelineTest {

  private static BufferedImage positive;
  private static BufferedImage negC41;
  private static BufferedImage negBw;
  private static BufferedImage slide;

  @BeforeAll
  static void createImages() {
    positive = NegativeTestImages.positive(600, 400);
    negC41 = NegativeTestImages.negC41(positive);
    negBw = NegativeTestImages.negBw(positive);
    slide = NegativeTestImages.slideE6(positive);
  }

  // --- NegativeDetector ---

  @Test
  @DisplayName("B1-10 detector: âm bản C-41 và B&W là NEGATIVE")
  void detector_negativesAreNegative() {
    assertThat(NegativeDetector.check(negC41, NegativeFilmType.C41).verdict())
        .isEqualTo(Verdict.NEGATIVE);
    assertThat(NegativeDetector.check(negBw, NegativeFilmType.BW).verdict())
        .isEqualTo(Verdict.NEGATIVE);
  }

  @Test
  @DisplayName("B1-10 detector: ảnh dương bản và slide E-6 là POSITIVE với cả C-41 lẫn B&W")
  void detector_positivesArePositive() {
    for (NegativeFilmType type : NegativeFilmType.values()) {
      assertThat(NegativeDetector.check(positive, type).verdict())
          .as("positive / %s", type)
          .isEqualTo(Verdict.POSITIVE);
      assertThat(NegativeDetector.check(slide, type).verdict())
          .as("E-6 / %s", type)
          .isEqualTo(Verdict.POSITIVE);
    }
  }

  @Test
  @DisplayName("B1-10 detector: âm bản màu mà chọn B&W vẫn được nhận (không từ chối vì có màu)")
  void detector_colourNegativeAsBlackAndWhiteIsAccepted() {
    assertThat(NegativeDetector.check(negC41, NegativeFilmType.BW).verdict())
        .isEqualTo(Verdict.NEGATIVE);
  }

  @Test
  @DisplayName("B1-10 detector: âm bản C-41 đã cắt mất viền vẫn nhận ra nhờ mặt nạ cam")
  void detector_croppedColourNegativeIsNegative() {
    BufferedImage cropped = new Frame(40, 40, 560, 340, true, 0).crop(negC41);
    assertThat(NegativeDetector.check(cropped, NegativeFilmType.C41).verdict())
        .isEqualTo(Verdict.NEGATIVE);
  }

  // --- FrameDetector ---

  @Test
  @DisplayName("B1-10 frame: cắt đúng viền nền cam, trả màu nền phim")
  void frame_detectsOrangeBorder() {
    Frame frame = FrameDetector.detect(negC41);
    int border = 24; // 6% của cạnh ngắn 400
    assertThat(frame.detected()).isTrue();
    assertThat(frame.x()).isBetween(border, border + 8);
    assertThat(frame.y()).isBetween(border, border + 8);
    assertThat(frame.width()).isBetween(600 - 16, 600);
    assertThat(frame.height()).isBetween(400 - 16, 400);
    assertThat(ImageStats.colorDistance(frame.baseRgb(), 0xFFA666)).isLessThanOrEqualTo(2);
  }

  @Test
  @DisplayName("B1-10 frame: ảnh không có viền nền phim → dùng cả ảnh, detected = false")
  void frame_noBorderUsesWholeImage() {
    BufferedImage noBorder = new Frame(30, 30, 580, 380, true, 0).crop(negC41);
    Frame frame = FrameDetector.detect(noBorder);
    assertThat(frame.detected()).isFalse();
    assertThat(frame.crop(noBorder)).isSameAs(noBorder);
  }

  // --- NegativeInverter ---

  @Test
  @DisplayName("B1-10 inverter C-41: tất định, bỏ mặt nạ cam (trời xanh, cây xanh lá)")
  void inverter_colourIsDeterministicAndRemovesMask() {
    Frame frame = FrameDetector.detect(negC41);
    BufferedImage first = NegativeInverter.invert(frame.crop(negC41), NegativeFilmType.C41, frame.baseRgb());
    BufferedImage second =
        NegativeInverter.invert(frame.crop(negC41), NegativeFilmType.C41, frame.baseRgb());

    assertThat(ImageCodec.pixels(second)).isEqualTo(ImageCodec.pixels(first));
    assertThat(ImageCodec.sha256Hex(ImageCodec.encodeJpeg(second, 0.92)))
        .isEqualTo(ImageCodec.sha256Hex(ImageCodec.encodeJpeg(first, 0.92)));
    int[] sky = meanRgb(first, 0, 0, first.getWidth(), first.getHeight() / 5);
    assertThat(sky[2]).isGreaterThan(sky[0]);
    int[] trees = meanRgb(first, 0, first.getHeight() / 2, first.getWidth() / 4, first.getHeight() * 3 / 4);
    assertThat(trees[1]).isGreaterThan(trees[0]).isGreaterThan(trees[2]);
  }

  @Test
  @DisplayName("B1-10 inverter C-41 không có màu nền từ viền: dùng phân vị sáng nhất, vẫn tất định")
  void inverter_withoutBaseUsesPercentile() {
    BufferedImage first = NegativeInverter.invert(negC41, NegativeFilmType.C41, -1);
    BufferedImage second = NegativeInverter.invert(negC41, NegativeFilmType.C41, -1);
    assertThat(ImageCodec.pixels(second)).isEqualTo(ImageCodec.pixels(first));
  }

  @Test
  @DisplayName("B1-10 inverter B&W: ba kênh bằng nhau, vùng trời sáng hơn vùng cây")
  void inverter_blackAndWhiteIsGrey() {
    Frame frame = FrameDetector.detect(negBw);
    BufferedImage result = NegativeInverter.invert(frame.crop(negBw), NegativeFilmType.BW, frame.baseRgb());
    for (int p : ImageCodec.pixels(result)) {
      assertThat(p >> 16 & 0xFF).isEqualTo(p & 0xFF).isEqualTo(p >> 8 & 0xFF);
    }
    int[] sky = meanRgb(result, 0, 0, result.getWidth(), result.getHeight() / 5);
    int[] trees = meanRgb(result, 0, result.getHeight() / 2, result.getWidth() / 4, result.getHeight() * 3 / 4);
    assertThat(sky[0]).isGreaterThan(trees[0] + 60);
  }

  // --- ColorBalance ---

  @Test
  @DisplayName("B1-10 ColorBalance: (0,0) giữ nguyên; kẹp -100..100; temperature dương làm ấm")
  void colorBalance_identityClampAndDirection() {
    BufferedImage grey = solid(64, 64, 0x808080);
    assertThat(ImageCodec.pixels(ColorBalance.apply(grey, ColorBalance.Values.NEUTRAL)))
        .isEqualTo(ImageCodec.pixels(grey));

    assertThat(ColorBalance.clamp(150, -200)).isEqualTo(new ColorBalance.Values(100, -100));
    assertThat(ColorBalance.clamp(-7, 12)).isEqualTo(new ColorBalance.Values(-7, 12));

    int warm = ImageCodec.pixels(ColorBalance.apply(grey, new ColorBalance.Values(100, 0)))[0];
    assertThat(warm >> 16 & 0xFF).isEqualTo(166); // 128 × 1,30
    assertThat(warm & 0xFF).isEqualTo(90); // 128 × 0,70
    int magenta = ImageCodec.pixels(ColorBalance.apply(grey, new ColorBalance.Values(0, 50)))[0];
    assertThat(magenta >> 8 & 0xFF).isEqualTo(109); // 128 × 0,85
    // Giá trị ngoài khoảng được kẹp trước khi áp.
    assertThat(ImageCodec.pixels(ColorBalance.apply(grey, new ColorBalance.Values(500, 0))))
        .isEqualTo(ImageCodec.pixels(ColorBalance.apply(grey, new ColorBalance.Values(100, 0))));
    // Không sửa ảnh gốc.
    assertThat(ImageCodec.pixels(grey)[0]).isEqualTo(0x808080);
  }

  // --- GreyWorld ---

  @Test
  @DisplayName("B1-10 GreyWorld: ảnh ám ấm → gợi ý lạnh; áp gợi ý làm ba kênh gần nhau hơn")
  void greyWorld_reducesCast() {
    BufferedImage warmCast = solid(32, 32, ImageCodec.rgb(150, 128, 110));
    ColorBalance.Values values = GreyWorld.suggest(warmCast);
    assertThat(values.temperature()).isNegative();
    assertThat(values.temperature()).isBetween(-100, 100);
    assertThat(values.tint()).isBetween(-100, 100);

    int balanced = ImageCodec.pixels(ColorBalance.apply(warmCast, values))[0];
    int spreadBefore = 150 - 110;
    int r = balanced >> 16 & 0xFF;
    int g = balanced >> 8 & 0xFF;
    int b = balanced & 0xFF;
    int spreadAfter = Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
    assertThat(spreadAfter).isLessThan(spreadBefore / 4);

    assertThat(GreyWorld.suggest(solid(8, 8, 0x000000))).isEqualTo(ColorBalance.Values.NEUTRAL);
    // Ám rất mạnh: kẹp ở biên.
    assertThat(GreyWorld.suggest(solid(8, 8, ImageCodec.rgb(250, 120, 20))).temperature())
        .isEqualTo(-100);
  }

  // --- ColorBalanceSuggestionParser ---

  @Test
  @DisplayName("B1-10 parser: JSON hợp lệ được kẹp; JSON hỏng / thiếu trường → empty")
  void parser_validClampedInvalidEmpty() {
    Optional<Suggestion> ok =
        ColorBalanceSuggestionParser.parse(
            "```json\n{\"temperature\": 140.6, \"tint\": -3, \"explanation\": \"Bớt ám xanh.\"}\n```");
    assertThat(ok).isPresent();
    assertThat(ok.get().values()).isEqualTo(new ColorBalance.Values(100, -3));
    assertThat(ok.get().explanation()).isEqualTo("Bớt ám xanh.");

    assertThat(ColorBalanceSuggestionParser.parse("{\"temperature\":5,\"tint\":2}").get().explanation())
        .isEqualTo(ColorBalanceSuggestionParser.DEFAULT_EXPLANATION);
    assertThat(ColorBalanceSuggestionParser.parse("not json")).isEmpty();
    assertThat(ColorBalanceSuggestionParser.parse("{\"temperature\":5}")).isEmpty();
    assertThat(ColorBalanceSuggestionParser.parse("{\"temperature\":\"warm\",\"tint\":0}")).isEmpty();
    assertThat(ColorBalanceSuggestionParser.parse("[1,2]")).isEmpty();
    assertThat(ColorBalanceSuggestionParser.parse(null)).isEmpty();
  }

  private static BufferedImage solid(int width, int height, int rgb) {
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    java.util.Arrays.fill(ImageCodec.pixels(image), rgb);
    return image;
  }

  private static int[] meanRgb(BufferedImage image, int x0, int y0, int x1, int y1) {
    long r = 0;
    long g = 0;
    long b = 0;
    long n = 0;
    for (int y = y0; y < y1; y++) {
      for (int x = x0; x < x1; x++) {
        int p = image.getRGB(x, y);
        r += p >> 16 & 0xFF;
        g += p >> 8 & 0xFF;
        b += p & 0xFF;
        n++;
      }
    }
    return new int[] {(int) (r / n), (int) (g / n), (int) (b / n)};
  }
}
