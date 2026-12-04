package com.fa26se088.filmlink.service.archive.impl;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.time.Year;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import org.apache.commons.imaging.formats.jpeg.exif.ExifRewriter;
import org.apache.commons.imaging.formats.jpeg.xmp.JpegXmpRewriter;
import org.apache.commons.imaging.formats.tiff.constants.TiffTagConstants;
import org.apache.commons.imaging.formats.tiff.write.TiffOutputDirectory;
import org.apache.commons.imaging.formats.tiff.write.TiffOutputSet;
import org.springframework.stereotype.Component;

/**
 * BR-69 (F-15): đóng bằng chứng bản quyền lên một ảnh xem trước. Không trạng thái, an toàn khi
 * gọi song song (mỗi lần gọi tạo {@link ImageWriter} và rewriter riêng).
 *
 * <p>Thứ tự cố định: decode → watermark góc dưới phải → encode JPEG → EXIF {@code Artist}/{@code
 * Copyright} → XMP {@code dc:creator}/{@code dc:rights} → SHA-256 trên byte cuối cùng.
 *
 * <p><b>Encode lại bỏ toàn bộ metadata của file gốc</b> (EXIF máy ảnh, GPS, ICC, XMP cũ…). Đây là
 * chủ ý: ảnh giao qua nền tảng chỉ mang metadata tác giả do FilmLink ghi, không lộ vị trí hay dữ
 * liệu riêng của lab (NFR-PRI).
 */
@Component
class CopyrightStamper {

  /** Thử lần lượt cho tới khi file cuối ≤ {@link ArchiveServiceImpl#MAX_SIZE_BYTES}. */
  static final List<Float> JPEG_QUALITIES = List.of(0.92f, 0.85f, 0.75f, 0.65f);

  static final String WATERMARK_SUFFIX = " · FilmLink";

  /**
   * BR-69: watermark + metadata tác giả + SHA-256 của file cuối.
   *
   * @param originalJpeg ảnh gốc đã qua {@code ArchiveServiceImpl#inspect} (JPEG, ≤ 5 MB, ≤ 2048 px)
   * @param holderName tên Photographer chủ đơn, ghi nguyên văn (có dấu) vào EXIF/XMP
   * @param year năm ghi trong chuỗi Copyright
   * @throws UnstampableImageException ảnh không decode được (CMYK, hỏng phần dữ liệu ảnh) hoặc vẫn
   *     > 5 MB ở chất lượng thấp nhất
   */
  StampedImage stamp(byte[] originalJpeg, String holderName, Year year) {
    Objects.requireNonNull(originalJpeg, "originalJpeg");
    Objects.requireNonNull(holderName, "holderName");
    Objects.requireNonNull(year, "year");
    BufferedImage image = decode(originalJpeg);
    drawWatermark(image, holderName);

    String copyright = copyrightText(holderName, year);
    for (float quality : JPEG_QUALITIES) {
      byte[] encoded = encodeJpeg(image, quality);
      if (encoded.length > ArchiveServiceImpl.MAX_SIZE_BYTES) {
        continue;
      }
      byte[] stamped = writeXmp(writeExif(encoded, holderName, copyright), holderName, copyright);
      if (stamped.length <= ArchiveServiceImpl.MAX_SIZE_BYTES) {
        return new StampedImage(stamped, image.getWidth(), image.getHeight(), sha256Hex(stamped));
      }
    }
    throw new UnstampableImageException(UnstampableImageException.Reason.TOO_LARGE);
  }

  static String copyrightText(String holderName, Year year) {
    return "© " + year + " " + holderName;
  }

  static String watermarkText(String holderName) {
    return "© " + holderName + WATERMARK_SUFFIX;
  }

  /** Bỏ dấu tiếng Việt, chỉ dùng cho watermark khi font không vẽ được ký tự có dấu. */
  static String stripDiacritics(String text) {
    String decomposed = Normalizer.normalize(text, Normalizer.Form.NFD);
    return decomposed.replaceAll("\\p{M}", "").replace('đ', 'd').replace('Đ', 'D');
  }

