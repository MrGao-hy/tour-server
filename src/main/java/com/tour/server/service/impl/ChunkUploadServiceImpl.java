package com.tour.server.service.impl;

import com.tour.server.common.BizException;
import com.tour.server.common.ResultCode;
import com.tour.server.dto.response.ChunkInitResponse;
import com.tour.server.entity.UploadFile;
import com.tour.server.mapper.UploadFileMapper;
import com.tour.server.service.ChunkUploadService;
import com.tour.server.service.FileStorageService;
import com.tour.server.utils.ImageFormatChecker;
import com.tour.server.utils.ImageTranscoder;
import io.minio.ComposeObjectArgs;
import io.minio.ComposeSource;
import io.minio.GetObjectArgs;
import io.minio.ListObjectsArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.Result;
import io.minio.StatObjectArgs;
import io.minio.messages.Item;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class ChunkUploadServiceImpl implements ChunkUploadService {

    /** S3 合并限制：除最后一片外每片至少 5MiB，前端切片大小必须满足 */
    public static final long MIN_CHUNK_SIZE = 5L * 1024 * 1024;

    /** uploadId 仅允许字母数字，防止拼入对象名造成路径注入 */
    private static final Pattern UPLOAD_ID_PATTERN = Pattern.compile("^[a-zA-Z0-9]{8,64}$");

    private final MinioClient minioClient;
    private final UploadFileMapper fileMapper;
    private final FileStorageService storageService;

    @Value("${storage.minio.bucket}")
    private String bucket;

    @Override
    public ChunkInitResponse init(String resumeUploadId, String userId) {
        // 断点续传：旧 uploadId 下已有分片则继续复用；否则开新会话
        if (StringUtils.hasText(resumeUploadId) && UPLOAD_ID_PATTERN.matcher(resumeUploadId).matches()) {
            List<Integer> uploaded = listUploadedChunks(resumeUploadId);
            if (!uploaded.isEmpty()) {
                return new ChunkInitResponse(resumeUploadId, uploaded);
            }
        }
        String uploadId = UUID.randomUUID().toString().replace("-", "");
        return new ChunkInitResponse(uploadId, List.of());
    }

    @Override
    public void uploadChunk(String uploadId, int chunkIndex, MultipartFile chunk, String userId) {
        checkUploadId(uploadId);
        if (chunkIndex < 0) {
            throw new BizException(ResultCode.PARAM_ERROR, "分片序号非法");
        }
        if (chunk == null || chunk.isEmpty()) {
            throw new BizException(ResultCode.PARAM_ERROR, "分片内容为空");
        }

        String object = prefix(uploadId) + chunkIndex;
        try (InputStream is = chunk.getInputStream()) {
            minioClient.putObject(PutObjectArgs.builder()
                    .bucket(bucket)
                    .object(object)
                    .stream(is, chunk.getSize(), -1)
                    .contentType("application/octet-stream")
                    .build());
        } catch (Exception e) {
            log.error("分片写入 MinIO 失败: {}", object, e);
            throw new BizException(ResultCode.SERVER_ERROR, "分片存储失败");
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public UploadFile complete(String uploadId, String fileName, long fileSize,
                               int chunkCount, String source, String userId) {
        checkUploadId(uploadId);
        if (!StringUtils.hasText(fileName) || fileSize <= 0 || chunkCount <= 0) {
            throw new BizException(ResultCode.PARAM_ERROR, "合并参数不完整");
        }

        List<Integer> uploaded = listUploadedChunks(uploadId);
        if (uploaded.size() != chunkCount) {
            throw new BizException(ResultCode.PARAM_ERROR,
                    "分片不完整：已传 " + uploaded.size() + "/" + chunkCount);
        }

        // 合并为正式对象，路径格式与直传一致：{source}/{date}/{storedName}
        String src = StringUtils.hasText(source) ? source : "daily_share";
        String date = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE);
        String objectKey = storageService.buildObjectKey(src, date, fileName);

        List<ComposeSource> sources = uploaded.stream()
                .map(i -> ComposeSource.builder().bucket(bucket).object(prefix(uploadId) + i).build())
                .toList();
        try {
            minioClient.composeObject(ComposeObjectArgs.builder()
                    .bucket(bucket)
                    .object(objectKey)
                    .sources(sources)
                    .build());
        } catch (Exception e) {
            log.error("合并分片失败: uploadId={}, target={}", uploadId, objectKey, e);
            throw new BizException(ResultCode.SERVER_ERROR, "分片合并失败");
        }

        // 校验合并后总大小，不符则清理残缺正式对象并拒绝入库
        long storedSize;
        try {
            long actual = minioClient.statObject(StatObjectArgs.builder()
                    .bucket(bucket).object(objectKey).build()).size();
            if (actual != fileSize) {
                removeObjectQuietly(objectKey);
                throw new BizException(ResultCode.PARAM_ERROR,
                        "文件大小校验失败（期望 " + fileSize + "，实际 " + actual + "）");
            }
            storedSize = actual;
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            removeObjectQuietly(objectKey);
            log.error("校验合并结果失败: {}", objectKey, e);
            throw new BizException(ResultCode.SERVER_ERROR, "文件校验失败");
        }

        // 魔数嗅探："扩展名 .jpg 实为 AVIF/HEIC"的伪格式图片（上传后必然裂图）
        // 自动转码为真 JPEG 后继续入库；转码失败（HEIC 等）降级为"清理+提示转格式"拒绝
        boolean transcoded = false;
        try (InputStream head = minioClient.getObject(GetObjectArgs.builder()
                .bucket(bucket).object(objectKey).offset(0L).length(32L).build())) {
            String real = ImageFormatChecker.detectRealFormat(fileName, head.readNBytes(32));
            if (ImageFormatChecker.isBrowserIncompatible(real)) {
                long jpegSize = transcodeAndReplace(objectKey, real, storedSize);
                if (jpegSize < 0) {
                    // 转码失败：正式对象与临时分片都不再需要
                    removeObjectQuietly(objectKey);
                    deleteChunks(uploadId);
                    throw new BizException(ResultCode.PARAM_ERROR,
                            "图片实际是 " + real.toUpperCase(Locale.ROOT)
                                    + " 格式（常见于 iPhone/微博保存的图片），浏览器无法显示，请转为 JPG/PNG 后再上传");
                }
                storedSize = jpegSize;
                transcoded = true;
            }
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            removeObjectQuietly(objectKey);
            log.error("嗅探图片格式失败: {}", objectKey, e);
            throw new BizException(ResultCode.SERVER_ERROR, "文件校验失败");
        }

        UploadFile uf = storageService.newUploadFile(fileName, objectKey, storedSize, userId);
        if (transcoded) {
            // 入库元数据按真 JPEG 记录（原文件扩展名可能是 .jpg 伪格式或 .heic）
            uf.setExtension("jpg");
            uf.setFileType("image");
        }
        LocalDateTime now = LocalDateTime.now();
        uf.setCreateTime(now);
        uf.setUpdateTime(now);
        uf.setSuccess(true);
        uf.setMessage("上传成功");
        fileMapper.insert(uf);

        // 合并成功后清理临时分片
        deleteChunks(uploadId);

        uf.setUrl(storageService.publicUrl(uf.getPath()));
        return uf;
    }

    @Override
    public void abort(String uploadId) {
        checkUploadId(uploadId);
        deleteChunks(uploadId);
    }

    private String prefix(String uploadId) {
        return "tmp/" + uploadId + "/";
    }

    private void checkUploadId(String uploadId) {
        if (!StringUtils.hasText(uploadId) || !UPLOAD_ID_PATTERN.matcher(uploadId).matches()) {
            throw new BizException(ResultCode.PARAM_ERROR, "uploadId 非法");
        }
    }

    /** 列出该 uploadId 下已存在的分片序号（升序） */
    private List<Integer> listUploadedChunks(String uploadId) {
        List<Integer> result = new ArrayList<>();
        String p = prefix(uploadId);
        try {
            Iterable<Result<Item>> objs = minioClient.listObjects(ListObjectsArgs.builder()
                    .bucket(bucket).prefix(p).recursive(true).build());
            for (Result<Item> r : objs) {
                try {
                    String name = r.get().objectName();
                    String idx = name.substring(p.length());
                    if (!idx.isEmpty() && idx.chars().allMatch(Character::isDigit)) {
                        result.add(Integer.parseInt(idx));
                    }
                } catch (Exception ignore) {
                    // 单个对象列举失败不影响其余分片统计
                }
            }
        } catch (Exception e) {
            log.warn("列举分片失败: uploadId={}", uploadId, e);
        }
        Collections.sort(result);
        return result;
    }

    /** 伪格式转码上限：转码需整图入内存，超大图不转码直接走拒绝 */
    private static final long MAX_TRANSCODE_BYTES = ImageTranscoder.MAX_TRANSCODE_BYTES;

    /**
     * 拉取整个对象转码为 JPEG 后回写原 objectKey（对象名/文件名不变，扩展名仍 .jpg 但内容已是真 JPEG）。
     * 返回转码后大小；失败返回 -1，由调用方走拒绝路径。
     */
    private long transcodeAndReplace(String objectKey, String realFormat, long currentSize) {
        if (currentSize > MAX_TRANSCODE_BYTES) return -1;
        try (InputStream is = minioClient.getObject(GetObjectArgs.builder()
                .bucket(bucket).object(objectKey).build())) {
            byte[] jpeg = ImageTranscoder.transcodeToJpeg(is.readAllBytes());
            if (jpeg == null || jpeg.length == 0) return -1;
            minioClient.putObject(PutObjectArgs.builder()
                    .bucket(bucket)
                    .object(objectKey)
                    .stream(new ByteArrayInputStream(jpeg), jpeg.length, -1)
                    .contentType("image/jpeg")
                    .build());
            log.info("伪格式图片({})已自动转码为JPEG: {} ({} -> {} 字节)", realFormat, objectKey, currentSize, jpeg.length);
            return jpeg.length;
        } catch (Exception e) {
            log.error("伪格式图片转码存储失败: {}", objectKey, e);
            return -1;
        }
    }

    private void deleteChunks(String uploadId) {
        String p = prefix(uploadId);
        try {
            Iterable<Result<Item>> objs = minioClient.listObjects(ListObjectsArgs.builder()
                    .bucket(bucket).prefix(p).recursive(true).build());
            for (Result<Item> r : objs) {
                try {
                    removeObjectQuietly(r.get().objectName());
                } catch (Exception e) {
                    log.warn("清理分片失败: {}", r.get().objectName(), e);
                }
            }
        } catch (Exception e) {
            log.warn("列出待清理分片失败: uploadId={}", uploadId, e);
        }
    }

    private void removeObjectQuietly(String object) {
        try {
            minioClient.removeObject(RemoveObjectArgs.builder().bucket(bucket).object(object).build());
        } catch (Exception e) {
            log.warn("删除 MinIO 对象失败: {}", object, e);
        }
    }
}
