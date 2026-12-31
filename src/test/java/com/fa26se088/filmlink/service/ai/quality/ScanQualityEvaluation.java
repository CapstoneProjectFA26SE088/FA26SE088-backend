package com.fa26se088.filmlink.service.ai.quality;

import com.fa26se088.filmlink.entity.ai.enums.ExposureAssessment;
import com.fa26se088.filmlink.entity.ai.enums.ScanQualityLlmVerdict;
import com.fa26se088.filmlink.service.ai.image.ImageCodec;
import com.fa26se088.filmlink.service.ai.impl.ScanQualityLlmVerifier;
import com.fa26se088.filmlink.service.ai.impl.ScanQualityLlmVerifier.Verification;
import com.fa26se088.filmlink.service.ai.impl.ScanQualityProperties;
import com.fa26se088.filmlink.service.ai.quality.ScanQualityLlmVerdictParser.LlmVerdict;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

/**
 * UC57: bộ đo độ chính xác. Đọc ảnh và {@code labels.csv}, chạy thuật toán (A) và tuỳ chọn LLM xác
 * nhận lại (D'), ghi {@code results.csv} và {@code summary.md}.
 */
final class ScanQualityEvaluation {

  private static final String HEADER = "file,blur,exposure,note";
  private static final int[] SWEEP_SHARPNESS = {25, 50, 75, 100, 150, 200, 300};
  private static final int[] SWEEP_STD_DEV = {6, 8, 12, 16};

  private ScanQualityEvaluation() {}

  enum BlurLabel {
    SHARP,
    BLURRY
  }

  /** {@code *_INTENTIONAL}: cố tình tối / sáng, đáp án đúng là không cảnh báo. */
  enum ExposureLabel {
    CORRECT,
    UNDER,
    OVER,
    UNDER_INTENTIONAL,
    OVER_INTENTIONAL;

    boolean isDefect() {
      return this == UNDER || this == OVER;
    }
  }

  /** @param verification {@code null} khi không chạy D' hoặc ảnh không bị gắn cờ */
  record Row(
      String file,
      BlurLabel blur,
      ExposureLabel exposure,
      ScanQualityResult result,
      Verification verification) {

    ScanQualityLlmVerdict verdict() {
      if (!ScanQualityDecision.needsVerification(result.blurry(), result.exposure())) {
        return ScanQualityLlmVerdict.NOT_APPLICABLE;
      }
      return verification == null ? ScanQualityLlmVerdict.UNVERIFIED : verification.verdict();
    }

    boolean kept() {
      return verdict() != ScanQualityLlmVerdict.DISMISSED;
    }

    boolean exposureFlag() {
      return result.exposure() != ExposureAssessment.CORRECT;
    }
  }

  record Confusion(int tp, int fp, int fn, int tn) {

    static Confusion of(List<Row> rows, Predicate<Row> actual, Predicate<Row> predicted) {
      int[] counts = new int[4];
      for (Row row : rows) {
        int index = (predicted.test(row) ? 0 : 2) + (actual.test(row) == predicted.test(row) ? 0 : 1);
        counts[index]++;
      }
      // 0: báo đúng, 1: báo nhầm, 2: đúng không báo, 3: bỏ sót.
      return new Confusion(counts[0], counts[1], counts[3], counts[2]);
    }

    String precision() {
      return percent(tp, tp + fp);
    }

    String recall() {
      return percent(tp, tp + fn);
    }

    private static String percent(int part, int whole) {
      return whole == 0 ? "–" : String.format(Locale.ROOT, "%.1f%%", 100.0 * part / whole);
    }
  }

  /** LLM của D' và cấu hình nó dùng (ghi vào {@code summary.md}). */
  record Llm(
      ScanQualityLlmVerifier verifier, ScanQualityProperties properties, String reasoningEffort) {}

  /** @param llm {@code null} = chỉ chạy A */
  static List<Row> run(Path inputDir, Path outputDir, ScanQualityThresholds thresholds, Llm llm)
      throws IOException {
    ScanQualityLlmVerifier verifier = llm == null ? null : llm.verifier();
    List<Row> rows = new ArrayList<>();
    List<String> lines = Files.readAllLines(inputDir.resolve("labels.csv"), StandardCharsets.UTF_8);
    String header = lines.isEmpty() ? "" : lines.get(0).replace("\uFEFF", "").strip();
    if (!HEADER.equals(header)) {
      throw new IllegalArgumentException("Dòng đầu labels.csv phải là: " + HEADER);
    }
    for (int i = 1; i < lines.size(); i++) {
      if (!lines.get(i).isBlank()) {
        rows.add(evaluate(inputDir, lines.get(i), i + 1, thresholds, verifier));
      }
    }
    if (rows.isEmpty()) {
      throw new IllegalArgumentException("labels.csv chưa có ảnh nào.");
    }
    Files.createDirectories(outputDir);
    Files.writeString(outputDir.resolve("results.csv"), csv(rows, llm != null));
    Files.writeString(outputDir.resolve("summary.md"), summary(rows, thresholds, llm));
    return rows;
  }

