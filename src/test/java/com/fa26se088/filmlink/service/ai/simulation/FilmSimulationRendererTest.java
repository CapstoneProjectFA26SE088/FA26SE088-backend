package com.fa26se088.filmlink.service.ai.simulation;

import static org.assertj.core.api.Assertions.assertThat;

import com.fa26se088.filmlink.service.ai.image.FormatPreset;
import com.fa26se088.filmlink.service.ai.image.GrainOps;
import com.fa26se088.filmlink.service.ai.image.ImageCodec;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** B1-08 (BR-70): renderer tất định và parser hồ sơ. */
class FilmSimulationRendererTest {

  private static final String LABEL = FilmSimulationRenderer.labelText("Kodak Portra 400");

  @Test
  @DisplayName(
      "B1-08 BR-70 tất định: chạy pipeline 2 lần trên ảnh 3000×2000 cho JPEG giống hệt từng byte,"
          + " đổi push/pull thì SHA khác")
  void pipelineIsDeterministic() {
    byte[] input = SimulationTestImages.jpeg(SimulationTestImages.gradientWithBlocks(3000, 2000));
    String inputSha = ImageCodec.sha256Hex(input);
    FilmStockProfile profile = SimulationTestImages.portra400();

    byte[] first = run(input, inputSha, profile, 1);
    byte[] second = run(input, inputSha, profile, 1);
    byte[] pushTwo = run(input, inputSha, profile, 2);

    assertThat(Arrays.equals(first, second)).isTrue();
    assertThat(ImageCodec.sha256Hex(first)).isEqualTo(ImageCodec.sha256Hex(second));
    assertThat(ImageCodec.sha256Hex(pushTwo)).isNotEqualTo(ImageCodec.sha256Hex(first));
  }

  @Test
  @DisplayName("B1-08 renderer trả ảnh cạnh dài 2048, không sửa ảnh gốc, nhãn đổi góc dưới trái")
  void rendererResizesAndLabels() {
    BufferedImage decoded = SimulationTestImages.gradientWithBlocks(3000, 2000);
    int[] before = ImageCodec.pixels(decoded).clone();
    FilmStockProfile neutral = SimulationTestImages.neutral();

    BufferedImage labelled =
        FilmSimulationRenderer.render(decoded, neutral, FormatPreset.F35MM, 0, 1L, LABEL);
    BufferedImage plain =
        FilmSimulationRenderer.render(decoded, neutral, FormatPreset.F35MM, 0, 1L, null);

    assertThat(ImageCodec.pixels(decoded)).isEqualTo(before);
    assertThat(labelled.getWidth()).isEqualTo(2048);
    assertThat(labelled.getHeight()).isEqualTo(1365);
    int height = labelled.getHeight();
    assertThat(SimulationTestImages.meanAbsDiff(labelled, plain, 0, height - 80, 300, height))
        .isGreaterThan(20.0);
    assertThat(SimulationTestImages.meanAbsDiff(labelled, plain, 1700, 0, 2048, 300)).isZero();
  }

  @Test
  @DisplayName("B1-08 hồ sơ thiếu field, curves không đơn điệu hoặc ngoài 0..255 không dùng được")
  void parserRejectsBrokenProfiles() {
    assertThat(FilmStockProfileParser.parse(SimulationTestImages.portra400Json())).isPresent();

    Map<String, Object> missingGrain = new HashMap<>(SimulationTestImages.portra400Json());
    missingGrain.remove("grain");
    assertThat(FilmStockProfileParser.parse(missingGrain)).isEmpty();

    Map<String, Object> decreasing = new HashMap<>(SimulationTestImages.portra400Json());
    decreasing.put(
        "curves",
        Map.of(
            "r", List.of(List.of(0, 200), List.of(255, 10)),
            "g", List.of(List.of(0, 0), List.of(255, 255)),
            "b", List.of(List.of(0, 0), List.of(255, 255))));
    assertThat(FilmStockProfileParser.parse(decreasing)).isEmpty();

    Map<String, Object> outOfRange = new HashMap<>(SimulationTestImages.portra400Json());
    outOfRange.put(
        "curves",
        Map.of(
            "r", List.of(List.of(0, 0), List.of(300, 255)),
            "g", List.of(List.of(0, 0), List.of(255, 255)),
            "b", List.of(List.of(0, 0), List.of(255, 255))));
    assertThat(FilmStockProfileParser.parse(outOfRange)).isEmpty();

    Map<String, Object> noPushTwo = new HashMap<>(SimulationTestImages.portra400Json());
    noPushTwo.put("pushPull", Map.of("-1", Map.of("contrast", 0, "density", 0)));
    assertThat(FilmStockProfileParser.parse(noPushTwo)).isEmpty();

    Map<String, Object> noHalation = new HashMap<>(SimulationTestImages.portra400Json());
    noHalation.remove("halation");
    assertThat(FilmStockProfileParser.parse(noHalation))
        .hasValueSatisfying(p -> assertThat(p.halationStrength()).isZero());
  }

  private static byte[] run(byte[] input, String inputSha, FilmStockProfile profile, int stops) {
    BufferedImage decoded = ImageCodec.decode(input);
    long seed = GrainOps.seed(inputSha, 2L, 1, FormatPreset.F35MM.code(), stops);
    BufferedImage rendered =
        FilmSimulationRenderer.render(decoded, profile, FormatPreset.F35MM, stops, seed, LABEL);
    return ImageCodec.encodeJpeg(rendered, 0.9);
  }
}
