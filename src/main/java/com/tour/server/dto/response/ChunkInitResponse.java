package com.tour.server.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** 分片上传初始化响应 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChunkInitResponse {

    /** 本次上传的会话 ID，后续分片与合并请求原样携带；断点续传时沿用旧值 */
    private String uploadId;

    /** MinIO 中已存在的分片序号，前端跳过这些分片只传缺失部分 */
    private List<Integer> uploadedChunks;
}
