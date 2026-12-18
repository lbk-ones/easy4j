package io.github.lbkones.sauth.login;

import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.imageio.ImageIO;

/**
 * 生成无外部依赖的图形与滑块挑战。图片只在请求内使用，不写入文件或会话。
 */
final class LoginImages {
    private static final String ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    static final SecureRandom RANDOM = new SecureRandom();

    /**
     * 仅使用无状态绘制方法。
     */
    private LoginImages() {
    }

    /**
     * 生成不含易混字符的随机字符串。
     *
     * @return 五位验证码
     */
    static String captcha() {
        var text = new StringBuilder();
        for (int i = 0; i < 5; i++) text.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        return text.toString();
    }

    /**
     * 在内存绘制指定的校验图。滑块的横坐标和页面的百分比使用同一标尺。
     *
     * @param text 验证码，绘制滑块时为 null
     * @param target 滑块中心百分比，绘制验证码时为 null
     * @return 页面可直接用作图片地址的 PNG
     * @throws UncheckedIOException 图片编码失败
     */
    static String draw(String text, Integer target) {
        int width = text == null ? 300 : 180;
        int height = text == null ? 72 : 56;
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setPaint(new GradientPaint(0, 0, new Color(0xEBF3FF), width, height, new Color(0xE7DCFF)));
            g.fillRect(0, 0, width, height);
            for (int i = 0; i < 100; i++) {
                g.setColor(new Color(0x9271DE, false));
                g.fillOval(RANDOM.nextInt(width), RANDOM.nextInt(height), 2, 2);
            }
            if (text == null) {
                int x = 3 * target;
                g.setColor(new Color(0x6540C0));
                g.fillRoundRect(x - 10, 6, 20, 60, 18, 18);
                g.setColor(Color.WHITE);
                g.fillOval(x - 5, 31, 10, 10);
            } else {
                g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 34));
                for (int i = 0; i < text.length(); i++) {
                    var transform = g.getTransform();
                    g.setColor(new Color(30 + RANDOM.nextInt(90), 40, 100 + RANDOM.nextInt(85)));
                    int x = 12 + 32 * i;
                    g.rotate(RANDOM.nextDouble(-0.35, 0.35), x + 10, 28);
                    g.drawString(text.substring(i, i + 1), x, 37 + RANDOM.nextInt(8));
                    g.setTransform(transform);
                }
                for (int i = 0; i < 6; i++) {
                    g.drawLine(0, RANDOM.nextInt(height), width, RANDOM.nextInt(height));
                }
            }
            var bytes = new ByteArrayOutputStream();
            ImageIO.write(image, "png", bytes);
            return "data:image/png;base64," + Base64.getEncoder().encodeToString(bytes.toByteArray());
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        } finally {
            g.dispose();
        }
    }
}
