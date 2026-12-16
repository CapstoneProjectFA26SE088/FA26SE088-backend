package com.fa26se088.filmlink.utils;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import org.apache.commons.imaging.Imaging;
import org.apache.commons.imaging.bytesource.ByteSource;
import org.apache.commons.imaging.formats.jpeg.JpegImageMetadata;
import org.apache.commons.imaging.formats.jpeg.JpegImageParser;
import org.apache.commons.imaging.formats.jpeg.exif.ExifRewriter;
import org.apache.commons.imaging.formats.tiff.TiffImageMetadata;
import org.apache.commons.imaging.formats.tiff.TiffImagingParameters;
import org.apache.commons.imaging.formats.tiff.constants.TiffTagConstants;
import org.apache.commons.imaging.formats.tiff.write.TiffOutputSet;

/** Ảnh mẫu tự sinh cho test xoá metadata; không dùng file ảnh thật. */
public final class TestImages {

  public static final int RED = 0xFF0000;
  public static final int GREEN = 0x00FF00;
  public static final int BLUE = 0x0000FF;
  public static final int WHITE = 0xFFFFFF;

  private TestImages() {}

  /** Ảnh 64×32, mỗi góc một màu: đỏ (trên trái), lục (trên phải), lam (dưới trái), trắng. */
  public static BufferedImage corners() {
    BufferedImage image = new BufferedImage(64, 32, BufferedImage.TYPE_INT_RGB);
    for (int y = 0; y < 32; y++) {
      for (int x = 0; x < 64; x++) {
        image.setRGB(x, y, y < 16 ? (x < 32 ? RED : GREEN) : (x < 32 ? BLUE : WHITE));
      }
    }
    return image;
  }

  public static byte[] encode(BufferedImage image, String format) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    if (!ImageIO.write(image, format, out)) {
      throw new IOException("No writer for " + format);
    }
    return out.toByteArray();
  }

  /** JPEG {@link #corners()} có EXIF: Orientation, tên máy ảnh và toạ độ GPS. */
  public static byte[] jpegWithExif(int orientation) throws IOException {
    TiffOutputSet exif = new TiffOutputSet();
    exif.getOrCreateRootDirectory()
        .add(TiffTagConstants.TIFF_TAG_ORIENTATION, (short) orientation);
    exif.getOrCreateRootDirectory().add(TiffTagConstants.TIFF_TAG_MODEL, "SecretCamera");
    exif.setGpsInDegrees(106.6297, 10.8231);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    new ExifRewriter().updateExifMetadataLossless(encode(corners(), "jpeg"), out, exif);
    return out.toByteArray();
  }

  /** EXIF của JPEG, null khi không có. */
  public static TiffImageMetadata exifOf(byte[] jpeg) throws IOException {
    return new JpegImageParser().getExifMetadata(ByteSource.array(jpeg), new TiffImagingParameters());
  }

  /** Có EXIF, XMP hoặc IPTC. */
  public static boolean hasMetadata(byte[] jpeg) throws IOException {
    JpegImageMetadata metadata = (JpegImageMetadata) Imaging.getMetadata(jpeg);
    return Imaging.getXmpXml(jpeg) != null
        || (metadata != null && (metadata.getExif() != null || metadata.getPhotoshop() != null));
  }

  public static BufferedImage decode(byte[] bytes) throws IOException {
    return ImageIO.read(new ByteArrayInputStream(bytes));
  }

  /** Màu của góc gần nhất với một trong bốn màu mẫu (JPEG làm lệch màu nhẹ). */
  public static int corner(BufferedImage image, boolean right, boolean bottom) {
    int rgb =
        image.getRGB(
            right ? image.getWidth() - 5 : 4, bottom ? image.getHeight() - 5 : 4);
    return ((rgb >> 16 & 0xFF) > 127 ? RED : 0)
        | ((rgb >> 8 & 0xFF) > 127 ? GREEN : 0)
        | ((rgb & 0xFF) > 127 ? BLUE : 0);
  }
}
