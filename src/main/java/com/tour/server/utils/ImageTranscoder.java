package com.tour.server.utils;

import lombok.extern.slf4j.Slf4j;
import org.bytedeco.ffmpeg.avcodec.AVPacketSideData;
import org.bytedeco.ffmpeg.avformat.AVFormatContext;
import org.bytedeco.ffmpeg.avformat.AVStream;
import org.bytedeco.ffmpeg.avformat.AVStreamGroup;
import org.bytedeco.ffmpeg.avformat.AVStreamGroupTileGrid;
import org.bytedeco.ffmpeg.global.avcodec;
import org.bytedeco.ffmpeg.global.avutil;
import org.bytedeco.javacpp.IntPointer;
import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.bytedeco.javacv.Frame;
import org.bytedeco.javacv.Java2DFrameConverter;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Iterator;

/**
 * 服务端把浏览器 img 无法解码的伪格式图片转码为真 JPEG。
 * 解码用 FFmpeg JNI（javacv，8.1.x）：iPhone HEIC 大图是 tile(grid) 结构，主图不在普通流里，
 * 需逐 tile 解码拼接回完整主图（FFmpeg 7.x 及以下无 HEIF stream group 支持，打开即失败）；
 * AVIF（AV1）由内置 dav1d/aom 解码，无 tile 结构时抓分辨率最大的单流。
 * 解码失败返回 null，由调用方走"拒绝+提示转格式"兜底。
 */
@Slf4j
public final class ImageTranscoder {

    private ImageTranscoder() {
    }

    /** 转码输入上限（字节）：转码需整图入内存，超大图不转码走拒绝 */
    public static final long MAX_TRANSCODE_BYTES = 20L * 1024 * 1024;

    /** JPEG 编码质量 */
    private static final float JPEG_QUALITY = 0.9f;

    /**
     * 转码为 JPEG。失败返回 null（不抛异常），由调用方走拒绝路径。
     */
    public static byte[] transcodeToJpeg(byte[] source) {
        if (source == null || source.length == 0) return null;
        Probe probe = probe(source);
        if (probe == null) return null;
        try {
            BufferedImage image = probe.hasTileGrid()
                    ? stitchTileGrid(source, probe)
                    : grabStream(source, probe.largestStream);
            if (image == null) return null;
            image = applyRotation(image, probe.rotation());
            return encodeJpeg(toRgb(image));
        } catch (Exception e) {
            log.warn("伪格式图片转码失败: {}", e.getMessage());
            return null;
        }
    }

    /**
     * 解码侧探测结果。探测 grabber 释放后 native 元数据（stream group）会失效，
     * 因此这里只保留拷贝出来的纯 Java 值。
     */
    private record Probe(int canvasW, int canvasH, int cropX, int cropY, int outW, int outH,
                         int[] tileStreams, int[] tileX, int[] tileY,
                         double rotation, int largestStream) {

        boolean hasTileGrid() {
            return tileStreams != null;
        }
    }

    /** 打开一次文件完成全部探测：tile grid 布局、展示旋转角、分辨率最大的视频流 */
    @SuppressWarnings("unchecked")
    private static Probe probe(byte[] source) {
        FFmpegFrameGrabber grabber = new FFmpegFrameGrabber(new ByteArrayInputStream(source));
        try {
            grabber.start();
            AVFormatContext ctx = grabber.getFormatContext();
            int[] tileStreams = null, tileX = null, tileY = null;
            int canvasW = 0, canvasH = 0, cropX = 0, cropY = 0, outW = 0, outH = 0;
            double gridRotation = 0;
            for (int i = 0; i < ctx.nb_stream_groups(); i++) {
                AVStreamGroup sg = (AVStreamGroup) ctx.stream_groups().get(AVStreamGroup.class, i);
                AVStreamGroupTileGrid tg = sg.params_tile_grid();
                if (tg == null || tg.isNull()) continue;
                int n = tg.nb_tiles();
                tileStreams = new int[n];
                tileX = new int[n];
                tileY = new int[n];
                for (int k = 0; k < n; k++) {
                    tileStreams[k] = ((AVStream) sg.streams().get(AVStream.class, k)).index();
                    tileX[k] = tg.offsets_horizontal(k);
                    tileY[k] = tg.offsets_vertical(k);
                }
                canvasW = tg.coded_width();
                canvasH = tg.coded_height();
                cropX = tg.horizontal_offset();
                cropY = tg.vertical_offset();
                outW = tg.width();
                outH = tg.height();
                gridRotation = parseSideDataRotation(tg);
                break;
            }
            // 旋转优先取展示流（缩略图/gain map 挂 displaymatrix），其次取 tile grid 组的 side data
            double rotation = grabber.getDisplayRotation() != 0 ? grabber.getDisplayRotation() : gridRotation;
            return new Probe(canvasW, canvasH, cropX, cropY, outW, outH,
                    tileStreams, tileX, tileY, rotation, findLargestVideoStream(ctx));
        } catch (Exception e) {
            log.warn("伪格式图片解码探测失败: {}", e.getMessage());
            return null;
        } finally {
            releaseQuietly(grabber);
        }
    }

