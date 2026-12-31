package com.tour.server.controller;

import com.tour.server.common.BizException;
import com.tour.server.common.ResultCode;
import io.minio.GetObjectArgs;
import io.minio.GetObjectResponse;
import io.minio.MinioClient;
import io.minio.StatObjectArgs;
import io.minio.StatObjectResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * MinIO 文件代理访问:GET /file/{objectKey}
 * 文件 URL 统一不带 /api 前缀(nginx/vite 将 /file 原样转发到本服务,后端映射 /file)
 * <p>
 * 支持 HTTP Range 断点请求(206 Partial Content):<video> 拖进度条、
 * 大文件分段拉取都依赖它,否则浏览器必须把整个文件下载完才能 seek。
 * <p>
 * 支持浏览器长缓存:Cache-Control immutable 一年 + ETag/304 协商。
 * 对象名含时间戳+UUID,同一路径内容永不变,可放心 immutable;
 * 二次访问直接命中本地缓存秒开,缓存过期后走 If-None-Match 只回 304 不重传文件体。
 */
@Slf4j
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

        // 兼容历史迁移数据:老 url 形如 /file/diary/daily_share/...,
        // 但 MinIO 中实际对象名不带 diary 前缀(daily_share/...),这里统一剥离。
        if (objectKey.startsWith("diary/")) {
            objectKey = objectKey.substring("diary/".length());
        }

        long total;
        String contentType;
        String etag;
        try {
            StatObjectResponse stat = minioClient.statObject(StatObjectArgs.builder()
                    .bucket(bucket)
                    .object(objectKey)
                    .build());
            total = stat.size();
            contentType = stat.contentType();
            etag = stat.etag();
        } catch (Exception e) {
            // 不打日志会把 MinIO 连接失败等真实原因吞掉,只剩一个 404,排查会非常盲
            log.error("读取 MinIO 对象失败: bucket={}, object={}", bucket, objectKey, e);
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }

        // 长缓存:同一路径内容不变(上传即新文件名),二次查看直接读浏览器磁盘缓存,不再回源
        response.setHeader("Cache-Control", "public, max-age=31536000, immutable");

        // ETag/304 协商:强刷或缓存过期时,内容没变只回 304,不重传文件体
        if (etag != null && !etag.isBlank()) {
            response.setHeader("ETag", etag);
            if (matchesEtag(request.getHeader("If-None-Match"), etag)) {
                response.setStatus(HttpServletResponse.SC_NOT_MODIFIED);
                return;
            }
        }

        // 告知客户端(播放器/代理)支持区间请求
        response.setHeader("Accept-Ranges", "bytes");

        // HEAD 请求只回元信息,不拉流
        if ("HEAD".equalsIgnoreCase(request.getMethod())) {
            response.setContentType(contentType != null ? contentType : "application/octet-stream");
            response.setContentLengthLong(total);
            return;
        }

        // <video> 拖进度条 = 浏览器发 Range: bytes=xxx-yyy,解析后把区间转发给 MinIO,只回传该段
        long[] range = parseRange(request.getHeader("Range"), total);
        if (range != null && range[0] > range[1]) {
            // 区间不可满足(如起点越界)
            response.setHeader("Content-Range", "bytes */" + total);
            response.sendError(HttpServletResponse.SC_REQUESTED_RANGE_NOT_SATISFIABLE);
            return;
        }
        boolean partial = range != null;
        long start = partial ? range[0] : 0;
        long end = partial ? range[1] : total - 1;
        long length = end - start + 1;

        response.setStatus(partial ? HttpServletResponse.SC_PARTIAL_CONTENT : HttpServletResponse.SC_OK);
        if (partial) {
            response.setHeader("Content-Range", "bytes " + start + "-" + end + "/" + total);
        }
        response.setContentType(contentType != null ? contentType : "application/octet-stream");
        response.setContentLengthLong(length);

        GetObjectArgs.Builder args = GetObjectArgs.builder()
                .bucket(bucket)
                .object(objectKey);
        if (partial) {
            args.offset(start).length(length);
        }

        try (GetObjectResponse object = minioClient.getObject(args.build())) {
            object.transferTo(response.getOutputStream());
        } catch (Exception e) {
            if (response.isCommitted()) {
                // 响应已提交后中断:拖进度条/取消播放导致客户端断开是常态,此时无法再写响应,降级 debug 避免刷屏
                log.debug("文件传输被客户端中断: object={}", objectKey);
                return;
            }
            // 不打日志会把 MinIO 连接失败等真实原因吞掉,只剩一个 404,排查会非常盲
            log.error("读取 MinIO 对象失败: bucket={}, object={}", bucket, objectKey, e);
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        response.flushBuffer();
    }

    /**
     * If-None-Match 与当前 ETag 弱比较:剥引号/W前缀后相等即命中,
     * 支持多值列表与通配符 *,命中则回 304 免传文件体。
     */
    private boolean matchesEtag(String ifNoneMatch, String etag) {
        if (ifNoneMatch == null || ifNoneMatch.isBlank()) return false;
        String current = etag.replace("\"", "");
        for (String candidate : ifNoneMatch.split(",")) {
            String c = candidate.trim().replace("\"", "");
            if (c.equals("*") || c.equals(current)) return true;
        }
        return false;
    }

    /**
     * 解析单区间 Range 头(bytes=start-end / bytes=start- / bytes=-suffix)。
     * 无 Range、多区间或语法非法时返回 null(按规范忽略,回 200 全量);
     * start > end 表示区间不可满足(如起点越界),由调用方回 416。
     */
    private long[] parseRange(String header, long total) {
        if (header == null || !header.startsWith("bytes=") || header.contains(",")) {
            return null;
        }
        String spec = header.substring("bytes=".length()).trim();
        int dash = spec.indexOf('-');
        if (dash < 0) {
            return null;
        }
        String startPart = spec.substring(0, dash).trim();
        String endPart = spec.substring(dash + 1).trim();
        try {
            long start;
            long end;
            if (startPart.isEmpty()) {
                // bytes=-500:最后 500 字节
                long suffix = Long.parseLong(endPart);
                start = Math.max(total - suffix, 0);
                end = total - 1;
            } else {
                start = Long.parseLong(startPart);
                end = endPart.isEmpty() ? total - 1 : Math.min(Long.parseLong(endPart), total - 1);
            }
            return new long[]{start, end};
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