  private static Row evaluate(
      Path inputDir,
      String line,
      int lineNumber,
      ScanQualityThresholds thresholds,
      ScanQualityLlmVerifier verifier) {
    try {
      String[] cells = line.split(",", 4);
      if (cells.length < 3) {
        throw new IllegalArgumentException("thiếu cột");
      }
      String file = cells[0].strip();
      BlurLabel blur = BlurLabel.valueOf(cells[1].strip());
      ExposureLabel exposure = ExposureLabel.valueOf(cells[2].strip());
      BufferedImage image = ImageCodec.decode(Files.readAllBytes(inputDir.resolve(file)));
      ScanQualityResult result =
          ScanQualityCalculator.assess(image, image.getWidth(), image.getHeight(), thresholds);
      Verification verification =
          verifier != null
                  && ScanQualityDecision.needsVerification(result.blurry(), result.exposure())
              ? verifier.verify((long) lineNumber, image, result)
              : null;
      return new Row(file, blur, exposure, result, verification);
    } catch (IOException | RuntimeException ex) {
      throw new IllegalArgumentException(
          "labels.csv dòng " + lineNumber + ": " + line + " → " + ex, ex);
    }
  }

  private static String csv(List<Row> rows, boolean withLlm) {
    StringBuilder out =
        new StringBuilder(
            "\uFEFFfile,label_blur,label_exposure,sharpness_score,luma_std_dev,dark_pct,bright_pct,"
                + "mean_luma,a_low_detail,a_blurry,a_exposure,a_resolution_sufficient,llm_verdict,"
                + "llm_reason,effective_warning,a_blur_ok,a_exposure_ok,d_blur_ok,d_exposure_ok,"
                + "llm_scene,llm_subject_detail_visible,llm_look_intentional\n");
    for (Row row : rows) {
      ScanQualityResult r = row.result();
      LlmVerdict answer = row.verification() == null ? null : row.verification().answer();
      boolean blurDefect = row.blur() == BlurLabel.BLURRY;
      boolean exposureDefect = row.exposure().isDefect();
      out.append(
          String.format(
              Locale.ROOT,
              "%s,%s,%s,%s,%s,%.2f,%.2f,%.2f,%b,%b,%s,%b,%s,%s,%b,%b,%b,%s,%s,%s,%s,%s\n",
              quote(row.file()),
              row.blur(),
              row.exposure(),
              r.sharpnessScore(),
              r.lumaStdDev(),
              r.darkPct(),
              r.brightPct(),
              r.meanLuma(),
              r.lowDetail(),
              r.blurry(),
              r.exposure(),
              r.resolutionSufficient(),
              withLlm ? row.verdict() : "",
              quote(row.verification() == null ? "" : row.verification().reason()),
              ScanQualityDecision.effectiveWarning(
                  r.resolutionSufficient(), r.blurry(), r.exposure(), row.verdict()),
              r.blurry() == blurDefect,
              row.exposureFlag() == exposureDefect,
              withLlm ? (r.blurry() && row.kept()) == blurDefect : "",
              withLlm ? (row.exposureFlag() && row.kept()) == exposureDefect : "",
              quote(answer == null ? "" : text(answer.scene())),
              answer == null ? "" : text(answer.subjectDetailVisible()),
              answer == null ? "" : text(answer.lookIntentional())));
    }
    return out.toString();
  }

