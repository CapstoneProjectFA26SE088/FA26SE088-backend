package com.fa26se088.filmlink.service.ai.image;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/**
 * Nhãn chữ góc dưới trái trên nền đen alpha 0.5 (F-25: "SIMULATION · …"; F-27 có thể dùng cho nhãn
 * của mình). Cỡ chữ và lề tính theo cạnh ngắn như watermark của archive ({@code CopyrightStamper}).
 */
public final class ImageLabel {

  private ImageLabel() {}

  /**
   * Vẽ {@code text} lên ảnh. Font không vẽ được ký tự nào đó (ví dụ dấu {@code ·}) thì thay ký tự
   * không phải ASCII bằng {@code -}.
   */
  public static void draw(BufferedImage image, String text) {
    int shortEdge = Math.min(image.getWidth(), image.getHeight());
    int fontSize = Math.max(12, Math.round(shortEdge * 0.03f));
    int margin = Math.max(6, Math.round(shortEdge * 0.02f));
    int padding = Math.max(4, fontSize / 3);
    Font font = new Font(Font.SANS_SERIF, Font.BOLD, fontSize);
    String label = font.canDisplayUpTo(text) == -1 ? text : text.replaceAll("[^\\x20-\\x7E]", "-");

    Graphics2D g = image.createGraphics();
    try {
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.setRenderingHint(
          RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      g.setFont(font);
      FontMetrics metrics = g.getFontMetrics();
      int boxWidth = metrics.stringWidth(label) + 2 * padding;
      int boxHeight = metrics.getAscent() + metrics.getDescent() + 2 * padding;
      int boxX = margin;
      int boxY = image.getHeight() - margin - boxHeight;

      g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.5f));
      g.setColor(Color.BLACK);
      g.fillRect(boxX, boxY, boxWidth, boxHeight);
      g.setComposite(AlphaComposite.SrcOver);
      g.setColor(Color.WHITE);
      g.drawString(label, boxX + padding, boxY + padding + metrics.getAscent());
    } finally {
      g.dispose();
    }
  }
}
