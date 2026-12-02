package com.tour.server.service;

import com.tour.server.dto.response.ChunkInitResponse;
import com.tour.server.entity.UploadFile;
import org.springframework.web.multipart.MultipartFile;

/**
 * 大文件分片上传：切片先存 MinIO 临时目录 tmp/{uploadId}/{index}，
 * 全部到齐后 composeObject 合并为正式对象。单请求只携带一片，
 * 失败只需重传缺失分片，配合旧 uploadId 复用可实现断点续传。
 */
public interface ChunkUploadService {

    /**
     * 初始化分片上传：旧 uploadId 下已有分片则复用（断点续传），否则生成新的
     *
     * @param resumeUploadId 上次中断的 uploadId（可为空，首次上传传空）
     */
    ChunkInitResponse init(String resumeUploadId, String userId);

    /** 存储单个分片到临时目录 tmp/{uploadId}/{index} */
    void uploadChunk(String uploadId, int chunkIndex, MultipartFile chunk, String userId);

    /**
     * 合并分片为正式对象并入库，返回文件记录（含完整访问 URL）。
     * 会校验分片齐全与合并后总大小，与声明不符则拒绝并清理。
     */
    UploadFile complete(String uploadId, String fileName, long fileSize,
                        int chunkCount, String source, String userId);

    /** 中止上传：清理该 uploadId 下的全部临时分片 */
    void abort(String uploadId);
}
