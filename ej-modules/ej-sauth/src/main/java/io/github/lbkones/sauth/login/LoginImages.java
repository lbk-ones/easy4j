package io.github.lbkones.sauth.login;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 生成图形验证码和滑块挑战。每次绘制独立创建并释放画布，图片只用于本次响应。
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
        char[] text = new char[5];
        for (int i = 0; i < text.length; i++) {
            text[i] = ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length()));
        }
        return new String(text);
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
        boolean slider = text == null;
        int width = slider ? 300 : 180;
        int height = slider ? 72 : 56;
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setPaint(new GradientPaint(0, 0, new Color(0xEBF3FF), width, height, new Color(0xE7DCFF)));
            g.fillRect(0, 0, width, height);
            g.setColor(new Color(0x9271DE));
            for (int i = 0; i < 100; i++) {
                g.fillOval(RANDOM.nextInt(width), RANDOM.nextInt(height), 2, 2);
            }

            if (slider) {
                int centerX = width * target / 100;
                g.setColor(new Color(0x6540C0));
                g.fillRoundRect(centerX - 10, 6, 20, 60, 18, 18);
                g.setColor(Color.WHITE);
                g.fillOval(centerX - 5, 31, 10, 10);
            } else {
                drawCaptcha(g, text, width, height);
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

    /**
     * 在已填充背景的画布上绘制验证码，最后叠加干扰线。
     *
     * @param g 由调用方释放的画布
     * @param text 本次挑战的验证码
     * @param width 画布宽度，单位为像素
     * @param height 画布高度，单位为像素
     */
    private static void drawCaptcha(Graphics2D g, String text, int width, int height) {
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 34));
        /*
         * 每个字符围绕自己的中心旋转，绘制后恢复坐标系，避免旋转角度累积到后续字符和干扰线。
         */
        var original = g.getTransform();
        for (int i = 0; i < text.length(); i++) {
            int x = 12 + 32 * i;
            g.setColor(new Color(30 + RANDOM.nextInt(90), 40, 100 + RANDOM.nextInt(85)));
            g.rotate(RANDOM.nextDouble(-0.35, 0.35), x + 10, height / 2);
            g.drawString(text.substring(i, i + 1), x, 37 + RANDOM.nextInt(8));
            g.setTransform(original);
        }
        for (int i = 0; i < 6; i++) {
            g.drawLine(0, RANDOM.nextInt(height), width, RANDOM.nextInt(height));
        }
    }
}
