package com.fa26se088.filmlink.utils;

import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import org.apache.commons.imaging.bytesource.ByteSource;
import org.apache.commons.imaging.formats.jpeg.JpegImageParser;
import org.apache.commons.imaging.formats.png.PngImageParser;
import org.apache.commons.imaging.formats.tiff.TiffField;
import org.apache.commons.imaging.formats.tiff.TiffImageMetadata;
import org.apache.commons.imaging.formats.tiff.TiffImagingParameters;
import org.apache.commons.imaging.formats.tiff.constants.TiffTagConstants;

/**
 * Xoá metadata của ảnh JPEG / PNG trước khi công khai (NFR-PRI-04): EXIF gồm cả GPS, XMP, IPTC, chú
 * thích và ảnh thu nhỏ nhúng.
 *
 * <p>Cách làm: đọc hướng xoay EXIF → giải mã → xoay pixel cho đúng → ghi file mới. File mới chỉ có
 * pixel nên không còn metadata nào của file gốc.
 */
public final class ImageMetadataUtils {

  /** Chặn ảnh "bom giải nén": file vài MB vẫn có thể khai báo hàng tỉ pixel. */
  public static final long MAX_PIXELS = 25_000_000L;

  /** Chất lượng JPEG thử lần lượt cho tới khi file vừa giới hạn dung lượng. */
  private static final float[] JPEG_QUALITIES = {0.95f, 0.9f, 0.85f, 0.75f, 0.6f};

  private static final int NORMAL_ORIENTATION = 1;

  private ImageMetadataUtils() {}

  /**
   * Trả ảnh cùng định dạng, đã xoay đúng hướng và không còn metadata.
   *
   * @param maxBytes dung lượng mong muốn tối đa. JPEG giảm dần chất lượng để vừa; PNG không giảm
   *     được nên kết quả có thể vẫn lớn hơn, bên gọi tự kiểm
   * @throws IOException không phải JPEG / PNG, file hỏng, hệ màu không hỗ trợ (ví dụ CMYK) hoặc quá
   *     {@link #MAX_PIXELS} pixel
   */
  public static byte[] strip(byte[] source, long maxBytes) throws IOException {
    boolean jpeg = isJpeg(source);
    if (!jpeg && !isPng(source)) {
      throw new IOException("Not a JPEG or PNG image");
    }
    BufferedImage image =
        rotate(decode(source, jpeg ? "jpeg" : "png"), readOrientation(source, jpeg));
    if (!jpeg) {
      // Với PNG, 0 nghĩa là nén kỹ nhất; PNG luôn nén không mất dữ liệu.
      return encode(image, "png", 0f);
    }
    byte[] result = null;
    for (float quality : JPEG_QUALITIES) {
      result = encode(image, "jpeg", quality);
      if (result.length <= maxBytes) {
        break;
      }
    }
    return result;
  }

  private static boolean isJpeg(byte[] source) {
    return source.length > 3
        && (source[0] & 0xFF) == 0xFF
        && (source[1] & 0xFF) == 0xD8
        && (source[2] & 0xFF) == 0xFF;
  }

  private static boolean isPng(byte[] source) {
    return source.length > 8
        && (source[0] & 0xFF) == 0x89
        && source[1] == 'P'
        && source[2] == 'N'
        && source[3] == 'G';
  }

  /** Hướng xoay EXIF 1..8; không có, hoặc EXIF hỏng, thì coi như ảnh đã đúng hướng. */
  private static int readOrientation(byte[] source, boolean jpeg) {
    try {
      ByteSource bytes = ByteSource.array(source);
      TiffImagingParameters params = new TiffImagingParameters();
      TiffImageMetadata exif =
          jpeg
              ? new JpegImageParser().getExifMetadata(bytes, params)
              : new PngImageParser().getExifMetadata(bytes, params);
      TiffField field =
          exif == null ? null : exif.findField(TiffTagConstants.TIFF_TAG_ORIENTATION);
      return field == null ? NORMAL_ORIENTATION : field.getIntValue();
    } catch (IOException | RuntimeException ex) {
      return NORMAL_ORIENTATION;
    }
  }

  private static BufferedImage decode(byte[] source, String format) throws IOException {
    Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName(format);
    if (!readers.hasNext()) {
      throw new IOException("No image reader for " + format);
    }
    ImageReader reader = readers.next();
    try (ImageInputStream input =
        new MemoryCacheImageInputStream(new ByteArrayInputStream(source))) {
      reader.setInput(input, true, true);
      if ((long) reader.getWidth(0) * reader.getHeight(0) > MAX_PIXELS) {
        throw new IOException("Image has too many pixels");
      }
      return reader.read(0);
    } catch (RuntimeException ex) {
      // ImageIO ném nhiều loại RuntimeException khi gặp file hỏng.
      throw new IOException("Corrupted image", ex);
    } finally {
      reader.dispose();
    }
  }

  /** Xoay / lật pixel theo giá trị Orientation của EXIF (bảng 1..8 trong chuẩn EXIF). */
  private static BufferedImage rotate(BufferedImage image, int orientation) {
    int width = image.getWidth();
    int height = image.getHeight();
    AffineTransform transform =
        switch (orientation) {
          case 2 -> new AffineTransform(-1, 0, 0, 1, width, 0);
          case 3 -> new AffineTransform(-1, 0, 0, -1, width, height);
          case 4 -> new AffineTransform(1, 0, 0, -1, 0, height);
          case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
          case 6 -> new AffineTransform(0, 1, -1, 0, height, 0);
          case 7 -> new AffineTransform(0, -1, -1, 0, height, width);
          case 8 -> new AffineTransform(0, -1, 1, 0, 0, width);
          default -> null;
        };
    if (transform == null) {
      return image;
    }
    boolean swapped = orientation >= 5;
    BufferedImage result =
        new BufferedImage(
            swapped ? height : width, swapped ? width : height, rotatedType(image));
    Graphics2D graphics = result.createGraphics();
    try {
      graphics.drawImage(image, transform, null);
    } finally {
      graphics.dispose();
    }
    return result;
  }

  /** Giữ ảnh đen trắng và kênh trong suốt; còn lại dùng RGB 8 bit. */
  private static int rotatedType(BufferedImage image) {
    if (image.getType() == BufferedImage.TYPE_BYTE_GRAY
        || image.getType() == BufferedImage.TYPE_USHORT_GRAY) {
      return image.getType();
    }
    return image.getColorModel().hasAlpha()
        ? BufferedImage.TYPE_INT_ARGB
        : BufferedImage.TYPE_INT_RGB;
  }

  private static byte[] encode(BufferedImage image, String format, float quality)
      throws IOException {
    Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName(format);
    if (!writers.hasNext()) {
      throw new IOException("No image writer for " + format);
    }
    ImageWriter writer = writers.next();
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (ImageOutputStream output = new MemoryCacheImageOutputStream(out)) {
      writer.setOutput(output);
      ImageWriteParam param = writer.getDefaultWriteParam();
      param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
      param.setCompressionQuality(quality);
      writer.write(null, new IIOImage(image, null, null), param);
    } finally {
      writer.dispose();
    }
    return out.toByteArray();
  }
}
