package com.fa26se088.filmlink.service.ai.image;

import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;

/**
 * Đọc / ghi ảnh cho các tính năng AI xử lý ảnh (F-25 giả lập film; F-27 âm bản → dương bản dùng
 * lại). Lớp thuần, không Spring, không trạng thái.
 *
 * <p>Mọi ảnh trong pipeline là {@link BufferedImage#TYPE_INT_RGB}, nên các bước sau đọc / ghi trực
 * tiếp mảng {@code int[]} qua {@link #pixels(BufferedImage)}.
 *
 * <p>Lỗi đầu vào (không phải JPG / PNG, quá 10 MB, hỏng, quá lớn về pixel) ném {@link
 * BusinessException} {@code VALIDATION_ERROR} kèm {@code field = file}, {@code messageCode = MSG08}.
 *
 * <p>F-27 (UC78) dùng overload {@link #decode(byte[], long, Set, int)}: nhận thêm TIFF (reader có sẵn
 * của JDK), giới hạn byte riêng (20 MB) và đọc lấy mẫu thưa khi ảnh lớn hơn nhiều so với cạnh đích.
 * {@link #decode(byte[])} giữ nguyên hành vi của F-25.
 */
public final class ImageCodec {

  public static final long MAX_INPUT_BYTES = 10L * 1024L * 1024L;

  /** Chặn ảnh "bom giải nén": 10 MB JPEG/PNG có thể khai báo hàng tỉ pixel. */
  public static final long MAX_INPUT_PIXELS = 60_000_000L;

  public static final int MAX_INPUT_EDGE = 12_000;

  public static final String MSG08 = "MSG08";

