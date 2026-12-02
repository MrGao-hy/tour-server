package com.tour.server.controller;

import com.tour.server.common.Result;
import com.tour.server.dto.response.ChunkInitResponse;
import com.tour.server.entity.UploadFile;
import com.tour.server.security.LoginUser;
import com.tour.server.service.ChunkUploadService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 大文件分片上传：前端切片（建议 ≥5MiB）逐片上传，全部到齐后合并入库。
 * 常规小图仍走 DailyShareService.publish / uploadAvatar 直传即可。
 */
@RestController
@RequestMapping("/file/upload")
@RequiredArgsConstructor
public class FileUploadController {

    private final ChunkUploadService chunkUploadService;

    /** 初始化分片上传（断点续传时把旧 uploadId 回传）：POST /api/file/upload/init */
    @PostMapping("/init")
    public Result<ChunkInitResponse> init(@RequestBody(required = false) ChunkInitRequest req) {
        String resume = req == null ? null : req.getResumeUploadId();
        return Result.ok(chunkUploadService.init(resume, currentUserId()));
    }

    /** 上传单个分片：POST /api/file/upload/chunk */
    @PostMapping("/chunk")
    public Result<Void> chunk(@RequestParam("uploadId") String uploadId,
                              @RequestParam("chunkIndex") int chunkIndex,
                              @RequestParam("file") MultipartFile file) {
        chunkUploadService.uploadChunk(uploadId, chunkIndex, file, currentUserId());
        return Result.ok();
    }

    /** 合并分片为正式文件并入库：POST /api/file/upload/complete */
    @PostMapping("/complete")
    public Result<UploadFile> complete(@RequestBody ChunkCompleteRequest req) {
        return Result.ok(chunkUploadService.complete(
                req.getUploadId(), req.getFileName(), req.getFileSize(),
                req.getChunkCount(), req.getSource(), currentUserId()));
    }

    /** 中止上传并清理已传分片：POST /api/file/upload/abort */
    @PostMapping("/abort")
    public Result<Void> abort(@RequestBody UploadIdRequest req) {
        chunkUploadService.abort(req.getUploadId());
        return Result.ok();
    }

    private String currentUserId() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof LoginUser lu) return lu.getUserId();
        return new LoginUser().getUserId();
    }

    // ---------- 内联 DTO ----------

    @lombok.Data
    public static class ChunkInitRequest {
        /** 断点续传：上次中断的 uploadId */
        private String resumeUploadId;
    }

    @lombok.Data
    public static class ChunkCompleteRequest {
        private String uploadId;
        /** 原始文件名（用于扩展名检测与 primaryName） */
        private String fileName;
        /** 文件总字节数（合并后校验） */
        private Long fileSize;
        /** 分片总数 */
        private Integer chunkCount;
        /** 业务目录（默认 daily_share，如 avatar） */
        private String source;
    }

    @lombok.Data
    public static class UploadIdRequest {
        private String uploadId;
    }
}
