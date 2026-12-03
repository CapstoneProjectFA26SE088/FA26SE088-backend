package com.fa26se088.filmlink.dto.common.profile;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * BR-71: khoảng giá trị của profile scan / in và hai cách xử lý giá trị ngoài khoảng. Lớp thuần
 * (không Spring), dùng chung cho {@code ai} (kẹp đề xuất của LLM), {@code order} (kẹp lại profile
 * client gửi khi tạo đơn) và {@code lab} (kiểm profile mặc định lab nhập tay).
 *
 * <ul>
 *   <li>{@link #clamp}: kẹp âm thầm về biên — dùng cho giá trị AI / client gửi.
 *   <li>{@link #violations}: liệt kê trường ngoài khoảng — lab nhập tay thì báo 400, không kẹp.
 * </ul>
 *
 * <p>Khoảng giá trị cũng được trả qua {@code GET /api/v1/ai/scan-print-profiles/ranges} ({@link
 * #scanRanges()}, {@link #printRanges()}) để web / mobile dựng slider, không hard-code hai nơi.
 */
public final class ProfileValidator {

  public static final int SCAN_MIN = -100;
  public static final int SCAN_MAX = 100;
  public static final BigDecimal DENSITY_MIN = new BigDecimal("-2.0");
  public static final BigDecimal DENSITY_MAX = new BigDecimal("2.0");
  public static final BigDecimal DENSITY_STEP = new BigDecimal("0.1");
  public static final int DENSITY_SCALE = 1;
  public static final int BRIGHTNESS_MIN = -100;
  public static final int BRIGHTNESS_MAX = 100;
  public static final int COLOR_BALANCE_MIN = -50;
  public static final int COLOR_BALANCE_MAX = 50;
  public static final PaperSurface DEFAULT_PAPER_SURFACE = PaperSurface.LUSTRE;

  public static final String TEMPERATURE = "temperature";
  public static final String TINT = "tint";
  public static final String SATURATION = "saturation";
  public static final String CONTRAST = "contrast";
  public static final String DENSITY = "density";
  public static final String BRIGHTNESS = "brightness";
  public static final String CYAN = "cyan";
  public static final String MAGENTA = "magenta";
  public static final String YELLOW = "yellow";
  public static final String PAPER_SURFACE = "paperSurface";

  /** Thứ tự trường cố định (giải thích, {@code clampedFields}, khoảng giá trị). */
  public static final List<String> FIELDS =
      List.of(
          TEMPERATURE, TINT, SATURATION, CONTRAST, DENSITY, BRIGHTNESS, CYAN, MAGENTA, YELLOW,
          PAPER_SURFACE);

  /** Profile trung tính (nguồn {@code NEUTRAL}): mọi giá trị 0, giấy LUSTRE. */
  public static final ScanPrintProfile NEUTRAL =
      new ScanPrintProfile(
          new ScanProfile(0, 0, 0, 0, BigDecimal.ZERO.setScale(DENSITY_SCALE)),
          new PrintProfile(0, 0, 0, 0, DEFAULT_PAPER_SURFACE));

  private static final BigDecimal ONE_STEP = BigDecimal.ONE;

  private ProfileValidator() {}

  /**
   * Khoảng của một trường số.
   *
   * @param min giá trị nhỏ nhất
   * @param max giá trị lớn nhất
   * @param step bước nhảy của slider
   */
  public record Range(BigDecimal min, BigDecimal max, BigDecimal step) {}

  /** Khoảng của các trường scan, theo thứ tự {@link #FIELDS}. */
  public static Map<String, Range> scanRanges() {
    Map<String, Range> ranges = new LinkedHashMap<>();
    Range scan = intRange(SCAN_MIN, SCAN_MAX);
    ranges.put(TEMPERATURE, scan);
    ranges.put(TINT, scan);
    ranges.put(SATURATION, scan);
    ranges.put(CONTRAST, scan);
    ranges.put(DENSITY, new Range(DENSITY_MIN, DENSITY_MAX, DENSITY_STEP));
    return ranges;
  }

  /** Khoảng của các trường in dạng số, theo thứ tự {@link #FIELDS}. */
  public static Map<String, Range> printRanges() {
    Map<String, Range> ranges = new LinkedHashMap<>();
    ranges.put(BRIGHTNESS, intRange(BRIGHTNESS_MIN, BRIGHTNESS_MAX));
    Range balance = intRange(COLOR_BALANCE_MIN, COLOR_BALANCE_MAX);
    ranges.put(CYAN, balance);
    ranges.put(MAGENTA, balance);
    ranges.put(YELLOW, balance);
    return ranges;
  }

  /**
   * BR-71: kẹp từng giá trị vào khoảng; {@code density} làm tròn 0.1 (HALF_UP) rồi kẹp [-2, 2];
   * {@code paperSurface} null → LUSTRE. Phần {@code scan} / {@code print} null được thay bằng phần
   * tương ứng của {@link #NEUTRAL}; {@code density} null → 0.0.
   */
  public static ScanPrintProfile clamp(ScanPrintProfile profile) {
    if (profile == null) {
      return NEUTRAL;
    }
    ScanProfile scan = profile.scan() == null ? NEUTRAL.scan() : profile.scan();
    PrintProfile print = profile.print() == null ? NEUTRAL.print() : profile.print();
    return new ScanPrintProfile(
        new ScanProfile(
            clamp(scan.temperature(), SCAN_MIN, SCAN_MAX),
            clamp(scan.tint(), SCAN_MIN, SCAN_MAX),
            clamp(scan.saturation(), SCAN_MIN, SCAN_MAX),
            clamp(scan.contrast(), SCAN_MIN, SCAN_MAX),
            clampDensity(scan.density())),
        new PrintProfile(
            clamp(print.brightness(), BRIGHTNESS_MIN, BRIGHTNESS_MAX),
            clamp(print.cyan(), COLOR_BALANCE_MIN, COLOR_BALANCE_MAX),
            clamp(print.magenta(), COLOR_BALANCE_MIN, COLOR_BALANCE_MAX),
            clamp(print.yellow(), COLOR_BALANCE_MIN, COLOR_BALANCE_MAX),
            print.paperSurface() == null ? DEFAULT_PAPER_SURFACE : print.paperSurface()));
  }

  /**
   * Các trường số nằm ngoài khoảng (sẽ bị {@link #clamp} đổi giá trị), theo thứ tự {@link
   * #FIELDS}. Chỉ làm tròn {@code density} (không vượt biên) thì không tính là bị kẹp.
   */
  public static List<String> clampedFields(ScanPrintProfile profile) {
    List<String> fields = new ArrayList<>();
    if (profile == null) {
      return fields;
    }
    ScanProfile scan = profile.scan();
    if (scan != null) {
      addIfOutside(fields, TEMPERATURE, scan.temperature(), SCAN_MIN, SCAN_MAX);
      addIfOutside(fields, TINT, scan.tint(), SCAN_MIN, SCAN_MAX);
      addIfOutside(fields, SATURATION, scan.saturation(), SCAN_MIN, SCAN_MAX);
      addIfOutside(fields, CONTRAST, scan.contrast(), SCAN_MIN, SCAN_MAX);
      if (scan.density() != null
          && (scan.density().compareTo(DENSITY_MIN) < 0
              || scan.density().compareTo(DENSITY_MAX) > 0)) {
        fields.add(DENSITY);
      }
    }
    PrintProfile print = profile.print();
    if (print != null) {
      addIfOutside(fields, BRIGHTNESS, print.brightness(), BRIGHTNESS_MIN, BRIGHTNESS_MAX);
      addIfOutside(fields, CYAN, print.cyan(), COLOR_BALANCE_MIN, COLOR_BALANCE_MAX);
      addIfOutside(fields, MAGENTA, print.magenta(), COLOR_BALANCE_MIN, COLOR_BALANCE_MAX);
      addIfOutside(fields, YELLOW, print.yellow(), COLOR_BALANCE_MIN, COLOR_BALANCE_MAX);
    }
    return fields;
  }

  /**
   * BR-71, UC77: kiểm profile lab nhập tay; trả {@code field → thông điệp} (rỗng = hợp lệ). Không
   * kẹp: {@code scan}, {@code print}, {@code density}, {@code paperSurface} bắt buộc; {@code
   * density} phải là bội của 0.1.
   */
  public static Map<String, String> violations(ScanPrintProfile profile) {
    Map<String, String> errors = new LinkedHashMap<>();
    if (profile == null) {
      errors.put("profile", "Thiếu profile.");
      return errors;
    }
    ScanProfile scan = profile.scan();
    if (scan == null) {
      errors.put("scan", "Thiếu phần scan.");
    } else {
      checkRange(errors, "scan." + TEMPERATURE, scan.temperature(), SCAN_MIN, SCAN_MAX);
      checkRange(errors, "scan." + TINT, scan.tint(), SCAN_MIN, SCAN_MAX);
      checkRange(errors, "scan." + SATURATION, scan.saturation(), SCAN_MIN, SCAN_MAX);
      checkRange(errors, "scan." + CONTRAST, scan.contrast(), SCAN_MIN, SCAN_MAX);
      BigDecimal density = scan.density();
      if (density == null
          || density.compareTo(DENSITY_MIN) < 0
          || density.compareTo(DENSITY_MAX) > 0
          || density.remainder(DENSITY_STEP).signum() != 0) {
        errors.put(
            "scan." + DENSITY,
            "density phải từ " + DENSITY_MIN + " đến " + DENSITY_MAX + ", bước " + DENSITY_STEP
                + ".");
      }
    }
    PrintProfile print = profile.print();
    if (print == null) {
      errors.put("print", "Thiếu phần in.");
    } else {
      checkRange(errors, "print." + BRIGHTNESS, print.brightness(), BRIGHTNESS_MIN, BRIGHTNESS_MAX);
      checkRange(errors, "print." + CYAN, print.cyan(), COLOR_BALANCE_MIN, COLOR_BALANCE_MAX);
      checkRange(errors, "print." + MAGENTA, print.magenta(), COLOR_BALANCE_MIN, COLOR_BALANCE_MAX);
      checkRange(errors, "print." + YELLOW, print.yellow(), COLOR_BALANCE_MIN, COLOR_BALANCE_MAX);
      if (print.paperSurface() == null) {
        errors.put("print." + PAPER_SURFACE, "Thiếu bề mặt giấy (GLOSS, LUSTRE hoặc MATTE).");
      }
    }
    return errors;
  }

  private static int clamp(int value, int min, int max) {
    return Math.max(min, Math.min(max, value));
  }

  private static BigDecimal clampDensity(BigDecimal density) {
    if (density == null) {
      return NEUTRAL.scan().density();
    }
    BigDecimal rounded = density.setScale(DENSITY_SCALE, RoundingMode.HALF_UP);
    if (rounded.compareTo(DENSITY_MIN) < 0) {
      return DENSITY_MIN;
    }
    if (rounded.compareTo(DENSITY_MAX) > 0) {
      return DENSITY_MAX;
    }
    return rounded;
  }

  private static void addIfOutside(List<String> fields, String field, int value, int min, int max) {
    if (value < min || value > max) {
      fields.add(field);
    }
  }

  private static void checkRange(
      Map<String, String> errors, String field, int value, int min, int max) {
    if (value < min || value > max) {
      errors.put(field, field + " phải từ " + min + " đến " + max + ".");
    }
  }

  private static Range intRange(int min, int max) {
    return new Range(BigDecimal.valueOf(min), BigDecimal.valueOf(max), ONE_STEP);
  }
}