  private static String summary(List<Row> rows, ScanQualityThresholds thresholds, Llm llm) {
    boolean withLlm = llm != null;
    Predicate<Row> blurDefect = row -> row.blur() == BlurLabel.BLURRY;
    Predicate<Row> exposureDefect = row -> row.exposure().isDefect();
    StringBuilder out = new StringBuilder("# UC57: kết quả đo độ chính xác\n\n");
    out.append("- Số ảnh: ").append(rows.size()).append('\n');
    out.append("- Ngưỡng: ").append(thresholds).append('\n');
    if (withLlm) {
      ScanQualityProperties properties = llm.properties();
      out.append("- LLM: model ").append(properties.llmModel());
      out.append(", reasoning effort ").append(llm.reasoningEffort());
      out.append(", detail ").append(properties.imageDetail());
      out.append(", cạnh ảnh ").append(properties.imageEdgePx()).append(" px\n");
      long unverified =
          rows.stream().filter(row -> row.verdict() == ScanQualityLlmVerdict.UNVERIFIED).count();
      out.append("- Ảnh LLM chưa xác nhận được (UNVERIFIED): ").append(unverified).append('\n');
    } else {
      out.append("- Chưa chạy D' (thêm `-DscanQuality.evalLlm=true`)\n");
    }
    out.append("\nTP = báo đúng, FP = báo nhầm, FN = bỏ sót, TN = đúng là không báo.\n\n");
    out.append("| Tiêu chí | Cách | TP | FP | FN | TN | Precision | Recall |\n");
    out.append("|---|---|---:|---:|---:|---:|---:|---:|\n");
    append(out, "Mờ", "A", Confusion.of(rows, blurDefect, row -> row.result().blurry()));
    if (withLlm) {
      append(
          out,
          "Mờ",
          "D'",
          Confusion.of(rows, blurDefect, row -> row.result().blurry() && row.kept()));
    }
    append(out, "Phơi sáng", "A", Confusion.of(rows, exposureDefect, Row::exposureFlag));
    if (withLlm) {
      append(
          out,
          "Phơi sáng",
          "D'",
          Confusion.of(rows, exposureDefect, row -> row.exposureFlag() && row.kept()));
    }

    if (withLlm) {
      out.append("\n## D' theo loại cờ\n\nẢnh có cả hai cờ được tính ở cả hai dòng.\n\n");
      out.append("| Loại cờ | A gắn cờ | LLM gỡ cờ | LLM giữ cờ | Chưa xác nhận được |\n");
      out.append("|---|---:|---:|---:|---:|\n");
      appendFlag(out, "Mờ", rows.stream().filter(row -> row.result().blurry()).toList());
      appendFlag(out, "Phơi sáng", rows.stream().filter(Row::exposureFlag).toList());
    }

    out.append("\n## Quét ngưỡng độ nét (tiêu chí mờ, chỉ A)\n\nMỗi ô: precision / recall.\n\n");
    out.append("| minSharpness |");
    for (int stdDev : SWEEP_STD_DEV) {
      out.append(" lowDetailStdDev ").append(stdDev).append(" |");
    }
    out.append("\n|---:|").append("---:|".repeat(SWEEP_STD_DEV.length)).append('\n');
    for (int sharpness : SWEEP_SHARPNESS) {
      out.append("| ").append(sharpness).append(" |");
      for (int stdDev : SWEEP_STD_DEV) {
        Confusion cell =
            Confusion.of(rows, blurDefect, row -> blurryAt(row.result(), sharpness, stdDev));
        out.append(' ').append(cell.precision()).append(" / ").append(cell.recall()).append(" |");
      }
      out.append('\n');
    }
    return out.toString();
  }

  /** Cùng quy tắc với {@link ScanQualityCalculator#assess}; hai số đo không phụ thuộc ngưỡng này. */
  private static boolean blurryAt(ScanQualityResult result, int minSharpness, int lowDetailStdDev) {
    return result.lumaStdDev().compareTo(BigDecimal.valueOf(lowDetailStdDev)) >= 0
        && result.sharpnessScore().compareTo(BigDecimal.valueOf(minSharpness)) < 0;
  }

  private static void append(StringBuilder out, String criterion, String approach, Confusion c) {
    out.append(
        String.format(
            "| %s | %s | %d | %d | %d | %d | %s | %s |\n",
            criterion, approach, c.tp(), c.fp(), c.fn(), c.tn(), c.precision(), c.recall()));
  }

  private static void appendFlag(StringBuilder out, String flag, List<Row> flagged) {
    out.append("| ").append(flag).append(" | ").append(flagged.size());
    for (ScanQualityLlmVerdict verdict :
        List.of(
            ScanQualityLlmVerdict.DISMISSED,
            ScanQualityLlmVerdict.CONFIRMED,
            ScanQualityLlmVerdict.UNVERIFIED)) {
      out.append(" | ").append(flagged.stream().filter(row -> row.verdict() == verdict).count());
    }
    out.append(" |\n");
  }

  private static String text(Object value) {
    return value == null ? "" : value.toString();
  }

  private static String quote(String text) {
    return '"' + text.replace("\"", "\"\"") + '"';
  }
}
