package com.tour.server.service.impl;

import com.tour.server.common.BizException;
import com.tour.server.common.ResultCode;
import com.tour.server.dto.response.ChunkInitResponse;
import com.tour.server.entity.UploadFile;
import com.tour.server.mapper.UploadFileMapper;
import com.tour.server.service.ChunkUploadService;
import com.tour.server.service.FileStorageService;
import io.minio.ComposeObjectArgs;
import io.minio.ComposeSource;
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

import java.io.InputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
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
        try {
            long actual = minioClient.statObject(StatObjectArgs.builder()
                    .bucket(bucket).object(objectKey).build()).size();
            if (actual != fileSize) {
                removeObjectQuietly(objectKey);
                throw new BizException(ResultCode.PARAM_ERROR,
                        "文件大小校验失败（期望 " + fileSize + "，实际 " + actual + "）");
            }
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            removeObjectQuietly(objectKey);
            log.error("校验合并结果失败: {}", objectKey, e);
            throw new BizException(ResultCode.SERVER_ERROR, "文件校验失败");
        }

        UploadFile uf = storageService.newUploadFile(fileName, objectKey, fileSize, userId);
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
