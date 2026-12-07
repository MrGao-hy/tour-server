package com.tour.server.utils;

import lombok.extern.slf4j.Slf4j;
import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.bytedeco.javacv.Frame;
import org.bytedeco.javacv.Java2DFrameConverter;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Iterator;

/**
 * 封面缩略图 / 视频截图生成（分享列表轻量展示用）：
 * 图片解码取首帧，视频解码取首帧画面，统一回正、等比缩放到 MAX_SIDE 内再编 JPEG。
 * 解码统一走 FFmpeg JNI（javacv）：JPEG/PNG/GIF 与 mp4/mov 等容器一条路径，
 * 历史伪格式（HEIC）文件也能出图；失败返回 null，由调用方降级（图片回退原图 / 视频回 null）。
 */
@Slf4j
public final class CoverThumbnailUtil {

    private CoverThumbnailUtil() {
    }

    /** 缩略图最大边长（px）：列表封面够用，体积远小于原图 */
    public static final int MAX_SIDE = 480;

    /** JPEG 编码质量：缩略图体积优先（低于转码的 0.9） */
    private static final float JPEG_QUALITY = 0.8f;

    /** 最多尝试解码的帧数（跳过开头个别坏帧/未就绪帧） */
    private static final int MAX_GRAB_ATTEMPTS = 10;

    /**
     * 生成封面缩略图。失败返回 null（不抛异常），由调用方走降级路径。
     */
    public static byte[] generate(byte[] source) {
        if (source == null || source.length == 0) return null;
        FFmpegFrameGrabber grabber = new FFmpegFrameGrabber(new ByteArrayInputStream(source));
        try {
            grabber.start();
            // 手机竖拍视频的展示旋转挂在视频流 displaymatrix 上，解码后需回正
            double rotation = grabber.getDisplayRotation();
            Java2DFrameConverter converter = new Java2DFrameConverter();
            BufferedImage image = null;
            for (int i = 0; i < MAX_GRAB_ATTEMPTS && image == null; i++) {
                Frame frame = grabber.grabImage();
                if (frame != null && frame.image != null) {
                    image = converter.convert(frame);
                }
            }
            if (image == null) {
                log.warn("封面缩略图无可解码帧");
                return null;
            }
            return encodeJpeg(normalize(applyRotation(image, rotation)));
        } catch (Exception e) {
            log.warn("封面缩略图生成失败: {}", e.getMessage());
            return null;
        } finally {
            releaseQuietly(grabber);
        }
    }

    /** 等比缩放到最大边 MAX_SIDE 内（小图不放大），统一转 RGB 保证 JPEG 编码器可处理 */
    private static BufferedImage normalize(BufferedImage src) {
        int w = src.getWidth();
        int h = src.getHeight();
        int longSide = Math.max(w, h);
        double ratio = longSide > MAX_SIDE ? (double) MAX_SIDE / longSide : 1.0;
        int tw = Math.max(1, (int) Math.round(w * ratio));
        int th = Math.max(1, (int) Math.round(h * ratio));
        BufferedImage out = new BufferedImage(tw, th, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(src, 0, 0, tw, th, null);
        g.dispose();
        return out;
    }

    /** 按展示旋转角回正（displaymatrix 单位是度，只处理 90 的整数倍，其余角度忽略） */
    private static BufferedImage applyRotation(BufferedImage src, double rotationDegrees) {
        int deg = ((int) Math.round(rotationDegrees / 90.0) * 90) % 360;
        if (deg < 0) deg += 360;
        if (deg != 90 && deg != 180 && deg != 270) return src;
        int w = src.getWidth();
        int h = src.getHeight();
        BufferedImage out = new BufferedImage(deg == 180 ? w : h, deg == 180 ? h : w, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        switch (deg) {
            // displaymatrix 正角为逆时针展示方向；Java2D y 轴向下，rotate 正角即屏幕顺时针，
            // translate 把旋转后的坐标拉回画布内（iPhone 竖拍 rotation=90：逆时针回正）
            case 90 -> {
                g.translate(0, w);
                g.rotate(-Math.PI / 2);
            }
            case 180 -> {
                g.translate(w, h);
                g.rotate(Math.PI);
            }
            default -> {
                g.translate(h, 0);
                g.rotate(Math.PI / 2);
            }
        }
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return out;
    }

    private static void releaseQuietly(FFmpegFrameGrabber grabber) {
        try {
            grabber.stop();
            grabber.release();
        } catch (Exception ignore) {
            // 释放失败不影响缩略图主流程
        }
    }

    /** 显式 JPEG 质量编码（ImageIO 默认约 0.75） */
    private static byte[] encodeJpeg(BufferedImage image) throws Exception {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpg");
        if (!writers.hasNext()) throw new IllegalStateException("No JPEG writer available");
        ImageWriter writer = writers.next();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(ios);
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (param.canWriteCompressed()) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(JPEG_QUALITY);
            }
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }
}
