package com.tour.server.service;

import com.tour.server.entity.UploadFile;
import org.springframework.web.multipart.MultipartFile;

/**
 * 文件存储抽象：本地 / MinIO
 */
public interface FileStorageService {

    /**
     * 存储单个文件，返回填充好 path / url / size / fileType 等元数据的对象
     */
    UploadFile store(MultipartFile file, String userId, String source, String businessDate);

    /**
     * 删除存储文件
     */
    void delete(String path);

    /**
     * 获取文件入库用的相对 URL（url-prefix + path，如 /file/daily_share/...）
     */
    String getUrl(String path);

    /**
     * 库存相对路径 -> 完整可访问 URL（public-base-url + url-prefix + path）。
     * 接口返回前端用；库里 url / share_url 仍存相对路径，换域名只需改配置。
     * path 为空时返回 null。
     */
    String publicUrl(String path);

    /** 生成正式对象名：{source}/{date}/{storedName}，供分片合并等非直传场景复用 */
    String buildObjectKey(String source, String date, String originalName);

    /** 构造文件元数据（不入库），供分片合并等非直传场景复用 */
    UploadFile newUploadFile(String originalName, String objectKey, long size, String userId);
}
