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
     * 获取文件访问 URL
     */
    String getUrl(String path);
}
