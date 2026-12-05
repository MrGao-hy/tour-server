package com.tour.server.utils;

import com.tour.server.common.BizException;
import com.tour.server.common.ResultCode;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;

/**
 * 图片真实格式嗅探（魔数校验）：
 * 微博/iOS 保存的图片常见"扩展名 .jpg 实为 HEIC"的伪 JPEG——
 * 上传、入库全部正常，但浏览器 img 标签无法解码 HEIC/AVIF，前端必然裂图。
 * 这里按文件头魔数识别真实格式并给出判定，由调用方优先转码、转不动才拒绝。
 */
public final class ImageFormatChecker {

    private ImageFormatChecker() {
    }

    /** 需要做内容校验的图片扩展名：可显示格式 + 浏览器不支持的 HEIC/AVIF 本身（真 .heic 文件也要嗅探转码） */
    private static final Set<String> IMAGE_EXTS = Set.of(
            "jpg", "jpeg", "png", "gif", "webp", "bmp", "svg", "heic", "heif", "avif");

    /** HEIF 家族 major brand：iPhone HEIC 照片的各类变体及基础容器 */
    private static final Set<String> HEIF_BRANDS = Set.of(
            "heic", "heix", "hevc", "heim", "heis", "hevm", "hevs", "mif1", "msf1");

    /**
     * 按文件名扩展名 + 文件头魔数嗅探真实容器格式：
     * jpeg/png/gif/webp/bmp/unknown（无法识别）浏览器均可解码，不拦截；
     * heic/avif 是浏览器 img 无法渲染的图片容器，调用方应优先转码为 JPEG（ImageTranscoder），
     * 转码失败时降级为 checkImageFileAllowed 拒绝。
     */
    public static String detectRealFormat(String fileName, byte[] head) {
        if (fileName == null || head == null) return "unknown";
        int i = fileName.lastIndexOf('.');
        if (i < 0 || i == fileName.length() - 1) return "unknown";
        String ext = fileName.substring(i + 1).toLowerCase(Locale.ROOT);
        if (!IMAGE_EXTS.contains(ext)) return "unknown";
        return sniff(head);
    }

    /** 是否为浏览器 img 无法渲染的图片容器（需转码或拒绝） */
    public static boolean isBrowserIncompatible(String realFormat) {
        return "heic".equals(realFormat) || "avif".equals(realFormat);
    }

    /** 直接拒绝浏览器无法显示的图片：转码失败/不适用时的兜底路径 */
    public static void checkImageFileAllowed(String fileName, byte[] head) {
        String real = detectRealFormat(fileName, head);
        if ("heic".equals(real)) {
            throw new BizException(ResultCode.PARAM_ERROR,
                    "图片实际是 HEIC 格式（常见于 iPhone/微博保存的图片），浏览器无法显示，请转为 JPG/PNG 后再上传");
        }
        if ("avif".equals(real)) {
            throw new BizException(ResultCode.PARAM_ERROR,
                    "图片实际是 AVIF 格式，浏览器无法显示，请转为 JPG/PNG 后再上传");
        }
    }

    /** 按文件头魔数识别真实格式；无法识别返回 unknown（不拦截） */
    private static String sniff(byte[] head) {
        if (head.length < 12) return "unknown";
        // JPEG: FF D8 FF
        if ((head[0] & 0xFF) == 0xFF && (head[1] & 0xFF) == 0xD8 && (head[2] & 0xFF) == 0xFF) return "jpeg";
        // PNG: 89 50 4E 47
        if ((head[0] & 0xFF) == 0x89 && head[1] == 'P' && head[2] == 'N' && head[3] == 'G') return "png";
        // GIF: GIF8
        if (head[0] == 'G' && head[1] == 'I' && head[2] == 'F') return "gif";
        // WebP: RIFF....WEBP
        if (head[0] == 'R' && head[1] == 'I' && head[2] == 'F' && head[3] == 'F'
                && head[8] == 'W' && head[9] == 'E' && head[10] == 'B' && head[11] == 'P') return "webp";
        // BMP: BM
        if (head[0] == 'B' && head[1] == 'M') return "bmp";
        // ISO BMFF 容器（HEIC/AVIF）：偏移 4 处固定 "ftyp"，随后 4 字节是 major brand
        if (head[4] == 'f' && head[5] == 't' && head[6] == 'y' && head[7] == 'p') {
            String brand = new String(head, 8, 4, StandardCharsets.ISO_8859_1).toLowerCase(Locale.ROOT);
            if (HEIF_BRANDS.contains(brand)) return "heic";
            if (brand.startsWith("avi")) return "avif";
        }
        return "unknown";
    }
}
