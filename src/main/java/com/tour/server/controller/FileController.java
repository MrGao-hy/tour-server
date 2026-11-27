package com.tour.server.controller;

import com.tour.server.common.BizException;
import com.tour.server.common.ResultCode;
import io.minio.GetObjectArgs;
import io.minio.GetObjectResponse;
import io.minio.MinioClient;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import okhttp3.Headers;

/**
 * MinIO 文件代理访问：GET /api/file/{objectKey}
 * url 前缀为 /api/file，故此处映射 /file
 */
@RestController
@RequiredArgsConstructor
public class FileController {

    private final MinioClient minioClient;

    @Value("${storage.minio.bucket}")
    private String bucket;

    @GetMapping("/file/**")
    public void serve(HttpServletRequest request, HttpServletResponse response) throws Exception {
        String uri = request.getRequestURI();
        String prefix = request.getContextPath() + "/file/";
        String objectKey = uri.startsWith(prefix) ? uri.substring(prefix.length()) : "";

        // 防非法路径
        if (objectKey.isBlank() || objectKey.contains("..")) {
            throw new BizException(ResultCode.PARAM_ERROR, "非法路径");
        }

        // 兼容历史迁移数据：老 url 形如 /file/diary/daily_share/...，
        // 但 MinIO 中实际对象名不带 diary 前缀（daily_share/...），这里统一剥离。
        if (objectKey.startsWith("diary/")) {
            objectKey = objectKey.substring("diary/".length());
        }

        try (GetObjectResponse object = minioClient.getObject(GetObjectArgs.builder()
                .bucket(bucket)
                .object(objectKey)
                .build())) {
            Headers headers = object.headers();
            String contentType = headers.get("Content-Type");
            response.setContentType(contentType != null ? contentType : "application/octet-stream");
            String length = headers.get("Content-Length");
            if (length != null) {
                response.setContentLengthLong(Long.parseLong(length));
            }
            object.transferTo(response.getOutputStream());
        } catch (Exception e) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        response.flushBuffer();
    }
}
