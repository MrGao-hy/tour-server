package com.tour.server.service.impl;

import com.tour.server.entity.UploadFile;
import com.tour.server.service.ThumbnailService;
import com.tour.server.utils.CoverThumbnailUtil;
import io.minio.GetObjectArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.StatObjectArgs;
import io.minio.errors.ErrorResponseException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class ThumbnailServiceImpl implements ThumbnailService {

    /** 派生缩略图统一存放目录（与源文件分目录）：对象名为 thumb/{源对象path}，如 thumb/daily_share/2026-12-07/xxx.jpg */
    private static final String THUMB_DIR = "thumb/";

    /** 参与生成的源文件大小上限（字节）：单请求上传上限本就是 100MB，这里防御性兜底 */
    private static final long MAX_COVER_SOURCE_BYTES = 150L * 1024 * 1024;

    private final MinioClient minioClient;

    @Value("${storage.minio.bucket}")
    private String bucket;

    @Override
    public String ensureThumbnail(UploadFile file) {
        if (file == null || !StringUtils.hasText(file.getPath())) return null;
        String thumbKey = THUMB_DIR + file.getPath();
        // 对象已存在（库字段未回写的中断场景）直接复用
        if (statExists(thumbKey)) {
            return thumbKey;
        }
        return generateAndStore(file, thumbKey);
    }

    @Override
    public List<String> derivedPaths(String path) {
        if (path == null || path.isBlank()) return List.of();
        return List.of(THUMB_DIR + path);
    }

    /** 生成缩略图并写入 MinIO，成功返回 thumbKey，失败返回 null */
    private String generateAndStore(UploadFile file, String thumbKey) {
        if (file.getSizeBytes() != null && file.getSizeBytes() > MAX_COVER_SOURCE_BYTES) {
            log.warn("源文件过大，跳过封面生成: {} ({} bytes)", file.getPath(), file.getSizeBytes());
            return null;
        }
        byte[] thumb = generateFrom(file.getPath());
        if (thumb == null || thumb.length == 0) return null;
        try (InputStream is = new ByteArrayInputStream(thumb)) {
            minioClient.putObject(PutObjectArgs.builder()
                    .bucket(bucket)
                    .object(thumbKey)
                    .stream(is, thumb.length, -1)
                    .contentType("image/jpeg")
                    .build());
            return thumbKey;
        } catch (Exception e) {
            log.warn("缩略图写入 MinIO 失败: {}", thumbKey, e);
            return null;
        }
    }

    private byte[] generateFrom(String path) {
        try (InputStream is = minioClient.getObject(GetObjectArgs.builder()
                .bucket(bucket).object(path).build())) {
            return CoverThumbnailUtil.generate(is.readAllBytes());
        } catch (Exception e) {
            log.warn("读取源文件生成封面失败: {}", path, e);
            return null;
        }
    }

    private boolean statExists(String key) {
        try {
            minioClient.statObject(StatObjectArgs.builder().bucket(bucket).object(key).build());
            return true;
        } catch (ErrorResponseException e) {
            // 对象不存在：正常路径，静默走生成
            return false;
        } catch (Exception e) {
            // 连接等异常：视为未生成，由生成失败兜底
            log.warn("查询缩略图对象失败: {}", key, e);
            return false;
        }
    }
}
