package com.tour.server.service.impl;

import com.tour.server.common.BizException;
import com.tour.server.common.ResultCode;
import com.tour.server.entity.UploadFile;
import com.tour.server.service.FileStorageService;
import com.tour.server.utils.ImageFormatChecker;
import com.tour.server.utils.ImageTranscoder;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class MinioFileStorageService implements FileStorageService {

    private final MinioClient minioClient;

    @Value("${storage.minio.bucket}")
    private String bucket;

    @Value("${storage.url-prefix}")
    private String urlPrefix;

    /** 完整地址前缀；留空则按每次请求的入口动态生成 */
    @Value("${storage.public-base-url:}")
    private String publicBaseUrl;

    /** 伪格式转码失败的拒绝提示（直传链路共用） */
    private BizException pseudoFormatReject(String real) {
        return new BizException(ResultCode.PARAM_ERROR,
                "图片实际是 " + real.toUpperCase(Locale.ROOT)
                        + " 格式（常见于 iPhone/微博保存的图片），浏览器无法显示，请转为 JPG/PNG 后再上传");
    }

    @Override
    public UploadFile store(MultipartFile file, String userId, String source, String businessDate) {
        if (file == null || file.isEmpty()) {
            throw new BizException(ResultCode.PARAM_ERROR, "文件不能为空");
        }

        String original = file.getOriginalFilename() == null ? "file" : file.getOriginalFilename();
        String extension = getExtension(original);

        // 魔数嗅探："扩展名 .jpg 实为 AVIF/HEIC"的伪格式图片（上传后必然裂图）
        String pseudoFormat = null;
        try (InputStream is = file.getInputStream()) {
            String real = ImageFormatChecker.detectRealFormat(original, is.readNBytes(32));
            if (ImageFormatChecker.isBrowserIncompatible(real)) {
                pseudoFormat = real;
            }
        } catch (IOException e) {
            throw new BizException(ResultCode.PARAM_ERROR, "读取文件内容失败");
        }

        // 伪格式图片自动转码为真 JPEG 存储；转码失败（HEIC 等）保持拒绝并提示转格式
        byte[] transcodedJpeg = null;
        if (pseudoFormat != null) {
            if (file.getSize() > ImageTranscoder.MAX_TRANSCODE_BYTES) {
                throw pseudoFormatReject(pseudoFormat);
            }
            try (InputStream is = file.getInputStream()) {
                transcodedJpeg = ImageTranscoder.transcodeToJpeg(is.readAllBytes());
            } catch (IOException e) {
                throw new BizException(ResultCode.PARAM_ERROR, "读取文件内容失败");
            }
            if (transcodedJpeg == null || transcodedJpeg.length == 0) {
                throw pseudoFormatReject(pseudoFormat);
            }
            // 落盘/入库统一按真 JPEG：存储名后缀、DB 扩展名、fileType 都不再保留原伪扩展名
            extension = "jpg";
            log.info("伪格式图片({})已自动转码为JPEG: {} ({} -> {} 字节)",
                    pseudoFormat, original, file.getSize(), transcodedJpeg.length);
        }

        String date = businessDate != null ? businessDate : LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE);
        String storedName = System.currentTimeMillis() + "_" + UUID.randomUUID().toString().replace("-", "") + "." + extension;

        // 对象名：{source}/{date}/{storedName}，与历史数据的相对路径格式保持一致
        String objectKey = source + "/" + date + "/" + storedName;

        long storedSize;
        try {
            if (transcodedJpeg != null) {
                storedSize = transcodedJpeg.length;
                try (InputStream is = new ByteArrayInputStream(transcodedJpeg)) {
                    minioClient.putObject(PutObjectArgs.builder()
                            .bucket(bucket)
                            .object(objectKey)
                            .stream(is, storedSize, -1)
                            .contentType("image/jpeg")
                            .build());
                }
            } else {
                storedSize = file.getSize();
                try (InputStream is = file.getInputStream()) {
                    minioClient.putObject(PutObjectArgs.builder()
                            .bucket(bucket)
                            .object(objectKey)
                            .stream(is, file.getSize(), -1)
                            .contentType(file.getContentType() == null ? "application/octet-stream" : file.getContentType())
                            .build());
                }
            }
        } catch (Exception e) {
            log.error("上传文件到 MinIO 失败: {}", objectKey, e);
            throw new BizException(ResultCode.SERVER_ERROR, "文件存储失败");
        }

        UploadFile uf = new UploadFile();
        uf.setPrimaryName(original);
        uf.setExtension(extension);
        uf.setFileType(detectType(extension));
        uf.setSizeBytes(storedSize);
        uf.setSizeText(formatSize(storedSize));
        uf.setFileName(storedName);
        uf.setPath(objectKey);
        uf.setUrl(getUrl(objectKey));
        uf.setUserId(userId);
        return uf;
    }

    @Override
    public String buildObjectKey(String source, String date, String originalName) {
        String storedName = System.currentTimeMillis() + "_" + UUID.randomUUID().toString().replace("-", "")
                + "." + getExtension(originalName);
        return source + "/" + date + "/" + storedName;
    }

    @Override
    public UploadFile newUploadFile(String originalName, String objectKey, long size, String userId) {
        String extension = getExtension(originalName);
        UploadFile uf = new UploadFile();
        uf.setPrimaryName(originalName);
        uf.setExtension(extension);
        uf.setFileType(detectType(extension));
        uf.setSizeBytes(size);
        uf.setSizeText(formatSize(size));
        uf.setFileName(objectKey.substring(objectKey.lastIndexOf('/') + 1));
        uf.setPath(objectKey);
        uf.setUrl(getUrl(objectKey));
        uf.setUserId(userId);
        return uf;
    }

    @Override
    public void delete(String path) {
        if (path == null || path.isBlank()) return;
        try {
            minioClient.removeObject(RemoveObjectArgs.builder()
                    .bucket(bucket)
                    .object(path)
                    .build());
        } catch (Exception e) {
            log.warn("删除 MinIO 文件失败: {}", path, e);
        }
    }

    @Override
    public String getUrl(String path) {
        return urlPrefix + "/" + path;
    }

    @Override
    public String publicUrl(String path) {
        if (path == null || path.isBlank()) return null;
        // URL 统一走 /file 前缀（不带 /api），代理层需将 /file 原样转发到本服务
        return resolveBase() + urlPrefix + "/" + path;
    }

    /**
     * 文件访问基础地址：显式配置优先（生产固定域名用）；
     * 未配置时跟随当前请求入口自动生成（IP/端口/域名变化均无需改配置）。
     */
    private String resolveBase() {
        if (publicBaseUrl != null && !publicBaseUrl.isBlank()) {
            return trimSlash(publicBaseUrl);
        }
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            var request = attrs.getRequest();
            String host = request.getHeader("X-Forwarded-Host");
            if (host == null || host.isBlank()) {
                host = request.getHeader("Host");
            }
            if (host != null && !host.isBlank()) {
                String proto = request.getHeader("X-Forwarded-Proto");
                if (proto == null || proto.isBlank()) proto = request.getScheme();
                return proto + "://" + trimSlash(host);
            }
        }
        return "http://127.0.0.1:3333";
    }

    private String trimSlash(String s) {
        return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }

    private String getExtension(String name) {
        int i = name.lastIndexOf('.');
        if (i < 0 || i == name.length() - 1) return "bin";
        return name.substring(i + 1).toLowerCase(Locale.ROOT);
    }

    private String detectType(String ext) {
        return switch (ext) {
            case "jpg", "jpeg", "png", "gif", "webp", "bmp", "svg" -> "image";
            case "mp4", "mov", "avi", "mkv", "webm" -> "video";
            default -> "file";
        };
    }

    private String formatSize(long bytes) {
        if (bytes < 1024) return bytes + "B";
        if (bytes < 1024 * 1024) return String.format(Locale.ROOT, "%.2fKB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format(Locale.ROOT, "%.2fMB", bytes / (1024.0 * 1024));
        return String.format(Locale.ROOT, "%.2fGB", bytes / (1024.0 * 1024 * 1024));
    }
}