  private static final byte[] JPEG_MAGIC = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
  private static final byte[] PNG_MAGIC = {
    (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
  };

  /** TIFF little-endian {@code II*\0}. */
  private static final byte[] TIFF_LE_MAGIC = {0x49, 0x49, 0x2A, 0x00};

  /** TIFF big-endian {@code MM\0*}. */
  private static final byte[] TIFF_BE_MAGIC = {0x4D, 0x4D, 0x00, 0x2A};

  /** Định dạng F-25 nhận ({@link #decode(byte[])}). */
  public static final Set<InputFormat> JPEG_PNG = Set.of(InputFormat.JPEG, InputFormat.PNG);

  private static final long MB = 1024L * 1024L;

  private ImageCodec() {}

  /** Định dạng nhận diện bằng magic bytes. */
  public enum InputFormat {
    JPEG("jpeg"),
    PNG("png"),
    /** F-27: đọc bằng TIFF reader có sẵn của JDK ({@code javax.imageio}, từ Java 9). */
    TIFF("tiff");

    private final String imageIoName;

    InputFormat(String imageIoName) {
      this.imageIoName = imageIoName;
    }
  }

  /**
   * JPEG bắt đầu {@code FF D8 FF}, PNG bắt đầu 8 byte chữ ký, TIFF bắt đầu {@code II*\0} hoặc
   * {@code MM\0*}; khác thì {@code null}.
   */
  public static InputFormat detect(byte[] content) {
    if (startsWith(content, JPEG_MAGIC)) {
      return InputFormat.JPEG;
    }
    if (startsWith(content, PNG_MAGIC)) {
      return InputFormat.PNG;
    }
    if (startsWith(content, TIFF_LE_MAGIC) || startsWith(content, TIFF_BE_MAGIC)) {
      return InputFormat.TIFF;
    }
    return null;
  }

  /**
   * Giải mã JPG / PNG (≤ 10 MB) thành ảnh {@code TYPE_INT_RGB}. PNG trong suốt được đặt lên nền
   * trắng. TIFF bị từ chối (MSG08) như F-25 trước đây.
   */
  public static BufferedImage decode(byte[] content) {
    return decode(content, MAX_INPUT_BYTES, JPEG_PNG, 0);
  }

  /**
   * Giải mã với giới hạn riêng (F-27).
   *
   * @param maxBytes dung lượng tối đa, quá thì MSG08
   * @param allowed định dạng nhận; khác thì MSG08
   * @param subsampleToEdge {@code > 0}: nếu cạnh dài lớn hơn ít nhất 2 lần giá trị này thì reader
   *     chỉ đọc 1 trên {@code n} điểm ảnh mỗi chiều ({@code n = cạnh dài / subsampleToEdge}, chia
   *     nguyên), nên ảnh nhận được vẫn có cạnh dài ≥ {@code subsampleToEdge} mà không phải giữ cả ảnh
   *     gốc trong RAM. {@code 0} = đọc đủ. Tất định: cùng byte, cùng tham số → cùng ảnh.
   */
  public static BufferedImage decode(
      byte[] content, long maxBytes, Set<InputFormat> allowed, int subsampleToEdge) {
    if (content == null || content.length == 0) {
      throw invalidImage("File ảnh trống.");
    }
    if (content.length > maxBytes) {
      throw invalidImage("Ảnh vượt quá " + maxBytes / MB + " MB.");
    }
    InputFormat format = detect(content);
    if (format == null || !allowed.contains(format)) {
      throw invalidImage(
          allowed.contains(InputFormat.TIFF)
              ? "Chỉ nhận ảnh JPG, PNG hoặc TIFF."
              : "Chỉ nhận ảnh JPG hoặc PNG.");
    }
    Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName(format.imageIoName);
    if (!readers.hasNext()) {
      throw new IllegalStateException("JVM không có ImageReader cho " + format);
    }
    ImageReader reader = readers.next();
    BufferedImage source;
    try (ImageInputStream input =
        new MemoryCacheImageInputStream(new ByteArrayInputStream(content))) {
      reader.setInput(input, true, true);
      int width = reader.getWidth(0);
      int height = reader.getHeight(0);
      if (width < 1
          || height < 1
          || width > MAX_INPUT_EDGE
          || height > MAX_INPUT_EDGE
          || (long) width * height > MAX_INPUT_PIXELS) {
        throw invalidImage(
            "Ảnh "
                + width
                + "×"
                + height
                + " px quá lớn; cạnh tối đa "
                + MAX_INPUT_EDGE
                + " px.");
      }
      ImageReadParam param = reader.getDefaultReadParam();
      int longEdge = Math.max(width, height);
      if (subsampleToEdge > 0 && longEdge >= 2 * subsampleToEdge) {
        int step = longEdge / subsampleToEdge;
        param.setSourceSubsampling(step, step, 0, 0);
      }
      source = reader.read(0, param);
    } catch (IOException | RuntimeException ex) {
      if (ex instanceof BusinessException business) {
        throw business;
      }
      throw invalidImage("Không đọc được ảnh (file hỏng hoặc định dạng màu không hỗ trợ).");
    } finally {
      reader.dispose();
    }
    if (source == null) {
      throw invalidImage("Không đọc được ảnh.");
    }
    return toRgb(source);
  }

  /** Chép sang ảnh {@code TYPE_INT_RGB} mới (luôn là bản sao, nền trắng cho vùng trong suốt). */
  public static BufferedImage toRgb(BufferedImage source) {
    BufferedImage rgb =
        new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB);
    Graphics2D g = rgb.createGraphics();
    try {
      g.setColor(Color.WHITE);
      g.fillRect(0, 0, rgb.getWidth(), rgb.getHeight());
      g.drawImage(source, 0, 0, null);
    } finally {
      g.dispose();
    }
    return rgb;
  }