    /** tile grid 组 side data 中的 displaymatrix 旋转角（iPhone 把 irot 挂在组上） */
    private static double parseSideDataRotation(AVStreamGroupTileGrid tg) {
        for (int i = 0; i < tg.nb_coded_side_data(); i++) {
            AVPacketSideData sd = tg.coded_side_data().position(i);
            if (sd.type() == avcodec.AV_PKT_DATA_DISPLAYMATRIX && sd.size() >= 36) {
                return avutil.av_display_rotation_get(new IntPointer(sd.data()));
            }
        }
        return 0;
    }

    /** 分辨率最大的视频流下标（无 tile 结构时直接抓它，避免抓到缩略图） */
    @SuppressWarnings("unchecked")
    private static int findLargestVideoStream(AVFormatContext ctx) {
        int best = -1;
        long bestPx = -1;
        for (int i = 0; i < ctx.nb_streams(); i++) {
            AVStream st = (AVStream) ctx.streams().get(AVStream.class, i);
            if (st.codecpar().codec_type() != avutil.AVMEDIA_TYPE_VIDEO) continue;
            long px = (long) st.codecpar().width() * st.codecpar().height();
            if (px > bestPx) {
                bestPx = px;
                best = i;
            }
        }
        return best;
    }

    /** 逐 tile 解码并拼接主图；任一 tile 失败即整体失败（避免产出缺块图片） */
    private static BufferedImage stitchTileGrid(byte[] source, Probe p) throws Exception {
        BufferedImage canvas = new BufferedImage(p.canvasW(), p.canvasH(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = canvas.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, p.canvasW(), p.canvasH());
        try {
            for (int k = 0; k < p.tileStreams().length; k++) {
                BufferedImage tile = grabStream(source, p.tileStreams()[k]);
                if (tile == null) {
                    log.warn("伪格式图片 tile 解码失败: tile={}/{}", k, p.tileStreams().length);
                    return null;
                }
                g.drawImage(tile, p.tileX()[k], p.tileY()[k], null);
            }
        } finally {
            g.dispose();
        }
        return canvas.getSubimage(p.cropX(), p.cropY(), p.outW(), p.outH());
    }

    /** 从内存图像解码指定视频流的首帧 */
    private static BufferedImage grabStream(byte[] source, int streamIndex) throws Exception {
        FFmpegFrameGrabber grabber = new FFmpegFrameGrabber(new ByteArrayInputStream(source));
        try {
            grabber.setVideoStream(streamIndex);
            grabber.start();
            Frame frame = grabber.grabImage();
            if (frame == null || frame.image == null) {
                log.warn("伪格式图片流无可解码帧: stream={}", streamIndex);
                return null;
            }
            return new Java2DFrameConverter().convert(frame);
        } finally {
            releaseQuietly(grabber);
        }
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
            // translate 把旋转后的坐标拉回画布内（ iPhone 竖拍 rotation=90：逆时针回正）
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
            // 释放失败不影响转码主流程
        }
    }

    /** 统一转 RGB，保证 JPEG 编码器可处理（如 AVIF 的 10bit/灰度帧） */
    private static BufferedImage toRgb(BufferedImage image) {
        if (image.getType() == BufferedImage.TYPE_INT_RGB || image.getType() == BufferedImage.TYPE_3BYTE_BGR) {
            return image;
        }
        BufferedImage rgb = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rgb.createGraphics();
        g.drawImage(image, 0, 0, null);
        g.dispose();
        return rgb;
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
