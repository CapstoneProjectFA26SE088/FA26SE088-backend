package com.fa26se088.filmlink.service.ai.quality;

import static com.fa26se088.filmlink.service.ai.quality.ScanQualityTestImages.boxBlur;
import static com.fa26se088.filmlink.service.ai.quality.ScanQualityTestImages.checkerboard;
import static com.fa26se088.filmlink.service.ai.quality.ScanQualityTestImages.noisy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.entity.ai.enums.ScanQualityLlmVerdict;
import com.fa26se088.filmlink.service.ai.impl.ScanQualityLlmVerifier;
import com.fa26se088.filmlink.service.ai.impl.ScanQualityLlmVerifier.Verification;
import com.fa26se088.filmlink.service.ai.impl.ScanQualityProperties;
import com.fa26se088.filmlink.service.ai.quality.ScanQualityEvaluation.Llm;
import com.fa26se088.filmlink.service.ai.quality.ScanQualityLlmVerdictParser.LlmVerdict;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** UC57: bộ đo tính đúng trên 4 ảnh dựng trong code; LLM là mock, không gọi OpenAI. */
class ScanQualityEvaluationSelfCheckTest {

  private static final ScanQualityThresholds DEFAULTS =
      new ScanQualityThresholds(
          512, new BigDecimal("75.00"), 15, 60, 205, 1200, new BigDecimal("12.00"));

  @TempDir private Path dir;

  @BeforeEach
  void setUp() throws IOException {
    write("sharp.png", checkerboard(400, 300, 16, 60, 200));
    write("blurry.png", boxBlur(checkerboard(400, 300, 50, 60, 200), 10));
    write("sky.png", noisy(400, 300, 150, 2));
    write("night.png", checkerboard(400, 300, 16, 0, 60));
    Files.writeString(
        dir.resolve("labels.csv"),
        """
        file,blur,exposure,note
        sharp.png,SHARP,CORRECT,
        blurry.png,BLURRY,CORRECT,
        sky.png,SHARP,CORRECT,"trời, ít chi tiết"
        night.png,SHARP,UNDER_INTENTIONAL,low-key
        """);
  }

  @Test
  @DisplayName("UC57: chỉ chạy A → ảnh low-key bị báo nhầm phơi sáng, có bảng quét ngưỡng")
  void algorithmOnly() throws IOException {
    ScanQualityEvaluation.run(dir, dir.resolve("out"), DEFAULTS, null);

    String summary = Files.readString(dir.resolve("out/summary.md"));
    assertThat(summary)
        .contains("| Mờ | A | 1 | 0 | 0 | 3 | 100.0% | 100.0% |")
        .contains("| Phơi sáng | A | 0 | 1 | 0 | 3 | 0.0% | – |")
        .contains("| 100 | 100.0% / 100.0% |")
        .doesNotContain("| D' |");
    assertThat(Files.readAllLines(dir.resolve("out/results.csv"))).hasSize(5);
  }

  @Test
  @DisplayName("UC57: chạy cả D' → LLM gỡ báo nhầm ảnh low-key, giữ cảnh báo ảnh mờ")
  void withLlm() throws IOException {
    ScanQualityLlmVerifier verifier = mock(ScanQualityLlmVerifier.class);
    when(verifier.verify(anyLong(), any(), any()))
        .thenAnswer(
            inv ->
                new Verification(
                    ((ScanQualityResult) inv.getArgument(2)).blurry()
                        ? ScanQualityLlmVerdict.CONFIRMED
                        : ScanQualityLlmVerdict.DISMISSED,
                    "Lý do, có dấu phẩy",
                    "gpt-test",
                    Instant.EPOCH,
                    new LlmVerdict(
                        ScanQualityLlmVerdict.DISMISSED, "x", "A \"dark\" room, at night", true, null)));

    Llm llm = new Llm(verifier, new ScanQualityProperties(null, "gpt-test", null, null), "none");
    ScanQualityEvaluation.run(dir, dir.resolve("out"), DEFAULTS, llm);

    assertThat(Files.readString(dir.resolve("out/results.csv")))
        .contains("llm_scene,llm_subject_detail_visible,llm_look_intentional")
        .contains(",\"A \"\"dark\"\" room, at night\",true,\n");
    assertThat(Files.readString(dir.resolve("out/summary.md")))
        .contains("| Mờ | D' | 1 | 0 | 0 | 3 | 100.0% | 100.0% |")
        .contains("| Phơi sáng | D' | 0 | 0 | 0 | 4 | – | – |")
        .contains("| Mờ | 1 | 0 | 1 | 0 |")
        .contains("| Phơi sáng | 1 | 1 | 0 | 0 |")
        .contains("- LLM: model gpt-test, reasoning effort none, detail high, cạnh ảnh 1024 px")
        .contains("(UNVERIFIED): 0");
  }

  @Test
  @DisplayName("UC57: nhãn sai chính tả → báo đúng dòng của labels.csv")
  void invalidLabel() throws IOException {
    Files.writeString(dir.resolve("labels.csv"), "file,blur,exposure,note\nsharp.png,SHRP,CORRECT,\n");

    assertThatThrownBy(
            () -> ScanQualityEvaluation.run(dir, dir.resolve("out"), DEFAULTS, null))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("dòng 2");
  }

  private void write(String name, BufferedImage image) throws IOException {
    ImageIO.write(image, "png", dir.resolve(name).toFile());
  }
}