  /**
   * Thu nhỏ để cạnh dài ≤ {@code maxEdge} bằng nội suy bilinear tự viết (số nguyên + {@code double}
   * làm tròn rõ ràng, không phụ thuộc Java2D). Không phóng to: ảnh đã nhỏ hơn thì trả nguyên ảnh.
   */
  public static BufferedImage resizeToMaxEdge(BufferedImage image, int maxEdge) {
    int width = image.getWidth();
    int height = image.getHeight();
    int longEdge = Math.max(width, height);
    if (longEdge <= maxEdge) {
      return image;
    }
    double scale = (double) maxEdge / longEdge;
    int newWidth = Math.max(1, (int) Math.round(width * scale));
    int newHeight = Math.max(1, (int) Math.round(height * scale));
    if (width >= height) {
      newWidth = maxEdge;
    } else {
      newHeight = maxEdge;
    }
    int[] src = pixels(image);
    BufferedImage result = new BufferedImage(newWidth, newHeight, BufferedImage.TYPE_INT_RGB);
    int[] dst = pixels(result);
    double xRatio = (double) width / newWidth;
    double yRatio = (double) height / newHeight;
    for (int y = 0; y < newHeight; y++) {
      double sy = Math.max(0.0, (y + 0.5) * yRatio - 0.5);
      int y0 = Math.min((int) sy, height - 1);
      int y1 = Math.min(y0 + 1, height - 1);
      double fy = sy - y0;
      for (int x = 0; x < newWidth; x++) {
        double sx = Math.max(0.0, (x + 0.5) * xRatio - 0.5);
        int x0 = Math.min((int) sx, width - 1);
        int x1 = Math.min(x0 + 1, width - 1);
        double fx = sx - x0;
        int p00 = src[y0 * width + x0];
        int p10 = src[y0 * width + x1];
        int p01 = src[y1 * width + x0];
        int p11 = src[y1 * width + x1];
        int r = lerp2(p00 >> 16 & 0xFF, p10 >> 16 & 0xFF, p01 >> 16 & 0xFF, p11 >> 16 & 0xFF, fx, fy);
        int g = lerp2(p00 >> 8 & 0xFF, p10 >> 8 & 0xFF, p01 >> 8 & 0xFF, p11 >> 8 & 0xFF, fx, fy);
        int b = lerp2(p00 & 0xFF, p10 & 0xFF, p01 & 0xFF, p11 & 0xFF, fx, fy);
        dst[y * newWidth + x] = rgb(r, g, b);
      }
    }
    return result;
  }

  /** JPEG baseline chất lượng {@code quality} (0..1), không metadata ngoài JFIF mặc định. */
  public static byte[] encodeJpeg(BufferedImage image, double quality) {
    Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
    if (!writers.hasNext()) {
      throw new IllegalStateException("JVM không có ImageWriter cho JPEG");
    }
    ImageWriter writer = writers.next();
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (ImageOutputStream output = new MemoryCacheImageOutputStream(out)) {
      writer.setOutput(output);
      ImageWriteParam param = writer.getDefaultWriteParam();
      param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
      param.setCompressionQuality((float) quality);
      writer.write(null, new IIOImage(image, null, null), param);
    } catch (IOException ex) {
      throw new IllegalStateException("Không encode được ảnh JPEG", ex);
    } finally {
      writer.dispose();
    }
    return out.toByteArray();
  }

  public static String sha256Hex(byte[] content) {
    return HexFormat.of().formatHex(sha256(content));
  }

  public static byte[] sha256(byte[] content) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(content);
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("JVM không có SHA-256", ex);
    }
  }

  /** Mảng pixel {@code 0xRRGGBB} của ảnh {@code TYPE_INT_RGB} (ghi vào là sửa ảnh). */
  public static int[] pixels(BufferedImage image) {
    if (image.getType() != BufferedImage.TYPE_INT_RGB) {
      throw new IllegalArgumentException("Pipeline chỉ nhận ảnh TYPE_INT_RGB");
    }
    return ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
  }

  public static int rgb(int r, int g, int b) {
    return clamp(r) << 16 | clamp(g) << 8 | clamp(b);
  }

  public static int clamp(int value) {
    return value < 0 ? 0 : Math.min(value, 255);
  }

  /** Luminance Rec.709 bằng số nguyên: {@code (2126 R + 7152 G + 722 B) / 10000}, làm tròn. */
  public static int luma(int pixel) {
    int r = pixel >> 16 & 0xFF;
    int g = pixel >> 8 & 0xFF;
    int b = pixel & 0xFF;
    return (2126 * r + 7152 * g + 722 * b + 5000) / 10000;
  }

  private static int lerp2(int c00, int c10, int c01, int c11, double fx, double fy) {
    double top = c00 + (c10 - c00) * fx;
    double bottom = c01 + (c11 - c01) * fx;
    return (int) Math.round(top + (bottom - top) * fy);
  }

  private static boolean startsWith(byte[] content, byte[] magic) {
    if (content == null || content.length < magic.length) {
      return false;
    }
    for (int i = 0; i < magic.length; i++) {
      if (content[i] != magic[i]) {
        return false;
      }
    }
    return true;
  }

  /** MSG08: 400 {@code VALIDATION_ERROR}, {@code field = file}. */
  public static BusinessException invalidImage(String message) {
    return new BusinessException(
        ErrorCode.VALIDATION_ERROR, message, Map.of("field", "file", "messageCode", MSG08));
  }
}