  /** Ảnh về {@code TYPE_INT_RGB} (ảnh xám, BGR… vẽ lại); không đọc được → {@code UNDECODABLE}. */
  private static BufferedImage decode(byte[] jpeg) {
    BufferedImage source;
    try {
      source = ImageIO.read(new ByteArrayInputStream(jpeg));
    } catch (IOException | RuntimeException ex) {
      throw new UnstampableImageException(UnstampableImageException.Reason.UNDECODABLE, ex);
    }
    if (source == null) {
      throw new UnstampableImageException(UnstampableImageException.Reason.UNDECODABLE);
    }
    if (source.getType() == BufferedImage.TYPE_INT_RGB) {
      return source;
    }
    BufferedImage rgb =
        new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB);
    Graphics2D g = rgb.createGraphics();
    try {
      g.drawImage(source, 0, 0, null);
    } finally {
      g.dispose();
    }
    return rgb;
  }

  /**
   * BR-69: chữ trắng alpha 0.6 kèm bóng đen alpha 0.4 lệch 1–2 px, góc dưới phải. Cỡ chữ {@code
   * max(14, cạnh ngắn × 3,5%)}, lề {@code max(8, cạnh ngắn × 2%)}.
   */
  private static void drawWatermark(BufferedImage image, String holderName) {
    int shortEdge = Math.min(image.getWidth(), image.getHeight());
    int fontSize = Math.max(14, Math.round(shortEdge * 0.035f));
    int margin = Math.max(8, Math.round(shortEdge * 0.02f));
    int shadowOffset = fontSize >= 28 ? 2 : 1;
    Font font = new Font(Font.SANS_SERIF, Font.BOLD, fontSize);
    String text = watermarkText(holderName);
    if (font.canDisplayUpTo(text) != -1) {
      text = stripDiacritics(text);
    }

    Graphics2D g = image.createGraphics();
    try {
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.setRenderingHint(
          RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      g.setFont(font);
      FontMetrics metrics = g.getFontMetrics();
      int x = image.getWidth() - margin - metrics.stringWidth(text);
      int y = image.getHeight() - margin - metrics.getDescent();

      g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.4f));
      g.setColor(Color.BLACK);
      g.drawString(text, x + shadowOffset, y + shadowOffset);
      g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.6f));
      g.setColor(Color.WHITE);
      g.drawString(text, x, y);
    } finally {
      g.dispose();
    }
  }

  /** JPEG baseline, không metadata nào ngoài JFIF mặc định của {@link ImageWriter}. */
  private static byte[] encodeJpeg(BufferedImage image, float quality) {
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
      param.setCompressionQuality(quality);
      writer.write(null, new IIOImage(image, null, null), param);
    } catch (IOException ex) {
      throw new IllegalStateException("Không encode được ảnh JPEG", ex);
    } finally {
      writer.dispose();
    }
    return out.toByteArray();
  }

  /**
   * EXIF IFD0 {@code Artist}, {@code Copyright}. Commons Imaging ghi chuỗi của field ASCII dưới
   * dạng byte UTF-8 kết thúc {@code \0}, nên tên có dấu ("Nguyễn") đọc lại nguyên vẹn bằng công cụ
   * đọc UTF-8 (exiftool, Commons Imaging).
   */
  private static byte[] writeExif(byte[] jpeg, String artist, String copyright) {
    try {
      TiffOutputSet outputSet = new TiffOutputSet();
      TiffOutputDirectory root = outputSet.getOrCreateRootDirectory();
      root.add(TiffTagConstants.TIFF_TAG_ARTIST, artist);
      root.add(TiffTagConstants.TIFF_TAG_COPYRIGHT, copyright);
      ByteArrayOutputStream out = new ByteArrayOutputStream(jpeg.length + 1024);
      new ExifRewriter().updateExifMetadataLossless(jpeg, out, outputSet);
      return out.toByteArray();
    } catch (IOException ex) {
      throw new IllegalStateException("Không ghi được EXIF tác giả", ex);
    }
  }

  /** XMP Dublin Core {@code dc:creator} (Seq), {@code dc:rights} (Alt, x-default). */
  private static byte[] writeXmp(byte[] jpeg, String creator, String rights) {
    String xmp =
        "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\">"
            + "<rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">"
            + "<rdf:Description rdf:about=\"\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\">"
            + "<dc:creator><rdf:Seq><rdf:li>"
            + escapeXml(creator)
            + "</rdf:li></rdf:Seq></dc:creator>"
            + "<dc:rights><rdf:Alt><rdf:li xml:lang=\"x-default\">"
            + escapeXml(rights)
            + "</rdf:li></rdf:Alt></dc:rights>"
            + "</rdf:Description>"
            + "</rdf:RDF>"
            + "</x:xmpmeta>";
    try {
      ByteArrayOutputStream out = new ByteArrayOutputStream(jpeg.length + 1024);
      new JpegXmpRewriter().updateXmpXml(jpeg, out, xmp);
      return out.toByteArray();
    } catch (IOException ex) {
      throw new IllegalStateException("Không ghi được XMP tác giả", ex);
    }
  }

  static String escapeXml(String text) {
    StringBuilder escaped = new StringBuilder(text.length() + 16);
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      switch (c) {
        case '&' -> escaped.append("&amp;");
        case '<' -> escaped.append("&lt;");
        case '>' -> escaped.append("&gt;");
        case '"' -> escaped.append("&quot;");
        case '\'' -> escaped.append("&apos;");
        default -> escaped.append(c);
      }
    }
    return escaped.toString();
  }

  static String sha256Hex(byte[] content) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("JVM không có SHA-256", ex);
    }
  }

  /** Ảnh đã đóng dấu; {@code sha256Hex} là hash của đúng {@code bytes}. */
  record StampedImage(byte[] bytes, int width, int height, String sha256Hex) {}

  /** Ảnh không đóng dấu được; {@link ArchiveServiceImpl} đổi sang {@code BusinessException}. */
  static final class UnstampableImageException extends RuntimeException {

    enum Reason {
      /** Không decode được thành ảnh (CMYK, dữ liệu ảnh hỏng). */
      UNDECODABLE,
      /** Vẫn > 5 MB sau khi giảm chất lượng tới mức thấp nhất. */
      TOO_LARGE
    }

    private final Reason reason;

    UnstampableImageException(Reason reason) {
      super(reason.name());
      this.reason = reason;
    }

    UnstampableImageException(Reason reason, Throwable cause) {
      super(reason.name(), cause);
      this.reason = reason;
    }

    Reason reason() {
      return reason;
    }
  }
}
